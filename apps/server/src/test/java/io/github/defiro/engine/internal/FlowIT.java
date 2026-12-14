package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.engine.internal.Notes.NoteFrom;
import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.Transition;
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

// A decision takes the request where the workflow's transitions say, from the step it is at, even
// where the Designer sends none today: a return to a review step, a rejection that goes on, an
// approval back to the requester, or no transition at all. The request waits at the third step.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class FlowIT {

    static final String UNIT = "Divisão de Obras Municipais";
    static final String INCORRECT = "Preenchido incorretamente";
    static final String LATE = "Fora do prazo legal";
    static final String MESSAGE = "Corrija a data de regresso e junte o certificado, por favor.";
    static final FieldSpecification CERTIFICATE_STARTS =
            new FieldSpecification("certIni", "Início do certificado", "date", true, List.of());

    // They join before the request is submitted, so they are the candidates of its tasks
    Person rui;
    Person segunda;
    Person ana;
    Person publisher;

    @Autowired
    Staff staff;

    @BeforeEach
    void theOrganization() {
        staff.startWithNobody();
        rui = staff.join("Rui Matos", UNIT, "Chefe de Divisão");
        segunda = staff.join("Segunda Chefia", UNIT, "Chefe de Divisão");
        ana = staff.join("Ana Ferreira", "Outra unidade", "Técnica Superior");
        publisher = staff.join("Sofia Almeida", null, null);
    }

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
    JdbcClient jdbc;

    final String reference = "IT-" + UUID.randomUUID().toString().substring(0, 8);
    final StepSpecification request = step("Pedido", "submission");
    final StepSpecification chefia = step("Validação da chefia", "review");
    final StepSpecification financeira = step("Verificação financeira", "review");
    final StepSpecification end = step("Validação final", "final-validation");

    @Test
    void aReturnToAReviewStepGoesOnThereWithItsTaskAndTheNotes() {
        UUID task = waitingAtFinanceira(new Transition(financeira.id(), "returned", chefia.id()));
        editor.put(task, "certIni", "Outra", rui);

        Decisions.Decided returned =
                decisions.sendBack(task, List.of(INCORRECT), "", rui).orElseThrow();

        assertThat(returned.nextStep()).isEqualTo("Validação da chefia");
        assertThat(returned.handledBy()).isEqualTo(UNIT);
        Requests.Request seen = requests.open(reference, segunda).orElseThrow();
        assertThat(seen.status()).isEqualTo("in-progress");
        assertThat(seen.currentStep()).isEqualTo(chefia.id());
        assertThat(seen.notesFrom())
                .containsExactly(
                        new NoteFrom("certIni", "Início do certificado", "Outra", "Rui Matos, Chefe de Divisão"));
        assertThat(seen.decision())
                .as("the request was not sent to its requester")
                .isNull();
        assertThat(decisions.take(returned.nextTask(), segunda)).isPresent();
        assertThat(history())
                .containsSubsequence(
                        "Rui Matos, Chefe de Divisão, devolveu para correção: " + INCORRECT + " com 1 nota",
                        "Passou ao passo «Validação da chefia», com " + UNIT);
    }

    @Test
    void itIsUndoneWhileNobodyDecidedThere() {
        UUID task = waitingAtFinanceira(new Transition(financeira.id(), "returned", chefia.id()));
        UUID next = decisions
                .sendBack(task, List.of(INCORRECT), MESSAGE, rui)
                .orElseThrow()
                .nextTask();

        assertThat(decisions.undo(task, rui).orElseThrow().step()).isEqualTo("Verificação financeira");
        assertThat(asAna().currentStep()).isEqualTo(financeira.id());
        assertThatThrownBy(() -> decisions.take(next, segunda))
                .as("the task it had opened is no longer open: Segunda waits while Rui changes his step")
                .isInstanceOf(WaitException.class);
    }

    @Test
    void itIsNoLongerUndoneOnceSomeoneDecidedThere() {
        UUID task = waitingAtFinanceira(
                new Transition(financeira.id(), "returned", chefia.id()),
                new Transition(chefia.id(), "approved", financeira.id()));
        UUID next = decisions
                .sendBack(task, List.of(INCORRECT), MESSAGE, rui)
                .orElseThrow()
                .nextTask();
        decisions.take(next, segunda);
        decisions.approve(next, Map.of(), segunda);

        assertThatThrownBy(() -> decisions.undo(task, rui))
                .isInstanceOf(NoLongerUndoableException.class)
                .hasMessage(
                        "Já não é possível desfazer: o pedido já foi tratado no passo «Validação da chefia». Comunique o caso a um superior.");
    }

    @Test
    void aRejectionFollowsItsTransitionToo() {
        UUID task = waitingAtFinanceira(new Transition(financeira.id(), "rejected", chefia.id()));

        Decisions.Decided rejected =
                decisions.reject(task, List.of(LATE), MESSAGE, rui).orElseThrow();

        assertThat(rejected.nextStep()).isEqualTo("Validação da chefia");
        assertThat(asAna().status()).isEqualTo("in-progress");
        assertThat(asAna().currentStep()).isEqualTo(chefia.id());
    }

    @Test
    void anApprovalMayGoBackToAnEarlierStep() {
        UUID task = waitingAtFinanceira(new Transition(financeira.id(), "approved", chefia.id()));

        assertThat(decisions.approve(task, Map.of(), rui).orElseThrow().nextStep())
                .isEqualTo("Validação da chefia");
        assertThat(asAna().currentStep()).isEqualTo(chefia.id());
    }

    @Test
    void whateverGoesToTheRequestGoesToTheRequesterWithNoTask() {
        UUID task = waitingAtFinanceira(new Transition(financeira.id(), "approved", request.id()));
        editor.put(task, "certIni", "Outra", rui);

        Decisions.Decided approved = decisions.approve(task, Map.of(), rui).orElseThrow();

        assertThat(approved.nextTask()).isNull();
        assertThat(openTasks()).isZero();
        assertThat(asAna().status()).isEqualTo("returned");
        assertThat(asAna().decision()).isEqualTo(new Requests.Decision("Rui Matos, Chefe de Divisão", List.of(), null));
        assertThat(asAna().notesFrom()).extracting(NoteFrom::text).containsExactly("Outra");
        assertThat(decisions.undo(task, rui)).isPresent();
        assertThat(asAna().status()).isEqualTo("in-progress");
    }

    @Test
    void aDecisionWithNoTransitionIsRefusedAndChangesNothing() {
        UUID task = waitingAtFinanceira();
        editor.put(task, "certIni", "Outra", rui);

        assertThatThrownBy(() -> decisions.approve(task, Map.of(), rui)).isInstanceOf(NoTransitionException.class);
        assertThatThrownBy(() -> decisions.sendBack(task, List.of(INCORRECT), MESSAGE, rui))
                .isInstanceOf(NoTransitionException.class);
        assertThatThrownBy(() -> decisions.reject(task, List.of(LATE), MESSAGE, rui))
                .isInstanceOf(NoTransitionException.class);

        Requests.Request seen = requests.open(reference, rui).orElseThrow();
        assertThat(seen.status()).isEqualTo("in-progress");
        assertThat(seen.currentStep()).isEqualTo(financeira.id());
        assertThat(seen.task()).isEqualTo(task);
        assertThat(seen.notes()).hasSize(1);
        assertThat(seen.outcomes()).isEmpty();
    }

    @Test
    void theReviewerIsToldWhereEachDecisionTakesTheRequest() {
        waitingAtFinanceira(
                new Transition(financeira.id(), "approved", end.id()),
                new Transition(financeira.id(), "returned", request.id()),
                new Transition(financeira.id(), "rejected", null));

        assertThat(requests.open(reference, rui).orElseThrow().outcomes())
                .containsEntry("approved", new Requests.Destination("review", "Validação final", UNIT))
                .containsEntry("returned", new Requests.Destination("requester", "Pedido", null))
                .containsEntry("rejected", new Requests.Destination("end", null, null));
    }

    @Test
    void aDecisionThatNeedsReasonsIsNotOfferedWhenTheStepHasNone() {
        // As the Designer publishes it, a step may have reasons of one kind only (Pedro, 2026-11-29)
        StepSpecification onlyReturns = new StepSpecification(
                financeira.id(),
                financeira.plugin(),
                financeira.name(),
                UNIT,
                null,
                List.of(INCORRECT),
                List.of(),
                List.of());
        waitingAt(
                onlyReturns,
                new Transition(financeira.id(), "returned", request.id()),
                new Transition(financeira.id(), "rejected", null));

        assertThat(requests.open(reference, rui).orElseThrow().outcomes()).containsOnlyKeys("returned");
    }

    private UUID waitingAtFinanceira(Transition... transitions) {
        return waitingAt(financeira, transitions);
    }

    private UUID waitingAt(StepSpecification financeira, Transition... transitions) {
        UUID draft = UUID.randomUUID();
        int version = deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION,
                        "Ajudas de custo",
                        List.of(request, chefia, financeira, end),
                        List.of(transitions)),
                new Publication(publisher.id(), draft, 1));
        UUID task = seed.submit(
                        reference,
                        draft,
                        version,
                        financeira,
                        ana.id(),
                        new RequestData.Requester("Ana Ferreira", "Técnica Superior", "Outra unidade", "Rui Matos"),
                        Map.of("certIni", "2026-11-08"))
                .task();
        decisions.take(task, rui);
        return task;
    }

    private Requests.Request asAna() {
        return requests.open(reference, ana).orElseThrow();
    }

    // The history is the reviewers': Ana, its requester, gets the request's state instead (UC25)
    private List<String> history() {
        return requests.open(reference, rui).orElseThrow().history().stream()
                .map(History.Line::text)
                .toList();
    }

    private int openTasks() {
        return jdbc.sql("""
                        select count(*) from engine.task t join engine.procedure p on p.id = t.procedure
                        where p.reference = :reference and t.completed_at is null""").param("reference", reference).query(Integer.class).single();
    }

    private static StepSpecification step(String name, String plugin) {
        return new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef(plugin, "0.1.0"),
                name,
                UNIT,
                null,
                List.of(INCORRECT),
                List.of(LATE),
                "submission".equals(plugin) ? List.of(CERTIFICATE_STARTS) : List.of());
    }
}
