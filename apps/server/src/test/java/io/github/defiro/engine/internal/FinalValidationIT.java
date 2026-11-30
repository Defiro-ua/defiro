package io.github.defiro.engine.internal;

import static io.github.defiro.TestTokens.TRUSTED_KEY;
import static io.github.defiro.TestTokens.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.defiro.TestTokens;
import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.engine.internal.Closings.Closed;
import io.github.defiro.engine.internal.GeneratedDocuments.Document;
import io.github.defiro.identity.Person;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

// «Validar e fechar» (UC22): Joana, of the Recursos Humanos, closes Pedro's AC-2026-0122, and the
// reimbursement order is generated, all or nothing.
@Import({TestcontainersConfiguration.class, TestTokens.TrustedIssuer.class})
@SpringBootTest
@AutoConfigureMockMvc
class FinalValidationIT {

    static final Instant NOW = Instant.parse("2026-11-22T10:00:00Z");
    static final String PDF = "application/pdf";
    static final String FINAL_UNIT = "Recursos Humanos";
    static final String FINANCE_UNIT = "Divisão Financeira";
    static final RequestData.Requester PEDRO =
            new RequestData.Requester("Pedro Sousa", "Técnico Superior", "Divisão de Ambiente", "Rui Matos");

    /** The test's own clock, and a renderer a test can break or slow down. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Closing {

        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(NOW, ZoneId.of("Europe/Lisbon"));
        }

        @Bean
        @Primary
        TestRenderer testRenderer(LetterheadOrderRenderer letterhead) {
            return new TestRenderer(letterhead);
        }
    }

    /** The CMA's renderer, unless a test makes it fail, or do something while it renders. */
    static class TestRenderer implements OrderRenderer {

        private final OrderRenderer real;
        volatile RuntimeException failure;
        volatile Runnable meanwhile;

        TestRenderer(OrderRenderer real) {
            this.real = real;
        }

        void reset() {
            failure = null;
            meanwhile = null;
        }

        @Override
        public byte[] render(LetterheadPdf.Document document) {
            if (failure != null) {
                throw failure;
            }
            byte[] rendered = real.render(document);
            if (meanwhile != null) {
                meanwhile.run();
            }
            return rendered;
        }
    }

    @Autowired
    Closings closings;

    @Autowired
    Decisions decisions;

    @Autowired
    ProcedureSeed seed;

    @Autowired
    Deployment deployment;

    @Autowired
    GeneratedDocuments documents;

    @Autowired
    FileStore store;

    @Autowired
    TestRenderer renderer;

    @Autowired
    AuditLog auditLog;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    MockMvc mvc;

    // The candidates of a task are the people defiro knows when it is created (Members)
    final Person pedro = Staff.join(PEDRO.name(), PEDRO.unit(), PEDRO.jobTitle());
    final Person joana = Staff.join("Joana Pires", FINAL_UNIT, "Técnica de Recursos Humanos");
    final Person marta = Staff.join("Marta Lopes", FINAL_UNIT, "Técnica de Recursos Humanos");
    final Person carla = Staff.join("Carla Dias", FINANCE_UNIT, "Técnica da Divisão Financeira");

    String reference;

    @BeforeEach
    void aFreshRequest() {
        renderer.reset();
        reference = newReference();
    }

    @Test
    void closingStoresTheOrderAndClosesTheProcedure() {
        ProcedureSeed.Submitted submitted = twoSteps(answers("2026-10-24"));
        decisions.take(submitted.task(), joana);
        Set<String> pendingBefore = pending();

        Closed closed = closings.close(submitted.task(), false, joana).orElseThrow();

        String filename = "ordem_reembolso_" + reference + ".pdf";
        assertThat(closed)
                .isEqualTo(new Closed(submitted.task(), reference, filename, "Pedro Sousa", "Técnico Superior"));
        assertThat(state(submitted.procedure())).isEqualTo("closed");
        assertThat(closedAt(submitted.procedure())).isEqualTo(NOW);
        assertThat(generatedAt(submitted.procedure())).isEqualTo(NOW);
        Document document = documents.of(submitted.procedure()).orElseThrow();
        assertThat(document.filename()).isEqualTo(filename);
        assertThat(document.mediaType()).isEqualTo(PDF);
        byte[] content = documents.content(document);
        assertThat(new String(content, 0, 4, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF");
        assertThat(document.sha256()).isEqualTo(Digests.sha256(content));
        List<AuditLog.Entry> entries = entries(submitted.procedure());
        AuditLog.Entry closing = entries.get(entries.size() - 2);
        AuditLog.Entry generated = entries.getLast();
        assertThat(closing.action()).isEqualTo("closed");
        assertThat(generated.action()).isEqualTo("generated");
        assertThat(closing.at().toInstant()).isEqualTo(NOW);
        assertThat(generated.at().toInstant()).isEqualTo(NOW);
        assertThat(closing.task()).isEqualTo(submitted.task());
        assertThat(generated.task()).isEqualTo(submitted.task());
        assertThat(closing.details())
                .containsEntry("name", "Joana Pires")
                .containsEntry("jobTitle", "Técnica de Recursos Humanos")
                .containsEntry("step", "Validação final")
                .containsEntry("notes", 0)
                .containsEntry("datesAccepted", false)
                .containsEntry("document", filename);
        assertThat(generated.details())
                .containsEntry("name", "Joana Pires")
                .containsEntry("jobTitle", "Técnica de Recursos Humanos")
                .containsEntry("document", filename);
        assertThat(pending()).isEqualTo(pendingBefore).doesNotContain(document.storageKey());
        assertThat(outcome(submitted.task())).isEqualTo("approved");
    }

    @Test
    void conflictingDatesWithoutAcceptanceAreRefusedAndNothingChanges() {
        ProcedureSeed.Submitted submitted = twoSteps(answers("2026-10-25"));
        decisions.take(submitted.task(), joana);
        Set<String> pendingBefore = pending();

        assertThatThrownBy(() -> closings.close(submitted.task(), false, joana))
                .isInstanceOf(DatesNotAcceptedException.class)
                .hasMessage("Para fechar, confirme as datas ou devolva o pedido.");

        assertUntouched(submitted);
        assertThat(pending()).isEqualTo(pendingBefore);
    }

    @Test
    void conflictingDatesAcceptedClose() {
        ProcedureSeed.Submitted submitted = twoSteps(answers("2026-10-25"));
        decisions.take(submitted.task(), joana);

        assertThat(closings.close(submitted.task(), true, joana)).isPresent();

        assertThat(state(submitted.procedure())).isEqualTo("closed");
        assertThat(closedEntries(submitted.procedure()))
                .singleElement()
                .satisfies(closed -> assertThat(closed.details()).containsEntry("datesAccepted", true));
    }

    @Test
    void onlyWhoTookTheTaskCloses() {
        ProcedureSeed.Submitted submitted = twoSteps(answers("2026-10-24"));
        decisions.take(submitted.task(), joana);

        assertThatThrownBy(() -> closings.close(submitted.task(), false, marta))
                .as("another candidate")
                .isInstanceOf(NotAllowedException.class);
        assertThatThrownBy(() -> closings.close(submitted.task(), false, carla))
                .as("someone who is no candidate")
                .isInstanceOf(NotAllowedException.class);
        assertUntouched(submitted);
    }

    @Test
    void anUntakenTaskIsNotClosed() {
        ProcedureSeed.Submitted submitted = twoSteps(answers("2026-10-24"));

        assertThatThrownBy(() -> closings.close(submitted.task(), false, joana))
                .isInstanceOf(NotAllowedException.class);
        assertThat(state(submitted.procedure())).isEqualTo("in-progress");
    }

    @Test
    void onlyAFinalValidationCloses() {
        ProcedureSeed.Submitted submitted = threeSteps(answers("2026-10-24"));
        decisions.take(submitted.task(), carla);

        assertThatThrownBy(() -> closings.close(submitted.task(), false, carla))
                .isInstanceOf(InvalidDecisionException.class);
        assertThat(state(submitted.procedure())).isEqualTo("in-progress");
        assertThat(outcome(submitted.task())).isNull();
    }

    @Test
    void thereIsNoClosingOfAnUnknownTask() {
        assertThat(closings.close(UUID.randomUUID(), false, joana)).isEmpty();
    }

    @Test
    void aFailingRendererLeavesTheProcedureUntouched() {
        ProcedureSeed.Submitted submitted = twoSteps(answers("2026-10-24"));
        decisions.take(submitted.task(), joana);
        Set<String> pendingBefore = pending();
        renderer.failure = new IllegalStateException("The renderer is broken");

        assertThatThrownBy(() -> closings.close(submitted.task(), false, joana))
                .isInstanceOf(ClosingFailedException.class)
                .hasMessage("Não foi possível fechar o pedido. Tente outra vez daqui a pouco.");

        assertUntouched(submitted);
        assertThat(pending()).isEqualTo(pendingBefore);
        // The task is still Joana's, to try again
        renderer.reset();
        assertThat(closings.close(submitted.task(), false, joana)).isPresent();
    }

    @Test
    void aFailureAfterStoringLeavesOnlyALeftoverThatIsSwept() {
        ProcedureSeed.Submitted submitted = twoSteps(answers("2026-10-24"));
        decisions.take(submitted.task(), joana);
        Set<String> pendingBefore = pending();
        // The request changes while its order renders, so the order is not of the request as it is
        renderer.meanwhile =
                () -> jdbc.sql("""
                        insert into engine.request_data (procedure, version, answers, requester)
                        select procedure, version + 1, answers, requester from engine.request_data
                        where procedure = :procedure and version = 1""").param("procedure", submitted.procedure()).update();

        assertThatThrownBy(() -> closings.close(submitted.task(), false, joana))
                .isInstanceOf(ClosingFailedException.class)
                .hasMessage("Não foi possível fechar o pedido. Tente outra vez daqui a pouco.");

        assertUntouched(submitted);
        Set<String> leftovers = pending();
        leftovers.removeAll(pendingBefore);
        assertThat(leftovers).hasSize(1);
        String leftover = leftovers.iterator().next();
        assertThat(store.get(leftover)).isPresent();

        backdate(leftover);
        documents.sweep(PendingDocumentSweep.LEFTOVER_AFTER);

        assertThat(pending()).doesNotContain(leftover);
        assertThat(store.get(leftover)).isEmpty();
    }

    @Test
    void aClosingCannotBeUndone() {
        ProcedureSeed.Submitted submitted = twoSteps(answers("2026-10-24"));
        decisions.take(submitted.task(), joana);
        closings.close(submitted.task(), false, joana).orElseThrow();
        Document before = documents.of(submitted.procedure()).orElseThrow();

        assertThatThrownBy(() -> decisions.undo(submitted.task(), joana))
                .isInstanceOf(ClosedForGoodException.class)
                .hasMessage("Um procedimento fechado não pode ser reaberto.");

        assertThat(state(submitted.procedure())).isEqualTo("closed");
        assertThat(outcome(submitted.task())).isEqualTo("approved");
        assertThat(documents.of(submitted.procedure())).contains(before);
    }

    @Test
    void theDecisionBeforeCannotBeUndoneOnceClosed() {
        ProcedureSeed.Submitted submitted = threeSteps(answers("2026-10-24"));
        decisions.take(submitted.task(), carla);
        UUID finalTask =
                decisions.approve(submitted.task(), carla).orElseThrow().nextTask();
        decisions.take(finalTask, joana);
        closings.close(finalTask, false, joana).orElseThrow();

        assertThatThrownBy(() -> decisions.undo(submitted.task(), carla))
                .isInstanceOf(NoLongerUndoableException.class)
                .hasMessageStartingWith(
                        "Já não é possível desfazer: o pedido já foi tratado no passo «Validação final».");
        assertThat(state(submitted.procedure())).isEqualTo("closed");
    }

    @Test
    void whoComesLateIsToldWhoClosed() {
        ProcedureSeed.Submitted submitted = twoSteps(answers("2026-10-24"));
        decisions.take(submitted.task(), joana);
        closings.close(submitted.task(), false, joana).orElseThrow();

        assertThatThrownBy(() -> closings.close(submitted.task(), false, marta))
                .isInstanceOf(AlreadyDecidedException.class)
                .hasMessage("Este pedido já foi tratado por Joana Pires, Técnica de Recursos Humanos.");
    }

    // The task was given back while the order rendered: it is still open, and nobody has decided it
    @Test
    void aTaskReleasedWhileRenderingIsNotSaidToBeDecided() {
        ProcedureSeed.Submitted submitted = twoSteps(answers("2026-10-24"));
        decisions.take(submitted.task(), joana);
        renderer.meanwhile = () -> decisions.release(submitted.task(), joana);

        assertThatThrownBy(() -> closings.close(submitted.task(), false, joana))
                .isInstanceOf(NotAllowedException.class);
        assertThat(state(submitted.procedure())).isEqualTo("in-progress");
    }

    @Test
    void aTaskTakenByAnotherWhileRenderingNamesThem() {
        ProcedureSeed.Submitted submitted = twoSteps(answers("2026-10-24"));
        decisions.take(submitted.task(), joana);
        renderer.meanwhile = () -> {
            decisions.release(submitted.task(), joana);
            decisions.take(submitted.task(), marta);
        };

        assertThatThrownBy(() -> closings.close(submitted.task(), false, joana))
                .isInstanceOf(TakenByOtherException.class)
                .hasMessage("Em revisão por Marta Lopes, Técnica de Recursos Humanos.");
        assertThat(state(submitted.procedure())).isEqualTo("in-progress");
    }

    @Test
    void closingTwiceGivesOneDocument() throws Exception {
        ProcedureSeed.Submitted submitted = twoSteps(answers("2026-10-24"));
        decisions.take(submitted.task(), joana);

        // A retry, once the first closing is done
        Closed first = closings.close(submitted.task(), false, joana).orElseThrow();
        assertThat(closings.close(submitted.task(), false, joana)).contains(first);
        assertThat(closedEntries(submitted.procedure())).hasSize(1);

        // A double click: both at once
        reference = newReference();
        ProcedureSeed.Submitted again = twoSteps(answers("2026-10-24"));
        decisions.take(again.task(), joana);
        List<Closed> both = atOnce(
                () -> closings.close(again.task(), false, joana).orElseThrow(),
                () -> closings.close(again.task(), false, joana).orElseThrow());

        assertThat(both.get(0)).isEqualTo(both.get(1));
        assertThat(both.get(0).reference()).isEqualTo(reference);
        assertThat(documents.of(again.procedure())).isPresent();
        assertThat(closedEntries(again.procedure())).hasSize(1);
        assertThat(entries(again.procedure()).stream()
                        .filter(entry -> entry.action().equals("generated")))
                .hasSize(1);
    }

    @Test
    void closingRacingAnUndoOfTheStepBeforeGivesExactlyOne() throws Exception {
        for (int round = 0; round < 20; round++) {
            reference = newReference();
            ProcedureSeed.Submitted submitted = threeSteps(answers("2026-10-24"));
            decisions.take(submitted.task(), carla);
            UUID last = decisions.approve(submitted.task(), carla).orElseThrow().nextTask();
            decisions.take(last, joana);
            Set<String> pendingBefore = pending();
            // In some rounds the undo comes a little later, so that either of them may win
            long later = (round % 5) * 100L;

            List<Boolean> won = atOnce(
                    () -> {
                        Thread.sleep(later);
                        try {
                            return decisions.undo(submitted.task(), carla).isPresent();
                        } catch (NoLongerUndoableException tooLate) {
                            return false;
                        }
                    },
                    () -> {
                        try {
                            return closings.close(last, false, joana).isPresent();
                        } catch (WaitException undone) {
                            return false;
                        }
                    });
            boolean undone = won.get(0);
            boolean closed = won.get(1);

            assertThat(undone)
                    .as("round %d: exactly one of the undo and the closing", round)
                    .isNotEqualTo(closed);
            if (closed) {
                assertThat(state(submitted.procedure())).isEqualTo("closed");
                assertThat(outcome(last)).isEqualTo("approved");
                assertThat(documents.of(submitted.procedure())).isPresent();
            } else {
                assertThat(state(submitted.procedure())).isEqualTo("in-progress");
                assertThat(outcome(last)).isEqualTo(Tasks.WITHDRAWN);
                assertThat(documents.of(submitted.procedure())).isEmpty();
                assertThat(closedEntries(submitted.procedure())).isEmpty();
                Set<String> leftovers = pending();
                leftovers.removeAll(pendingBefore);
                leftovers.forEach(this::backdate);
                documents.sweep(PendingDocumentSweep.LEFTOVER_AFTER);
                Set<String> left = pending();
                assertThat(leftovers).noneMatch(left::contains);
                leftovers.forEach(key -> assertThat(store.get(key)).isEmpty());
            }
        }
    }

    @Test
    void theApiClosesTheTaskAndSaysWhatWasRefused() throws Exception {
        ProcedureSeed.Submitted submitted = twoSteps(answers("2026-10-25"));
        decisions.take(submitted.task(), joana);
        String path = "/api/engine/tasks/" + submitted.task() + "/close";

        // No body: the dates are not accepted
        mvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, as(joana)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Para fechar, confirme as datas ou devolva o pedido."));

        renderer.failure = new IllegalStateException("The renderer is broken");
        mvc.perform(post(path)
                        .header(HttpHeaders.AUTHORIZATION, as(joana))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datesAccepted\": true}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(
                        jsonPath("$.detail").value("Não foi possível fechar o pedido. Tente outra vez daqui a pouco."));

        renderer.reset();
        mvc.perform(post(path)
                        .header(HttpHeaders.AUTHORIZATION, as(joana))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datesAccepted\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task").value(submitted.task().toString()))
                .andExpect(jsonPath("$.reference").value(reference))
                .andExpect(jsonPath("$.filename").value("ordem_reembolso_" + reference + ".pdf"))
                .andExpect(jsonPath("$.requesterName").value("Pedro Sousa"))
                .andExpect(jsonPath("$.requesterJobTitle").value("Técnico Superior"));
    }

    @Test
    void theApiRefusesToCloseAStepThatIsNoFinalValidation() throws Exception {
        ProcedureSeed.Submitted submitted = threeSteps(answers("2026-10-24"));
        decisions.take(submitted.task(), carla);

        mvc.perform(post("/api/engine/tasks/" + submitted.task() + "/close")
                        .header(HttpHeaders.AUTHORIZATION, as(carla))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datesAccepted\": false}"))
                .andExpect(status().isUnprocessableContent());
    }

    // As AC-2026-0122: Coimbra, 23 to 24 October, two expenses with their receipts, and the
    // certificate's last day
    private static Map<String, Object> answers(String certFim) {
        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("motivo", "Formação");
        answers.put("destino", "Coimbra");
        answers.put("partida", "2026-10-23T08:00");
        answers.put("regresso", "2026-10-24T18:30");
        answers.put("certIni", "2026-10-23");
        answers.put("certFim", certFim);
        answers.put("nif", "211 908 374");
        answers.put("iban", "PT50 0018 0003 3456 1234 0987 1");
        answers.put(
                "despesas",
                List.of(
                        Map.of(
                                "tipo",
                                "Transporte",
                                "desc",
                                "Comboio",
                                "data",
                                "2026-10-23",
                                "valor",
                                "43.20",
                                "comprovativo",
                                UUID.randomUUID().toString()),
                        Map.of(
                                "tipo",
                                "Alojamento",
                                "desc",
                                "Hotel",
                                "data",
                                "2026-10-23",
                                "valor",
                                "62.00",
                                "comprovativo",
                                UUID.randomUUID().toString())));
        return answers;
    }

    private ProcedureSeed.Submitted twoSteps(Map<String, Object> answers) {
        return submit(answers, step("Pedido", "submission", PEDRO.unit()), finalValidation());
    }

    private ProcedureSeed.Submitted threeSteps(Map<String, Object> answers) {
        return submit(
                answers,
                step("Pedido", "submission", PEDRO.unit()),
                step("Verificação financeira", "review", FINANCE_UNIT),
                finalValidation());
    }

    private static StepSpecification finalValidation() {
        return step("Validação final", "final-validation", FINAL_UNIT);
    }

    private ProcedureSeed.Submitted submit(Map<String, Object> answers, StepSpecification... steps) {
        UUID draft = UUID.randomUUID();
        List<StepSpecification> path = List.of(steps);
        int version = deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION, "Ajudas de custo", path, Flows.asTheDesigner(path)),
                new Publication("sofia", draft, 1));
        return seed.submit(reference, draft, version, steps[1], Staff.id(pedro), PEDRO, answers);
    }

    private static StepSpecification step(String name, String plugin, String unit) {
        return new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef(plugin, "0.1.0"),
                name,
                unit,
                null,
                List.of(),
                List.of(),
                List.of());
    }

    private static String newReference() {
        return "IT-" + UUID.randomUUID().toString().substring(0, 8);
    }

    // Nothing changed: the task is open and still Joana's, and there is no document and no closing
    private void assertUntouched(ProcedureSeed.Submitted submitted) {
        assertThat(state(submitted.procedure())).isEqualTo("in-progress");
        assertThat(closedAt(submitted.procedure())).isNull();
        assertThat(outcome(submitted.task())).isNull();
        assertThat(jdbc.sql("select taken_by from engine.task where id = :id")
                        .param("id", submitted.task())
                        .query(UUID.class)
                        .single())
                .isEqualTo(Staff.id(joana));
        assertThat(documents.of(submitted.procedure())).isEmpty();
        assertThat(closedEntries(submitted.procedure())).isEmpty();
    }

    private String state(UUID procedure) {
        return jdbc.sql("select state from engine.procedure where id = :id")
                .param("id", procedure)
                .query(String.class)
                .single();
    }

    private Instant generatedAt(UUID procedure) {
        return jdbc.sql("select generated_at from engine.generated_document where procedure = :id")
                .param("id", procedure)
                .query((row, n) ->
                        row.getObject("generated_at", OffsetDateTime.class).toInstant())
                .single();
    }

    private Instant closedAt(UUID procedure) {
        OffsetDateTime at = jdbc.sql("select closed_at from engine.procedure where id = :id")
                .param("id", procedure)
                .query((row, n) -> row.getObject("closed_at", OffsetDateTime.class))
                .list()
                .getFirst();
        return at == null ? null : at.toInstant();
    }

    private String outcome(UUID task) {
        return jdbc.sql("select outcome from engine.task where id = :id")
                .param("id", task)
                .query((row, n) -> row.getString("outcome"))
                .list()
                .getFirst();
    }

    private List<AuditLog.Entry> entries(UUID procedure) {
        return auditLog.of(procedure);
    }

    private List<AuditLog.Entry> closedEntries(UUID procedure) {
        return entries(procedure).stream()
                .filter(entry -> entry.action().equals("closed"))
                .toList();
    }

    private Set<String> pending() {
        return new HashSet<>(jdbc.sql("select storage_key from engine.pending_document")
                .query(String.class)
                .list());
    }

    private void backdate(String key) {
        jdbc.sql("""
                        update engine.pending_document set created_at = now() - interval '2 hours'
                        where storage_key = :key""").param("key", key).update();
    }

    private static String as(Person person) {
        return bearer(
                TRUSTED_KEY,
                claims -> claims.subject(person.id())
                        .claim("name", person.name())
                        .claim("jobTitle", person.jobTitle())
                        .claim("department", person.unit()));
    }

    // Both at once, and what each gave
    private static <T> List<T> atOnce(Callable<T> one, Callable<T> other) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> action : List.of(one, other)) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return action.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
