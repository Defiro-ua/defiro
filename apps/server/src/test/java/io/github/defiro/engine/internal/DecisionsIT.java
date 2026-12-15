package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class DecisionsIT {

    // A unit handles the steps, so the test needs no group ids.
    static final String UNIT = "Divisão Financeira";

    @Autowired
    Decisions decisions;

    @Autowired
    ProcedureSeed seed;

    @Autowired
    Corrections corrections;

    @Autowired
    NoteEditor noteEditor;

    @Autowired
    Deployment deployment;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    Staff staff;

    @Autowired
    OrganizationPeople people;

    static final String MISSING = "Falta documento comprovativo";

    static final RequestData.Requester ANA =
            new RequestData.Requester("Ana Ferreira", "Técnica Superior", "Divisão de Obras Municipais", "Rui Matos");

    // The candidates are chosen when a task is created, from the people defiro knows (UC01)
    static final List<String> REVIEWERS = List.of("carla", "outra", "rui", "segunda", "primeira", "segundo");

    final Map<String, Person> organization = new HashMap<>();
    Person publisher;

    @BeforeEach
    void organization() {
        staff.startWithNobody();
        REVIEWERS.forEach(name -> organization.put(name, staff.join(name, UNIT, "Técnica da Divisão Financeira")));
        organization.put("Rui Matos", staff.join("Rui Matos", UNIT, "Chefe de Divisão"));
        // The requester, in another unit: never a candidate
        organization.put("Ana Ferreira", staff.join("Ana Ferreira", ANA.unit(), ANA.jobTitle()));
        publisher = staff.join("Sofia Almeida", null, null);
    }

    final String reference = "IT-" + UUID.randomUUID().toString().substring(0, 8);

    @Test
    void approvingTheLastStepClosesTheProcedure() {
        ProcedureSeed.Submitted submitted = submit(step("Pedido", "submission"), step("Validação final", "review"));

        assertThat(takeAndApprove(submitted.task(), person("carla")))
                .hasValueSatisfying(approved -> assertThat(approved.nextStep()).isNull());
        assertThat(jdbc.sql("select state from engine.procedure where id = :id")
                        .param("id", submitted.procedure())
                        .query(String.class)
                        .single())
                .isEqualTo("closed");
    }

    // Closing is UC22's own action: the final validation is closed, never approved
    @Test
    void approvingAFinalValidationIsRefused() {
        ProcedureSeed.Submitted submitted =
                submit(step("Pedido", "submission"), step("Validação final", "final-validation"));
        Person carla = person("carla");
        decisions.take(submitted.task(), carla);

        assertThatThrownBy(() -> decisions.approve(submitted.task(), Map.of(), carla))
                .isInstanceOf(InvalidDecisionException.class);
        assertThat(jdbc.sql("select completed_at is null from engine.task where id = :id")
                        .param("id", submitted.task())
                        .query(Boolean.class)
                        .single())
                .as("the task is still open")
                .isTrue();
    }

    @Test
    void undoingTheApprovalOfTheLastStepOpensTheProcedureAgain() {
        ProcedureSeed.Submitted submitted = submit(step("Pedido", "submission"), step("Validação final", "review"));
        takeAndApprove(submitted.task(), person("carla"));

        assertThat(decisions.undo(submitted.task(), person("carla"))).isPresent();
        assertThat(jdbc.sql("select state from engine.procedure where id = :id")
                        .param("id", submitted.procedure())
                        .query(String.class)
                        .single())
                .isEqualTo("in-progress");
    }

    @Test
    void aTaskNobodyApprovedHasNothingToUndo() {
        ProcedureSeed.Submitted submitted = submit(step("Pedido", "submission"), step("Validação final", "review"));

        assertThatThrownBy(() -> decisions.undo(submitted.task(), person("carla")))
                .isInstanceOf(NotAllowedException.class);
    }

    @Test
    void anUndoneApprovalCanBeMadeAgain() {
        ProcedureSeed.Submitted submitted = submit(step("Pedido", "submission"), step("Validação final", "review"));
        takeAndApprove(submitted.task(), person("carla"));
        decisions.undo(submitted.task(), person("carla"));

        assertThat(takeAndApprove(submitted.task(), person("carla"))).isPresent();
    }

    @Test
    void anApprovalIsNoLongerUndoneOnceTheRequestCameBackAndWasApprovedAgain() {
        StepSpecification first = step("Validação da chefia", "review");
        StepSpecification second = step("Verificação financeira", "review", List.of(MISSING));
        ProcedureSeed.Submitted submitted = submit(step("Pedido", "submission"), first, second);
        UUID carlasTask =
                takeAndApprove(submitted.task(), person("rui")).orElseThrow().nextTask();
        // Returned at the next step and resubmitted (UC18, UC20): back to the first review, where
        // Segunda approves
        decisions.take(carlasTask, person("carla"));
        decisions.sendBack(carlasTask, List.of(MISSING), "Mensagem de devolução", person("carla"));
        corrections.resubmit(reference, 1, Map.of(), person("Ana Ferreira"));
        UUID secondsNextTask = takeAndApprove(seed.openTask(submitted).orElseThrow(), person("segunda"))
                .orElseThrow()
                .nextTask();

        assertThatThrownBy(() -> decisions.undo(submitted.task(), person("rui")))
                .isInstanceOf(NoLongerUndoableException.class);
        assertThat(jdbc.sql("select completed_at is null from engine.task where id = :id")
                        .param("id", secondsNextTask)
                        .query(Boolean.class)
                        .single())
                .as("the task Segunda's approval opened is open")
                .isTrue();
    }

    @Test
    void whileTheApprovalBeforeIsUndoneTheNextReviewerWaits() {
        StepSpecification second = step("Verificação financeira", "review");
        ProcedureSeed.Submitted submitted =
                submit(step("Pedido", "submission"), step("Validação da chefia", "review"), second);
        Person rui = person("Rui Matos");
        UUID next = takeAndApprove(submitted.task(), rui).orElseThrow().nextTask();
        Person carla = person("carla");
        decisions.take(next, carla);
        // Undoing does not wait for Carla, who took the next task but did not decide it (Pedro, 2026-11-29)
        assertThat(decisions.undo(submitted.task(), rui)).isPresent();

        String wait = "Aguarde um momento, Rui Matos, Chefe de Divisão, está a alterar o passo anterior.";
        assertThatThrownBy(() -> decisions.approve(next, Map.of(), carla))
                .isInstanceOf(WaitException.class)
                .hasMessage(wait);
        assertThatThrownBy(() -> decisions.take(next, carla)).hasMessage(wait);
        assertThatThrownBy(() -> decisions.release(next, carla)).hasMessage(wait);
        assertThatThrownBy(() -> noteEditor.delete(next, "regresso", carla)).hasMessage(wait);
        // Only the candidates of the withdrawn task learn who is changing the step before
        assertThatThrownBy(() -> decisions.release(next, person("Ana Ferreira")))
                .isInstanceOf(NotAllowedException.class);
    }

    @Test
    void onceTheStepBeforeIsDecidedAgainTheLateReviewerIsToldWhoDidIt() {
        StepSpecification second = step("Verificação financeira", "review");
        ProcedureSeed.Submitted submitted =
                submit(step("Pedido", "submission"), step("Validação da chefia", "review"), second);
        Person rui = person("Rui Matos");
        UUID next = takeAndApprove(submitted.task(), rui).orElseThrow().nextTask();
        // Carla had found the task just before the undo withdrew it
        decisions.undo(submitted.task(), rui);
        UUID again = takeAndApprove(submitted.task(), rui).orElseThrow().nextTask();

        assertThat(again).as("a new task for the next step").isNotEqualTo(next);
        assertThatThrownBy(() -> decisions.approve(next, Map.of(), person("carla")))
                .isInstanceOf(AlreadyDecidedException.class)
                .hasMessage("Este pedido já foi tratado por Rui Matos, Chefe de Divisão.");
    }

    @Test
    void aStepNobodyCanHandleIsNotReachedAndTheAttemptIsLogged() {
        StepSpecification financeira = step("Verificação financeira", "review");
        ProcedureSeed.Submitted submitted =
                submit(step("Pedido", "submission"), financeira, nobodysStep("Validação final"));
        Person carla = person("carla");
        decisions.take(submitted.task(), carla);

        assertThatThrownBy(() -> decisions.approve(submitted.task(), Map.of(), carla))
                .isInstanceOf(NobodyToHandleException.class)
                .hasMessage(
                        "Não é possível passar ao passo «Validação final»: ninguém o pode tratar (Recursos Humanos)."
                                + " Comunique o caso a um superior.");

        // Nothing changed: the task is still Carla's to decide, at the same step, and no task was opened
        assertThat(jdbc.sql("select count(*) from engine.task where procedure = :procedure")
                        .param("procedure", submitted.procedure())
                        .query(Integer.class)
                        .single())
                .isEqualTo(1);
        assertThat(jdbc.sql("""
                        select t.completed_at is null and t.taken_by is not null and p.current_step = t.step
                        from engine.task t join engine.procedure p on p.id = t.procedure where t.id = :task""")
                        .param("task", submitted.task())
                        .query(Boolean.class)
                        .single())
                .isTrue();
        // Only the attempt was kept
        assertThat(jdbc.sql("select action from engine.audit_entry where procedure = :procedure order by id")
                        .param("procedure", submitted.procedure())
                        .query(String.class)
                        .list())
                .containsExactly("submitted", "taken", "failed");
        assertThat(entries("failed", submitted.task())).isEqualTo(1);
    }

    @Test
    void aRequestIsNotSubmittedToAStepNobodyCanHandle() {
        assertThatThrownBy(() -> submit(step("Pedido", "submission"), nobodysStep("Validação final")))
                .isInstanceOf(NobodyToHandleException.class);
    }

    @Test
    void thereIsNoDecisionOnAnUnknownTask() {
        assertThat(decisions.approve(UUID.randomUUID(), Map.of(), person("carla")))
                .isEmpty();
    }

    @Test
    void ofTwoPeopleTakingTheTaskAtTheSameTimeOnlyOneDoes() throws Exception {
        ProcedureSeed.Submitted submitted = submit(step("Pedido", "submission"), step("Validação final", "review"));
        Queue<String> racers = new ConcurrentLinkedQueue<>(List.of("primeira", "segundo"));

        List<Boolean> took = Flows.race(() -> {
            try {
                return decisions.take(submitted.task(), person(racers.poll())).isPresent();
            } catch (TakenByOtherException late) {
                return false;
            }
        });

        assertThat(took).containsExactlyInAnyOrder(true, false);
        assertThat(entries("taken", submitted.task())).isEqualTo(1);
    }

    @Test
    void ofTwoApprovalsAtTheSameTimeOnlyOneCounts() throws Exception {
        ProcedureSeed.Submitted submitted = submit(step("Pedido", "submission"), step("Validação final", "review"));
        Person carla = person("carla");
        decisions.take(submitted.task(), carla);

        // A double click on «Aprovar»
        List<Boolean> approved = Flows.race(() -> {
            try {
                return decisions.approve(submitted.task(), Map.of(), carla).isPresent();
            } catch (AlreadyDecidedException late) {
                return false;
            }
        });

        assertThat(approved).containsExactlyInAnyOrder(true, false);
        assertThat(entries("approved", submitted.task())).isEqualTo(1);
    }

    @Test
    void onlyWhoTookTheTaskMayApproveIt() {
        ProcedureSeed.Submitted submitted = submit(step("Pedido", "submission"), step("Validação final", "review"));
        decisions.take(submitted.task(), person("carla"));

        assertThatThrownBy(() -> decisions.approve(submitted.task(), Map.of(), person("outra")))
                .isInstanceOf(NotAllowedException.class);
    }

    @Test
    void anUntakenTaskCannotBeApproved() {
        ProcedureSeed.Submitted submitted = submit(step("Pedido", "submission"), step("Validação final", "review"));

        assertThatThrownBy(() -> decisions.approve(submitted.task(), Map.of(), person("carla")))
                .isInstanceOf(NotAllowedException.class);
    }

    @Test
    void releasingGivesTheTaskBackToEveryCandidateAndOnlyWhoTookItMay() {
        ProcedureSeed.Submitted submitted = submit(step("Pedido", "submission"), step("Validação final", "review"));
        decisions.take(submitted.task(), person("carla"));

        assertThatThrownBy(() -> decisions.release(submitted.task(), person("outra")))
                .isInstanceOf(NotAllowedException.class);
        assertThat(decisions.release(submitted.task(), person("carla"))).isPresent();
        assertThat(decisions.take(submitted.task(), person("outra"))).isPresent();
    }

    @Test
    void whoHasNoJobTitleIsNamedWithoutOne() {
        // The organization does not always fill in someone's job title
        jdbc.sql("update identity.app_user set job_title = null where id = :id")
                .param("id", person("carla").id())
                .update();
        Person carla = people.find(person("carla").id()).orElseThrow();
        ProcedureSeed.Submitted submitted =
                submit(step("Pedido", "submission"), step("Validação final", "final-validation"));
        decisions.take(submitted.task(), carla);

        assertThatThrownBy(() -> decisions.take(submitted.task(), person("outra")))
                .isInstanceOf(TakenByOtherException.class)
                .hasMessage("Em revisão por carla.");
    }

    @Test
    void takingATaskOneHasChangesNothing() {
        ProcedureSeed.Submitted submitted = submit(step("Pedido", "submission"), step("Validação final", "review"));
        decisions.take(submitted.task(), person("carla"));

        assertThat(decisions.take(submitted.task(), person("carla"))).isPresent();
        assertThat(entries("taken", submitted.task())).isEqualTo(1);
    }

    private int entries(String action, UUID task) {
        return jdbc.sql("select count(*) from engine.audit_entry where action = :action and task = :task")
                .param("action", action)
                .param("task", task)
                .query(Integer.class)
                .single();
    }

    // As in the web app: «Rever» takes the task, then «Aprovar»
    private Optional<Decisions.Decided> takeAndApprove(UUID task, Person person) {
        decisions.take(task, person);
        return decisions.approve(task, Map.of(), person);
    }

    private ProcedureSeed.Submitted submit(StepSpecification request, StepSpecification... reviews) {
        List<StepSpecification> steps = new ArrayList<>(List.of(request));
        steps.addAll(List.of(reviews));
        UUID draft = UUID.randomUUID();
        int version = deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION, "Ajudas de custo", steps, Flows.asTheDesigner(steps)),
                new Publication(publisher.id(), draft, 1));
        return seed.submit(
                reference, draft, version, reviews[0], person("Ana Ferreira").id(), ANA, Map.of());
    }

    // A step handled by a unit nobody of the directory is in
    private static StepSpecification nobodysStep(String name) {
        return new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef("final-validation", "0.1.0"),
                name,
                "Recursos Humanos",
                null,
                List.of(),
                List.of(),
                List.of());
    }

    private static StepSpecification step(String name, String plugin) {
        return step(name, plugin, List.of());
    }

    // A step the unit handles, which may send the request back for these reasons
    private static StepSpecification step(String name, String plugin, List<String> returnReasons) {
        return new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef(plugin, "0.1.0"),
                name,
                UNIT,
                null,
                returnReasons,
                List.of(),
                List.of());
    }

    private Person person(String name) {
        return organization.get(name);
    }
}
