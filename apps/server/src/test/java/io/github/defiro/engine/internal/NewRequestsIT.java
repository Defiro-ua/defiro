package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.identity.Person;
import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.time.Year;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class NewRequestsIT {

    static final FieldSpecification DESTINO =
            new FieldSpecification("destino", "Destino", "short-text", true, List.of());

    @Autowired
    NewRequests newRequests;

    @Autowired
    Deployment deployment;

    @Autowired
    Procedures procedures;

    @Autowired
    AuditLog auditLog;

    @Autowired
    Requests requests;

    @Autowired
    JdbcClient jdbc;

    // Ana makes the requests; she is in no group, and her manager is Rui Matos
    final Person ana = new Person(
            UUID.randomUUID().toString(),
            "Ana Ferreira",
            "Técnica Superior",
            "Divisão de Obras Municipais",
            "Rui Matos",
            List.of());

    // Carla is in the unit of the first review step, so a submitted request has someone to review it
    final Person carla = Staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira");

    final UUID draft = UUID.randomUUID();

    @Test
    void novoPedidoOffersTheWorkflowsThePersonMayStart() {
        UUID forEveryone = UUID.randomUUID();
        UUID forTheFinanceDivision = UUID.randomUUID();
        deploy(forEveryone, "Ajudas de custo", "Todos os trabalhadores", "Divisão Financeira", 1);
        deploy(forTheFinanceDivision, "Requisição de material", "Divisão Financeira", "Divisão Financeira", 1);

        assertThat(offeredTo(ana, forEveryone, forTheFinanceDivision)).containsExactly("Ajudas de custo");
        assertThat(offeredTo(carla, forEveryone, forTheFinanceDivision))
                .containsExactly("Ajudas de custo", "Requisição de material");
    }

    @Test
    void novoPedidoOffersAWorkflowAtItsLatestVersion() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);
        deploy("Ajudas de custo e transporte", "Todos os trabalhadores", 2);

        assertThat(offeredTo(ana, draft)).containsExactly("Ajudas de custo e transporte");
    }

    @Test
    void novoPedidoShowsEachWorkflowsPathAndHowLongItTakes() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);

        assertThat(newRequests.startable(ana))
                .filteredOn(offered -> offered.workflow().equals(draft))
                .containsExactly(new NewRequests.Startable(
                        draft, "Ajudas de custo", List.of("Pedido", "Verificação financeira"), 5));
    }

    @Test
    void aRequestStartsOnTheWorkflowsLatestVersion() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);
        WorkflowSpecification latest = deploy("Ajudas de custo", "Todos os trabalhadores", 2);

        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        assertThat(procedures.find(reference).orElseThrow().specification()).isEqualTo(latest);
        assertThat(jdbc.sql("select version from engine.procedure where reference = :reference")
                        .param("reference", reference)
                        .query(Integer.class)
                        .single())
                .isEqualTo(2);
    }

    @Test
    void aRequestGetsItsReferenceWhenItStarts() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);

        String first = newRequests.start(draft, ana).orElseThrow().reference();
        String next = newRequests.start(draft, ana).orElseThrow().reference();

        // Other tests start requests of «Ajudas de custo» too, so only the year and the order are known
        int year = Year.now(Time.LISBON).getValue();
        assertThat(first).matches("AC-" + year + "-\\d{4}");
        assertThat(number(next)).isEqualTo(number(first) + 1);
    }

    @Test
    void aStartedRequestWaitsForItsRequesterAtTheRequestStep() {
        WorkflowSpecification specification = deploy("Ajudas de custo", "Todos os trabalhadores", 1);

        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        Procedures.Procedure started = procedures.find(reference).orElseThrow();
        assertThat(started.state()).isEqualTo(Procedures.STARTED);
        assertThat(started.currentStep())
                .isEqualTo(specification.steps().getFirst().id());
        assertThat(started.requester()).isEqualTo(PersonIds.of(ana));
        assertThat(participants(started.id())).containsExactly(PersonIds.of(ana));
    }

    @Test
    void aStartedRequestHasNoDataYet() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);

        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        assertThat(jdbc.sql("""
                                select count(*) from engine.request_data d join engine.procedure p on p.id = d.procedure
                                where p.reference = :reference""")
                        .param("reference", reference)
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    @Test
    void aRequestIsOnlyShownOnceItIsSubmitted() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);
        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        assertThat(requests.open(reference, ana)).isEmpty();
        newRequests.submit(reference, Map.of("destino", "Lisboa"), ana);
        assertThat(requests.open(reference, ana)).isPresent();
    }

    @Test
    void aStartedRequestHasTheFormOfItsWorkflow() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);
        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        assertThat(newRequests.form(reference, ana))
                .contains(new NewRequests.Form(
                        reference,
                        "Ajudas de custo",
                        new RequestData.Requester(
                                "Ana Ferreira", "Técnica Superior", "Divisão de Obras Municipais", "Rui Matos"),
                        List.of(DESTINO),
                        List.of()));
    }

    @Test
    void onlyItsRequesterFillsInARequestAndOnlyUntilItIsSubmitted() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);
        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        assertThat(newRequests.form(reference, carla)).isEmpty();
        newRequests.submit(reference, Map.of("destino", "Lisboa"), ana);
        assertThat(newRequests.form(reference, ana)).isEmpty();
    }

    @Test
    void aRequestStartsWithTheRequestersProfile() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);

        assertThat(newRequests.start(draft, ana).orElseThrow().requester())
                .isEqualTo(new RequestData.Requester(
                        "Ana Ferreira", "Técnica Superior", "Divisão de Obras Municipais", "Rui Matos"));
    }

    @Test
    void someoneWhoMayNotMakeTheRequestCannotStartIt() {
        deploy("Requisição de material", "Divisão Financeira", 1);

        assertThatThrownBy(() -> newRequests.start(draft, ana)).isInstanceOf(NotAllowedException.class);
    }

    @Test
    void someoneOfTheUnitThatMakesTheRequestCanStartIt() {
        deploy("Requisição de material", "Divisão Financeira", 1);
        Person carla = new Person(
                UUID.randomUUID().toString(),
                "Carla Dias",
                "Técnica da Divisão Financeira",
                "Divisão Financeira",
                "Rui Matos",
                List.of());

        assertThat(newRequests.start(draft, carla).orElseThrow().reference()).startsWith("RM-");
    }

    @Test
    void aWorkflowNeverDeployedCannotBeStarted() {
        assertThat(newRequests.start(UUID.randomUUID(), ana)).isEmpty();
    }

    @Test
    void aSubmittedRequestKeepsItsAnswersAndItsRequesterAsVersionOne() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);
        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        newRequests.submit(reference, Map.of("destino", "Lisboa"), ana);

        assertThat(procedures.request(procedures.find(reference).orElseThrow().id()))
                .isEqualTo(new RequestData(
                        1,
                        new RequestData.Requester(
                                "Ana Ferreira", "Técnica Superior", "Divisão de Obras Municipais", "Rui Matos"),
                        Map.of("destino", "Lisboa")));
    }

    @Test
    void aSubmittedRequestGoesOnToTheFirstReviewStep() {
        WorkflowSpecification specification = deploy("Ajudas de custo", "Todos os trabalhadores", 1);
        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        assertThat(newRequests.submit(reference, Map.of("destino", "Lisboa"), ana))
                .contains(new NewRequests.Submitted(reference, "Verificação financeira", "Divisão Financeira"));

        Procedures.Procedure submitted = procedures.find(reference).orElseThrow();
        assertThat(submitted.state()).isEqualTo(Procedures.IN_PROGRESS);
        assertThat(submitted.currentStep())
                .isEqualTo(specification.steps().get(1).id());
    }

    @Test
    void thePeopleWhoReviewTheFirstStepGetATask() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);
        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        newRequests.submit(reference, Map.of("destino", "Lisboa"), ana);

        assertThat(jdbc.sql("""
                                select c.person from engine.task_candidate c
                                join engine.task t on t.id = c.task join engine.procedure p on p.id = t.procedure
                                where p.reference = :reference and t.step = p.current_step""").param("reference", reference).query(UUID.class).list())
                .contains(Staff.id(carla))
                .doesNotContain(PersonIds.of(ana));
    }

    @Test
    void theHistoryShowsWhoSubmittedTheRequest() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);
        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        newRequests.submit(reference, Map.of("destino", "Lisboa"), ana);

        assertThat(auditLog.of(procedures.find(reference).orElseThrow().id()))
                .singleElement()
                .satisfies(entry -> {
                    assertThat(entry.action()).isEqualTo("submitted");
                    assertThat(entry.actor()).isEqualTo(PersonIds.of(ana));
                    assertThat(entry.details())
                            .containsEntry("version", 1)
                            .containsEntry("name", "Ana Ferreira")
                            .containsEntry("jobTitle", "Técnica Superior")
                            .containsEntry("nextStep", "Verificação financeira");
                });
    }

    @Test
    void aRequestWithAMistakeIsNotSubmitted() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);
        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        assertThatThrownBy(() -> newRequests.submit(reference, Map.of(), ana))
                .isInstanceOfSatisfying(
                        InvalidAnswersException.class,
                        invalid -> assertThat(invalid.fields()).containsEntry("destino", "Preencha «Destino»."));

        assertNothingWasSubmitted(reference);
    }

    @Test
    void aRequestIsSubmittedOnlyOnce() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);
        String reference = newRequests.start(draft, ana).orElseThrow().reference();
        newRequests.submit(reference, Map.of("destino", "Lisboa"), ana);

        assertThatThrownBy(() -> newRequests.submit(reference, Map.of("destino", "Porto"), ana))
                .isInstanceOf(AlreadySubmittedException.class);
        assertThat(procedures
                        .request(procedures.find(reference).orElseThrow().id())
                        .answers())
                .containsEntry("destino", "Lisboa");
    }

    @Test
    void twoSubmissionsAtOnceSubmitTheRequestOnce() throws Exception {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);
        String reference = newRequests.start(draft, ana).orElseThrow().reference();
        // Both wait at the gate, so they reach the request together, as a double click does
        CountDownLatch gate = new CountDownLatch(1);
        Callable<String> submitting = () -> {
            gate.await();
            try {
                newRequests.submit(reference, Map.of("destino", "Lisboa"), ana);
                return "submitted";
            } catch (AlreadySubmittedException already) {
                return "already submitted";
            }
        };
        try (ExecutorService two = Executors.newFixedThreadPool(2)) {
            List<Future<String>> results = List.of(two.submit(submitting), two.submit(submitting));
            gate.countDown();

            assertThat(List.of(results.get(0).get(), results.get(1).get()))
                    .containsExactlyInAnyOrder("submitted", "already submitted");
        }
    }

    @Test
    void onlyItsRequesterSubmitsARequest() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);
        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        assertThat(newRequests.submit(reference, Map.of("destino", "Lisboa"), carla))
                .isEmpty();
        assertNothingWasSubmitted(reference);
    }

    @Test
    void aRequestNeverStartedCannotBeSubmitted() {
        assertThat(newRequests.submit("AC-1999-0001", Map.of("destino", "Lisboa"), ana))
                .isEmpty();
    }

    @Test
    void aRequestNobodyCanReviewIsNotSubmittedAndTheHistoryKeepsTheAttempt() {
        // A unit nobody works in
        String empty = "Unidade " + UUID.randomUUID();
        deploy("Ajudas de custo", "Todos os trabalhadores", empty, 1);
        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        assertThatThrownBy(() -> newRequests.submit(reference, Map.of("destino", "Lisboa"), ana))
                .isInstanceOf(NobodyToHandleException.class);

        assertNothingWasSubmitted(reference);
        assertThat(auditLog.of(procedures.find(reference).orElseThrow().id()))
                .singleElement()
                .satisfies(entry -> {
                    assertThat(entry.action()).isEqualTo("failed");
                    assertThat(entry.actor()).isEqualTo(PersonIds.of(ana));
                    assertThat(entry.details())
                            .containsEntry("decision", "submitted")
                            .containsEntry("nextStep", "Verificação financeira")
                            .containsEntry("handledBy", empty);
                });
    }

    private void assertNothingWasSubmitted(String reference) {
        Procedures.Procedure procedure = procedures.find(reference).orElseThrow();
        assertThat(procedure.state()).isEqualTo(Procedures.STARTED);
        assertThat(count("select count(*) from engine.request_data where procedure = :procedure", procedure.id()))
                .isZero();
        assertThat(count("select count(*) from engine.task where procedure = :procedure", procedure.id()))
                .isZero();
    }

    private int count(String sql, UUID procedure) {
        return jdbc.sql(sql).param("procedure", procedure).query(Integer.class).single();
    }

    private WorkflowSpecification deploy(String name, String requestedBy, int revision) {
        return deploy(name, requestedBy, "Divisão Financeira", revision);
    }

    private WorkflowSpecification deploy(String name, String requestedBy, String reviewedBy, int revision) {
        return deploy(draft, name, requestedBy, reviewedBy, revision);
    }

    // A request, then a review of five working days
    private WorkflowSpecification deploy(UUID draft, String name, String requestedBy, String reviewedBy, int revision) {
        StepSpecification request = new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef("submission", "0.1.0"),
                "Pedido",
                requestedBy,
                null,
                List.of(),
                List.of(),
                List.of(DESTINO));
        StepSpecification review = new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef("review", "0.1.0"),
                "Verificação financeira",
                reviewedBy,
                5,
                List.of(),
                List.of(),
                List.of());
        List<StepSpecification> steps = List.of(request, review);
        WorkflowSpecification specification = new WorkflowSpecification(
                WorkflowSpecification.SCHEMA_VERSION, name, steps, Flows.asTheDesigner(steps));
        deployment.deploy(specification, new Publication("sofia", draft, revision));
        return specification;
    }

    // The names of these workflows that the person may start, in the order «Novo pedido» shows them.
    // Other tests deploy workflows of their own.
    private List<String> offeredTo(Person person, UUID... workflows) {
        List<UUID> these = List.of(workflows);
        return newRequests.startable(person).stream()
                .filter(offered -> these.contains(offered.workflow()))
                .map(NewRequests.Startable::name)
                .toList();
    }

    private List<UUID> participants(UUID procedure) {
        return jdbc.sql("select person from engine.participant where procedure = :procedure")
                .param("procedure", procedure)
                .query(UUID.class)
                .list();
    }

    private static int number(String reference) {
        return Integer.parseInt(reference.substring(reference.lastIndexOf('-') + 1));
    }
}
