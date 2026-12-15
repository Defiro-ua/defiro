package io.github.defiro.engine.internal;

import io.github.defiro.engine.internal.Procedures.Procedure;
import io.github.defiro.engine.internal.Tasks.Task;
import io.github.defiro.engine.internal.Workflows.Destination;
import io.github.defiro.engine.internal.Workflows.End;
import io.github.defiro.engine.internal.Workflows.Requester;
import io.github.defiro.engine.internal.Workflows.Review;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * A reviewer's decision on a task: approving (UC17), or returning or rejecting (UC18). Only a
 * candidate of the step decides it, and the first of them to act wins. The request then goes where
 * the workflow's transitions say, and the history keeps who decided, with their name and job title
 * at the time.
 */
@Component
class Decisions {

    static final String UNDONE = "undone";
    static final String TAKEN = "taken";
    static final String RELEASED = "released";
    static final String NEXT_TASK = "nextTask";
    /** The task an undoing withdrew: its candidates wait while the step before is decided again. */
    static final String WITHDREW = "withdrew";

    static final String NEXT_STEP = "nextStep";
    static final String HANDLED_BY = "handledBy";
    static final String SENT_NOTES = "notes";
    static final String DECISION = "decision";
    static final String REASONS = "reasons";
    static final String MESSAGE = "message";
    /** The answers to the step's own questions an approval gave, as the history shows them (#102). */
    static final String ANSWERS = "answers";

    private final Tasks tasks;
    private final Procedures procedures;
    private final Workflows workflows;
    private final AuditLog auditLog;
    private final Notes notes;
    private final Waits waits;
    private final Failures failures;
    private final StepAnswers stepAnswers;
    private final StepFiles stepFiles;

    Decisions(
            Tasks tasks,
            Procedures procedures,
            Workflows workflows,
            AuditLog auditLog,
            Notes notes,
            Waits waits,
            Failures failures,
            StepAnswers stepAnswers,
            StepFiles stepFiles) {
        this.tasks = tasks;
        this.procedures = procedures;
        this.workflows = workflows;
        this.auditLog = auditLog;
        this.notes = notes;
        this.waits = waits;
        this.failures = failures;
        this.stepAnswers = stepAnswers;
        this.stepFiles = stepFiles;
    }

    /** The task a candidate took, and the request it belongs to. */
    record Taken(UUID task, String reference) {}

    /**
     * A candidate of the step takes the task, so that nobody else reviews the request meanwhile.
     * Taking a task one already has changes nothing. If someone else has it, they are named.
     */
    @Transactional
    Optional<Taken> take(UUID id, Person person) {
        return tasks.find(id).map(task -> {
            Procedure procedure = procedures.find(task.procedure()).orElseThrow();
            StepSpecification step = mustBeCandidate(task, workflows.of(procedure), person);
            if (!task.isOpen()) {
                throw alreadyDecided(task, person);
            }
            UUID me = person.id();
            if (tasks.take(task.id(), me)) {
                auditLog.append(me, AuditLog.REVIEWER, procedure.id(), TAKEN, task.id(), at(step, person));
                // With no draft of hers, the step's questions start from its last approval: the
                // answers are read from it, the files are copied into her draft (#102)
                if (!step.fields().isEmpty()
                        && stepAnswers.draftOf(procedure.id(), step, me).isEmpty()
                        && stepFiles.draftOf(procedure.id(), step.id(), me).isEmpty()) {
                    stepFiles.fromLastApproval(procedure.id(), step.id(), me);
                }
            } else if (!me.equals(tasks.find(task.id()).map(Task::takenBy).orElse(null))) {
                throw takenByOther(task.id());
            }
            return new Taken(task.id(), procedure.reference());
        });
    }

    /** Gives the task back to every candidate. Only who has it may. */
    @Transactional
    Optional<Taken> release(UUID id, Person person) {
        return tasks.find(id).map(task -> {
            UUID me = person.id();
            if (!tasks.release(task.id(), me)) {
                throw waits.before(task, me)
                        .<RuntimeException>map(WaitException::new)
                        .orElseGet(NotAllowedException::new);
            }
            // Notes never sent are discarded: whoever takes it next starts afresh (UC19)
            notes.discard(task.id());
            Procedure procedure = procedures.find(task.procedure()).orElseThrow();
            StepSpecification step = Workflows.step(workflows.of(procedure), task.step());
            auditLog.append(me, AuditLog.REVIEWER, procedure.id(), RELEASED, task.id(), at(step, person));
            return new Taken(task.id(), procedure.reference());
        });
    }

    /**
     * Keeps what the reviewer typed in her step's questions as her draft (#102), if she has the open
     * task: false if there is no such task, or she does not have it.
     */
    @Transactional
    boolean keepAnswers(UUID id, Map<String, Object> answers, Person person) {
        return tasks.find(id)
                .map(task -> {
                    Procedure procedure = procedures.find(task.procedure()).orElseThrow();
                    StepSpecification step = Workflows.step(workflows.of(procedure), task.step());
                    return stepAnswers.keep(task.id(), procedure.id(), step, person, answers);
                })
                .orElse(false);
    }

    /** Who has the task now, as «Rui Matos, Chefe de Divisão», if anyone. */
    Optional<String> reviewer(UUID task) {
        return auditLog.last(TAKEN, task).map(AuditLog.Entry::who);
    }

    /**
     * Where the decided request went: the step it waits at now and who handles it, with its task; or no
     * step, when it went back to the requester or ended.
     */
    record Decided(UUID task, String reference, String nextStep, String handledBy, UUID nextTask) {}

    /**
     * Approves the task, with the answers to the step's own questions (#102), or gives empty if there
     * is no such task. A step with no questions takes none.
     *
     * @throws InvalidAnswersException if the answers do not fit the step's questions
     */
    @Transactional
    Optional<Decided> approve(UUID id, Map<String, Object> answers, Person person) {
        return decide(id, Outcome.APPROVED, List.of(), null, answers == null ? Map.of() : answers, person);
    }

    /** Returns the request to be corrected, for reasons of the step, or gives empty if there is no such task. */
    @Transactional
    Optional<Decided> sendBack(UUID id, List<String> reasons, String message, Person person) {
        return decide(id, Outcome.RETURNED, reasons, message, Map.of(), person);
    }

    /** Rejects the request, for reasons of the step, or gives empty if there is no such task. */
    @Transactional
    Optional<Decided> reject(UUID id, List<String> reasons, String message, Person person) {
        return decide(id, Outcome.REJECTED, reasons, message, Map.of(), person);
    }

    // Every decision is made the same way: the outcome says what it asks of the reviewer, and the
    // workflow where it takes the request. Whatever is refused rolls the decision back, so nothing is
    // checked first and written after.
    private Optional<Decided> decide(
            UUID id,
            Outcome outcome,
            List<String> reasons,
            String message,
            Map<String, Object> answers,
            Person person) {
        return tasks.find(id).map(task -> {
            Procedure procedure = procedures.find(task.procedure()).orElseThrow();
            WorkflowSpecification specification = workflows.of(procedure);
            StepSpecification step = mustBeCandidate(task, specification, person);
            if (outcome == Outcome.APPROVED
                    && Closings.FINAL_VALIDATION.equals(step.plugin().name())) {
                throw new InvalidDecisionException(
                        "The final validation «" + step.name() + "» is closed, not approved");
            }
            mustHave(task, outcome, person);
            int sent = notes.send(task.id());
            Map<String, Object> details = at(step, person);
            details.putAll(why(outcome, step, reasons, message, sent));
            details.put(SENT_NOTES, sent);
            // Only an approval answers the step's questions: returning or rejecting asks for none, and
            // the reviewer's draft stays hers for when the request comes back (Pedro, 2026-12-13)
            if (outcome == Outcome.APPROVED && !step.fields().isEmpty()) {
                Map<String, Object> kept = Answers.checked(
                        step.fields(), answers, stepFiles.draftByField(procedure.id(), step.id(), person.id()));
                stepAnswers.approve(procedure.id(), step, task.id(), person, kept);
                stepFiles.approve(procedure.id(), step.id(), task.id(), person.id());
                details.put(ANSWERS, StepAnswers.shown(step.fields(), kept));
            }
            Destination destination = Workflows.destination(specification, step.id(), outcome.code())
                    .orElseThrow(() -> new NoTransitionException(step.name(), outcome.code()));
            UUID nextTask = goOrFail(procedure, destination, outcome, details, task.id(), person);
            // The decision keeps the task it opened: undoing it withdraws that task, and no other. Where
            // the request went is part of the decision, as the history shows it.
            details.put(NEXT_TASK, nextTask == null ? null : nextTask.toString());
            StepSpecification next = destination instanceof Review review ? review.step() : null;
            if (next != null) {
                details.put(NEXT_STEP, next.name());
                details.put(HANDLED_BY, next.handledBy());
            }
            auditLog.append(person.id(), AuditLog.REVIEWER, procedure.id(), outcome.code(), task.id(), details);
            return next == null
                    ? new Decided(task.id(), procedure.reference(), null, null, null)
                    : new Decided(task.id(), procedure.reference(), next.name(), next.handledBy(), nextTask);
        });
    }

    // As go, but a step nobody can handle is not reached: the decision rolls back, and the history
    // keeps the attempt (Pedro, 2026-11-29)
    private UUID goOrFail(
            Procedure procedure,
            Destination destination,
            Outcome outcome,
            Map<String, Object> at,
            UUID task,
            Person person) {
        try {
            return go(procedure, destination, outcome);
        } catch (NobodyToHandleException nobody) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("name", at.get("name"));
            details.put("jobTitle", at.get("jobTitle"));
            details.put("step", at.get("step"));
            details.put(DECISION, outcome.code());
            details.put(NEXT_STEP, nobody.step());
            details.put(HANDLED_BY, nobody.handledBy());
            failures.record(person.id(), AuditLog.REVIEWER, procedure.id(), task, details);
            throw nobody;
        }
    }

    // Takes the request to its destination, and gives the task opened there, if any
    private UUID go(Procedure procedure, Destination destination, Outcome outcome) {
        return switch (destination) {
            case Review(StepSpecification next) -> {
                procedures.goOnAt(procedure.id(), next.id());
                yield tasks.open(
                        procedure.id(),
                        procedure.requester(),
                        procedures.request(procedure.id()).requester().unit(),
                        next);
            }
            case Requester(StepSpecification request) -> {
                procedures.sendBack(procedure.id(), request.id());
                yield null;
            }
            case End end -> {
                procedures.end(procedure.id(), outcome.endsAs());
                yield null;
            }
        };
    }

    // The reasons and the message the outcome asks for, as the audit log keeps them
    private static Map<String, Object> why(
            Outcome outcome, StepSpecification step, List<String> reasons, String message, int notes) {
        if (!outcome.hasReasons()) {
            return Map.of();
        }
        List<String> allowed = outcome.reasonsAt(step);
        if (reasons == null || reasons.isEmpty() || !allowed.containsAll(reasons)) {
            throw new InvalidDecisionException("The reasons are not the step's, or there are none");
        }
        String written = message == null ? "" : message.strip();
        if (written.length() > Notes.LONGEST) {
            throw new InvalidDecisionException("The message has more than " + Notes.LONGEST + " characters");
        }
        if (written.isEmpty() && outcome.needsMessage(notes)) {
            throw new InvalidDecisionException("The decision needs a message");
        }
        Map<String, Object> why = new LinkedHashMap<>();
        // Once each, in the order the workflow has them
        why.put(REASONS, allowed.stream().filter(reasons::contains).toList());
        why.put(MESSAGE, written.isEmpty() ? null : written);
        return why;
    }

    /** The reasons an entry of the audit log keeps. */
    static List<String> reasonsOf(Map<String, Object> details) {
        return details.get(REASONS) instanceof List<?> reasons
                ? reasons.stream().map(String::valueOf).toList()
                : List.of();
    }

    // Only who took the open task decides it; once decided, whoever comes late is told who did
    private void mustHave(Task task, Outcome outcome, Person person) {
        UUID me = person.id();
        if (task.isOpen() && !me.equals(task.takenBy())) {
            throw new NotAllowedException();
        }
        if (!tasks.decide(task.id(), outcome.code(), me)) {
            throw alreadyDecided(task, person);
        }
    }

    /** Where the request went back to: the step that was decided, now open again, and how it had been. */
    record Undone(UUID task, String reference, String step, String decision) {}

    /**
     * Undoes a decision, while nobody has decided after it (Pedro, 2026-11-22 and 2026-11-29): the
     * decided task opens again, and the request goes back to it. If the decision opened a task, that
     * task is withdrawn, even if one of its candidates took it, and the notes on it go: its candidates
     * wait (see Waits), and start afresh once the step is decided again. If it sent the request back,
     * until the requester resubmits. Only the reviewer who decided may undo, and the history keeps
     * both the decision and its undoing.
     */
    @Transactional
    Optional<Undone> undo(UUID id, Person person) {
        return tasks.find(id).map(task -> undo(task, person));
    }

    private Undone undo(Task task, Person person) {
        // A closing is final, whoever asks
        if (auditLog.last(Closings.CLOSED, task.id()).isPresent()) {
            throw new ClosedForGoodException();
        }
        String decision = task.outcome();
        UUID me = person.id();
        AuditLog.Entry decided = Optional.ofNullable(decision)
                .flatMap(taken -> auditLog.last(taken, task.id()))
                .filter(entry -> me.equals(entry.actor()))
                .orElseThrow(NotAllowedException::new);
        Procedure procedure = procedures.find(task.procedure()).orElseThrow();
        WorkflowSpecification specification = workflows.of(procedure);
        StepSpecification step = Workflows.step(specification, task.step());
        if (!takeBack(task, decided, me)) {
            throw new NoLongerUndoableException(Workflows.destination(specification, step.id(), decision)
                    .map(destination -> nameOf(destination, step))
                    .orElse(step.name()));
        }
        tasks.reopen(task.id());
        // The notes are the reviewer's draft again, to change before deciding again (UC19), and so are
        // the answers of an approval (#102)
        notes.backToDraft(task.id());
        stepAnswers.backToDraft(task.id());
        stepFiles.backToDraft(task.id());
        procedures.goOnAt(procedure.id(), step.id());
        Map<String, Object> details = at(step, person);
        details.put(DECISION, decision);
        Object withdrawn = decided.details().get(NEXT_TASK);
        if (withdrawn != null) {
            notes.discard(UUID.fromString(withdrawn.toString()));
            details.put(WITHDREW, withdrawn.toString());
        }
        auditLog.append(me, AuditLog.REVIEWER, procedure.id(), UNDONE, task.id(), details);
        return new Undone(task.id(), procedure.reference(), step.name(), decision);
    }

    // Only the task this decision opened, and only while still open: once someone acted on it, or the
    // request went back and on again, the decision stays. With no task, the procedure is taken back.
    private boolean takeBack(Task task, AuditLog.Entry decided, UUID by) {
        Object nextTask = decided.details().get(NEXT_TASK);
        return nextTask == null
                ? procedures.takeBack(task.id())
                : tasks.withdraw(UUID.fromString(nextTask.toString()), by);
    }

    // Where the request was handled after the decision
    private static String nameOf(Destination destination, StepSpecification decided) {
        return switch (destination) {
            case Review(StepSpecification step) -> step.name();
            case Requester(StepSpecification step) -> step.name();
            case End end -> decided.name();
        };
    }

    // Only the people the task was given to, when it was created
    private StepSpecification mustBeCandidate(Task task, WorkflowSpecification specification, Person person) {
        if (!tasks.isCandidate(task.id(), person.id())) {
            throw new NotAllowedException();
        }
        return Workflows.step(specification, task.step());
    }

    private TakenByOtherException takenByOther(UUID task) {
        return new TakenByOtherException(reviewer(task).orElse(""));
    }

    // Who acted first: who decided the task, or, when its task was withdrawn meanwhile, who undid
    // the approval that had opened it, and who is changing it now, if they still are.
    RuntimeException alreadyDecided(Task task, Person person) {
        // Read again: the task may have been open when this request started. An undone decision is no
        // longer the task's.
        Task now = tasks.find(task.id()).orElse(task);
        Optional<String> changing = waits.before(now, person.id());
        if (changing.isPresent()) {
            return new WaitException(changing.get());
        }
        // Still open: nobody decided it, it was given back or taken meanwhile
        if (now.isOpen()) {
            return now.takenBy() == null ? new NotAllowedException() : takenByOther(now.id());
        }
        // A closing is the decision, with its own entry
        return new AlreadyDecidedException(Optional.ofNullable(now.outcome())
                .flatMap(decision -> Outcome.APPROVED.code().equals(decision)
                        ? auditLog.last(Closings.CLOSED, task.id()).or(() -> auditLog.last(decision, task.id()))
                        : auditLog.last(decision, task.id()))
                .or(() -> auditLog.latest(task.procedure(), UNDONE))
                .map(AuditLog.Entry::who)
                .orElse(""));
    }

    // The step, and the name and job title of the person at the time, as the history shows them.
    static Map<String, Object> at(StepSpecification step, Person person) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("name", person.name());
        details.put("jobTitle", person.jobTitle());
        details.put("step", step.name());
        return details;
    }
}
