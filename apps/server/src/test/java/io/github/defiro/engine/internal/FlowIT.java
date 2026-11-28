package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.engine.internal.Notes.NoteFrom;
import io.github.defiro.identity.Person;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.Transition;
import io.github.defiro.spec.WorkflowSpecification;
import java.util.List;
import java.util.UUID;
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
    static final Person RUI = new Person("rui", "Rui Matos", "Chefe de Divisão", UNIT, List.of());
    static final Person SEGUNDA = new Person("segunda", "Segunda Chefia", "Chefe de Divisão", UNIT, List.of());
    static final Person ANA = new Person("ana", "Ana Ferreira", "Técnica Superior", "Outra unidade", List.of());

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
        editor.put(task, "cert", "Outra", RUI);

        Decisions.Decided returned =
                decisions.sendBack(task, List.of(INCORRECT), "", RUI).orElseThrow();

        assertThat(returned.nextStep()).isEqualTo("Validação da chefia");
        assertThat(returned.handledBy()).isEqualTo(UNIT);
        Requests.Request seen = requests.open(reference, SEGUNDA).orElseThrow();
        assertThat(seen.status()).isEqualTo("in_progress");
        assertThat(seen.currentStep()).isEqualTo(chefia.id());
        assertThat(seen.notesFrom())
                .containsExactly(new NoteFrom("cert", "Datas do certificado", "Outra", "Rui Matos, Chefe de Divisão"));
        assertThat(seen.decision())
                .as("the request was not sent to its requester")
                .isNull();
        assertThat(decisions.take(returned.nextTask(), SEGUNDA)).isPresent();
        assertThat(history())
                .containsSubsequence(
                        "Rui Matos, Chefe de Divisão, devolveu para correção: " + INCORRECT + " com 1 nota",
                        "Passou ao passo «Validação da chefia», com " + UNIT);
    }

    @Test
    void itIsUndoneWhileNobodyDecidedThere() {
        UUID task = waitingAtFinanceira(new Transition(financeira.id(), "returned", chefia.id()));
        UUID next = decisions
                .sendBack(task, List.of(INCORRECT), MESSAGE, RUI)
                .orElseThrow()
                .nextTask();

        assertThat(decisions.undo(task, RUI).orElseThrow().step()).isEqualTo("Verificação financeira");
        assertThat(asAna().currentStep()).isEqualTo(financeira.id());
        assertThat(decisions.take(next, SEGUNDA)).as("the task it had opened").isEmpty();
    }

    @Test
    void itIsNoLongerUndoneOnceSomeoneDecidedThere() {
        UUID task = waitingAtFinanceira(
                new Transition(financeira.id(), "returned", chefia.id()),
                new Transition(chefia.id(), "approved", financeira.id()));
        UUID next = decisions
                .sendBack(task, List.of(INCORRECT), MESSAGE, RUI)
                .orElseThrow()
                .nextTask();
        decisions.take(next, SEGUNDA);
        decisions.approve(next, SEGUNDA);

        assertThatThrownBy(() -> decisions.undo(task, RUI))
                .isInstanceOf(NoLongerUndoableException.class)
                .hasMessage("Já não é possível desfazer: o pedido já foi tratado no passo «Validação da chefia».");
    }

    @Test
    void aRejectionFollowsItsTransitionToo() {
        UUID task = waitingAtFinanceira(new Transition(financeira.id(), "rejected", chefia.id()));

        Decisions.Decided rejected =
                decisions.reject(task, List.of(LATE), MESSAGE, RUI).orElseThrow();

        assertThat(rejected.nextStep()).isEqualTo("Validação da chefia");
        assertThat(asAna().status()).isEqualTo("in_progress");
        assertThat(asAna().currentStep()).isEqualTo(chefia.id());
    }

    @Test
    void anApprovalMayGoBackToAnEarlierStep() {
        UUID task = waitingAtFinanceira(new Transition(financeira.id(), "approved", chefia.id()));

        assertThat(decisions.approve(task, RUI).orElseThrow().nextStep()).isEqualTo("Validação da chefia");
        assertThat(asAna().currentStep()).isEqualTo(chefia.id());
    }

    @Test
    void whateverGoesToTheRequestGoesToTheRequesterWithNoTask() {
        UUID task = waitingAtFinanceira(new Transition(financeira.id(), "approved", request.id()));
        editor.put(task, "cert", "Outra", RUI);

        Decisions.Decided approved = decisions.approve(task, RUI).orElseThrow();

        assertThat(approved.nextTask()).isNull();
        assertThat(openTasks()).isZero();
        assertThat(asAna().status()).isEqualTo("returned");
        assertThat(asAna().decision()).isEqualTo(new Requests.Decision("Rui Matos, Chefe de Divisão", List.of(), null));
        assertThat(asAna().notesFrom()).extracting(NoteFrom::text).containsExactly("Outra");
        assertThat(decisions.undo(task, RUI)).isPresent();
        assertThat(asAna().status()).isEqualTo("in_progress");
    }

    @Test
    void aDecisionWithNoTransitionIsRefusedAndChangesNothing() {
        UUID task = waitingAtFinanceira();
        editor.put(task, "cert", "Outra", RUI);

        assertThatThrownBy(() -> decisions.approve(task, RUI)).isInstanceOf(NoTransitionException.class);
        assertThatThrownBy(() -> decisions.sendBack(task, List.of(INCORRECT), MESSAGE, RUI))
                .isInstanceOf(NoTransitionException.class);
        assertThatThrownBy(() -> decisions.reject(task, List.of(LATE), MESSAGE, RUI))
                .isInstanceOf(NoTransitionException.class);

        Requests.Request seen = requests.open(reference, RUI).orElseThrow();
        assertThat(seen.status()).isEqualTo("in_progress");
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

        assertThat(requests.open(reference, RUI).orElseThrow().outcomes())
                .containsEntry("approved", new Requests.Destination("review", "Validação final", UNIT))
                .containsEntry("returned", new Requests.Destination("requester", "Pedido", null))
                .containsEntry("rejected", new Requests.Destination("end", null, null));
    }

    private UUID waitingAtFinanceira(Transition... transitions) {
        UUID draft = UUID.randomUUID();
        int version = deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION,
                        "Ajudas de custo",
                        List.of(request, chefia, financeira, end),
                        List.of(transitions)),
                new Publication("sofia", draft, 1));
        UUID task = seed.submit(
                        reference,
                        draft,
                        version,
                        request.id(),
                        financeira,
                        new RequestData.Requester(
                                "ana", "Ana Ferreira", "Técnica Superior", "Outra unidade", "Rui Matos"),
                        List.of(new RequestData.Answer("cert", "Datas do certificado", "08/11/2026 a 09/11/2026")))
                .task();
        decisions.take(task, RUI);
        return task;
    }

    private Requests.Request asAna() {
        return requests.open(reference, ANA).orElseThrow();
    }

    private List<String> history() {
        return asAna().history().stream().map(History.Line::text).toList();
    }

    private int openTasks() {
        return jdbc.sql("""
                        select count(*) from engine.task t join engine.procedure p on p.id = t.procedure_id
                        where p.reference = :reference and t.status = 'open'""").param("reference", reference).query(Integer.class).single();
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
                List.of());
    }
}
