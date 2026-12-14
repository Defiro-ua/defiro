package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

// What the UC18 scenarios do not reach: races, late reviewers, and who sees what afterwards.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ReturnAndRejectIT {

    static final String INCORRECT = "Preenchido incorretamente";
    static final String MISSING = "Falta documento comprovativo";
    static final String LATE = "Fora do prazo legal";
    static final String MESSAGE = "Corrija a data de regresso e junte o certificado, por favor.";
    static final String NOTE = "Falta o certificado de presença com o carimbo da entidade formadora.";

    static final String UNIT = "Divisão de Obras Municipais";
    static final RequestData.Requester REQUESTER =
            new RequestData.Requester("Ana Ferreira", "Técnica Superior", UNIT, "Rui Matos");
    static final FieldSpecification CERTIFICATE_STARTS =
            new FieldSpecification("certIni", "Início do certificado", "date", true, List.of());

    // They join before the request is submitted, so they are the candidates of its tasks
    Person rui;
    Person segunda;
    Person ana;
    Person publisher;

    @Autowired
    Staff staff;

    @Autowired
    Decisions decisions;

    @Autowired
    Requests requests;

    @Autowired
    NoteEditor editor;

    @Autowired
    ProcedureSeed seed;

    @Autowired
    Deployment deployment;

    @Autowired
    Corrections corrections;

    @Autowired
    JdbcClient jdbc;

    final String reference = "IT-" + UUID.randomUUID().toString().substring(0, 8);
    StepSpecification request;
    StepSpecification review;
    ProcedureSeed.Submitted submitted;
    UUID task;

    @BeforeEach
    void ruiTookTheRequestAnaSubmitted() {
        staff.startWithNobody();
        rui = staff.join("Rui Matos", UNIT, "Chefe de Divisão");
        segunda = staff.join("Segunda Chefia", UNIT, "Chefe de Divisão");
        ana = staff.join("Ana Ferreira", "Outra unidade", "Técnica Superior");
        publisher = staff.join("Sofia Almeida", null, null);
        request = step("Pedido", "submission", List.of(), List.of());
        review = step("Validação da chefia", "final-validation", List.of(INCORRECT, MISSING), List.of(LATE));
        UUID draft = UUID.randomUUID();
        int version = deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION,
                        "Ajudas de custo",
                        List.of(request, review),
                        Flows.asTheDesigner(List.of(request, review))),
                new Publication(publisher.id(), draft, 1));
        submitted =
                seed.submit(reference, draft, version, review, ana.id(), REQUESTER, Map.of("certIni", "2026-11-08"));
        task = submitted.task();
        decisions.take(task, rui);
    }

    @Test
    void reasonsAreKeptOnceInTheOrderOfTheWorkflow() {
        decisions.sendBack(task, List.of(MISSING, INCORRECT, MISSING), MESSAGE, rui);

        assertThat(asAna().decision().reasons()).containsExactly(INCORRECT, MISSING);
    }

    @Test
    void aReasonOfTheListDoesNotCoverOneThatIsNot() {
        assertThatThrownBy(() -> decisions.sendBack(task, List.of(INCORRECT, LATE), MESSAGE, rui))
                .isInstanceOf(InvalidDecisionException.class);
        assertThat(asAna().status()).isEqualTo("in-progress");
    }

    @Test
    void noListOfReasonsIsNoReason() {
        assertThatThrownBy(() -> decisions.reject(task, null, MESSAGE, rui))
                .isInstanceOf(InvalidDecisionException.class);
    }

    @Test
    void aMessageOfBlanksIsNoMessage() {
        assertThatThrownBy(() -> decisions.sendBack(task, List.of(INCORRECT), " \n ", rui))
                .isInstanceOf(InvalidDecisionException.class);
        assertThatThrownBy(() -> decisions.reject(task, List.of(LATE), null, rui))
                .isInstanceOf(InvalidDecisionException.class);
    }

    @Test
    void aMessageMayHaveAThousandCharacters() {
        assertThat(decisions.reject(task, List.of(LATE), "x".repeat(1000), rui)).isPresent();
    }

    @Test
    void aRefusedDecisionLeavesTheTaskAndItsNotesAsTheyWere() {
        editor.put(task, "certIni", NOTE, rui);

        assertThatThrownBy(() -> decisions.reject(task, List.of(LATE), "", rui))
                .isInstanceOf(InvalidDecisionException.class);

        Requests.Request seen = requests.open(reference, rui).orElseThrow();
        assertThat(seen.task()).isEqualTo(task);
        assertThat(seen.notes()).extracting(Notes.Note::text).containsExactly(NOTE);
    }

    @Test
    void anUntakenTaskIsNeitherReturnedNorRejected() {
        decisions.release(task, rui);

        assertThatThrownBy(() -> decisions.sendBack(task, List.of(INCORRECT), MESSAGE, rui))
                .isInstanceOf(NotAllowedException.class);
        assertThatThrownBy(() -> decisions.reject(task, List.of(LATE), MESSAGE, rui))
                .isInstanceOf(NotAllowedException.class);
    }

    @Test
    void thereIsNothingToReturnOrRejectOnAnUnknownTask() {
        assertThat(decisions.sendBack(UUID.randomUUID(), List.of(INCORRECT), MESSAGE, rui))
                .isEmpty();
        assertThat(decisions.reject(UUID.randomUUID(), List.of(LATE), MESSAGE, rui))
                .isEmpty();
    }

    @Test
    void whoComesLateIsToldWhoReturnedOrRejected() {
        decisions.sendBack(task, List.of(INCORRECT), MESSAGE, rui);

        assertThatThrownBy(() -> decisions.approve(task, Map.of(), segunda))
                .isInstanceOf(AlreadyDecidedException.class)
                .hasMessage("Este pedido já foi tratado por Rui Matos, Chefe de Divisão.");
    }

    @Test
    void whoComesLateIsToldTheDecisionThatStandsNotAnUndoneOne() {
        decisions.approve(task, Map.of(), rui);
        decisions.undo(task, rui);
        decisions.release(task, rui);
        decisions.take(task, segunda);
        decisions.reject(task, List.of(LATE), MESSAGE, segunda);

        assertThatThrownBy(() -> decisions.reject(task, List.of(LATE), MESSAGE, rui))
                .isInstanceOf(AlreadyDecidedException.class)
                .hasMessage("Este pedido já foi tratado por Segunda Chefia, Chefe de Divisão.");
    }

    @Test
    void ofTwoDecisionsAtTheSameTimeOnlyOneCounts() throws Exception {
        // A double click on «Rejeitar o pedido»
        List<Boolean> rejected = Flows.race(() -> {
            try {
                return decisions.reject(task, List.of(LATE), MESSAGE, rui).isPresent();
            } catch (AlreadyDecidedException late) {
                return false;
            }
        });

        assertThat(rejected).containsExactlyInAnyOrder(true, false);
        assertThat(entries("rejected")).isEqualTo(1);
    }

    @Test
    void ofTwoUndosAtTheSameTimeOnlyOneCounts() throws Exception {
        decisions.sendBack(task, List.of(INCORRECT), MESSAGE, rui);

        List<Boolean> undone = Flows.race(() -> {
            try {
                return decisions.undo(task, rui).isPresent();
            } catch (NotAllowedException | NoLongerUndoableException late) {
                return false;
            }
        });

        assertThat(undone).containsExactlyInAnyOrder(true, false);
        assertThat(entries("undone")).isEqualTo(1);
    }

    @Test
    void aRejectionClosesTheProcedureAndUndoingItOpensItAgain() {
        decisions.reject(task, List.of(LATE), MESSAGE, rui);
        assertThat(closed()).isTrue();

        decisions.undo(task, rui);
        assertThat(closed()).isFalse();
        assertThat(asAna().status()).isEqualTo("in-progress");
    }

    @Test
    void anUndoneReturnCanBeFollowedByAnotherDecision() {
        decisions.sendBack(task, List.of(INCORRECT), MESSAGE, rui);
        decisions.undo(task, rui);

        assertThat(decisions.reject(task, List.of(LATE), MESSAGE, rui)).isPresent();
        assertThat(asAna().decision().reasons()).containsExactly(LATE);
    }

    @Test
    void aReturnIsNoLongerUndoneOnceTheRequestCameBackAndWasReturnedAgain() {
        decisions.sendBack(task, List.of(INCORRECT), MESSAGE, rui);
        resubmit();
        UUID again = seed.openTask(submitted).orElseThrow();
        decisions.take(again, segunda);
        decisions.sendBack(again, List.of(MISSING), MESSAGE, segunda);

        assertThatThrownBy(() -> decisions.undo(task, rui))
                .isInstanceOf(NoLongerUndoableException.class)
                .hasMessage(
                        "Já não é possível desfazer: o pedido já foi tratado no passo «Pedido». Comunique o caso a um superior.");
        assertThat(asAna().status()).isEqualTo("returned");
    }

    @Test
    void aResubmittedRequestGoesOnWithNoDecisionToShow() {
        decisions.sendBack(task, List.of(INCORRECT), MESSAGE, rui);
        resubmit();

        assertThat(asAna().status()).isEqualTo("in-progress");
        assertThat(asAna().decision()).isNull();
    }

    @Test
    void theRequesterSeesWhoReturnedItWhyAndTheMessage() {
        decisions.sendBack(task, List.of(INCORRECT), MESSAGE, rui);

        assertThat(asAna().decision())
                .isEqualTo(new Requests.Decision("Rui Matos, Chefe de Divisão", List.of(INCORRECT), MESSAGE));
        assertThat(asAna().mine()).isTrue();
    }

    @Test
    void theOthersSeeWhoDecidedButTheRequestIsNotTheirs() {
        decisions.reject(task, List.of(LATE), MESSAGE, rui);

        Requests.Request seen = requests.open(reference, rui).orElseThrow();
        assertThat(seen.decision().by()).isEqualTo("Rui Matos, Chefe de Divisão");
        assertThat(seen.mine()).isFalse();
    }

    @Test
    void theReviewerSeesTheReasonsOfEachStep() {
        Requests.Request seen = requests.open(reference, rui).orElseThrow();

        assertThat(seen.path())
                .extracting(Requests.Step::returnReasons, Requests.Step::rejectReasons)
                .containsExactly(tuple(List.of(), List.of()), tuple(List.of(INCORRECT, MISSING), List.of(LATE)));
    }

    private Requests.Request asAna() {
        return requests.open(reference, ana).orElseThrow();
    }

    private boolean closed() {
        return jdbc.sql("select closed_at is not null from engine.procedure where id = :id")
                .param("id", submitted.procedure())
                .query(Boolean.class)
                .single();
    }

    private int entries(String action) {
        return jdbc.sql("select count(*) from engine.audit_entry where action = :action and task = :task")
                .param("action", action)
                .param("task", task)
                .query(Integer.class)
                .single();
    }

    // Ana sends the returned request again, as she submitted it (UC20)
    private void resubmit() {
        corrections.resubmit(reference, 1, Map.of("certIni", "2026-11-08"), ana);
    }

    private static StepSpecification step(
            String name, String plugin, List<String> returnReasons, List<String> rejectReasons) {
        return new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef(plugin, "0.1.0"),
                name,
                UNIT,
                null,
                returnReasons,
                rejectReasons,
                "submission".equals(plugin) ? List.of(CERTIFICATE_STARTS) : List.of());
    }
}
