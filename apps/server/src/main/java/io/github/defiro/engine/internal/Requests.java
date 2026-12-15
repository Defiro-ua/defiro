package io.github.defiro.engine.internal;

import io.github.defiro.engine.internal.Files.StoredFile;
import io.github.defiro.engine.internal.Procedures.Procedure;
import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * A request as the people who take part in it see it: its data, its files and, for who reviews it,
 * its path and its history; for who made it, its state and when it changed. Taking part (UC13's
 * engine.participant) means having made it, or having been given one of its tasks. For anybody
 * else there is no such request, nor files (Pedro, 2026-11-29): they do not learn that it exists, as
 * references are sequential.
 */
@Component
class Requests {

    // A question of the form whose answer is files: they are shown as the request's files
    private static final String FILES_TYPE = "files";

    private final Procedures procedures;
    private final Workflows workflows;
    private final Tasks tasks;
    private final Files files;
    private final AuditLog auditLog;
    private final JdbcClient jdbc;
    private final Notes notes;
    private final Waits waits;
    private final Views views;
    private final StepAnswers stepAnswers;
    private final StepFiles stepFiles;

    Requests(
            Procedures procedures,
            Workflows workflows,
            Tasks tasks,
            Files files,
            AuditLog auditLog,
            JdbcClient jdbc,
            Notes notes,
            Waits waits,
            Views views,
            StepAnswers stepAnswers,
            StepFiles stepFiles) {
        this.procedures = procedures;
        this.workflows = workflows;
        this.tasks = tasks;
        this.files = files;
        this.auditLog = auditLog;
        this.jdbc = jdbc;
        this.notes = notes;
        this.waits = waits;
        this.views = views;
        this.stepAnswers = stepAnswers;
        this.stepFiles = stepFiles;
    }

    /** A step of the path, with the reasons its reviewer may return or reject the request for. */
    record Step(String id, String name, String handledBy, List<String> returnReasons, List<String> rejectReasons) {}

    /** Where a decision takes the request: to «review» at a step, back to the «requester», or to its «end». */
    record Destination(String kind, String step, String handledBy) {

        static Destination of(Workflows.Destination destination) {
            return switch (destination) {
                case Workflows.Review(StepSpecification step) ->
                    new Destination("review", step.name(), step.handledBy());
                case Workflows.Requester(StepSpecification step) -> new Destination("requester", step.name(), null);
                case Workflows.End end -> new Destination("end", null, null);
            };
        }
    }

    /** Who returned or rejected the request, why, and what they wrote to the requester, or null. */
    record Decision(String by, List<String> reasons, String message) {}

    /**
     * An answer of the current version, by the question of the form it answers: its type says how
     * to show the value (dates and times are ISO 8601). On a resubmitted request, a changed answer
     * is marked, with the answer of the version before. A NIF and an IBAN are masked for who may not
     * see them in full (#109).
     */
    record Answer(String field, String label, String type, Object value, boolean changed, Object previous) {}

    /** A file, with the version of the request it was attached in. */
    record File(UUID id, String filename, int version) {}

    /**
     * The answers the last approval of a review step gave to its questions, the files it attached,
     * and who gave them (#102).
     */
    record StepAnswered(String step, String by, List<StepAnswers.Shown> answers, List<StepFiles.StepFile> files) {}

    /**
     * The questions of the step the person may decide now (#102), with what she answers: her draft,
     * or else the answers of the step's last approval, from before the request came back: without its
     * NIF and its IBAN, if the step does not see them in full (#109).
     */
    record StepForm(
            List<FieldSpecification> questions,
            Map<String, Object> answers,
            List<StepFiles.StepFile> files,
            boolean draft) {}

    /**
     * The request as this person sees it. The task is the one they may decide now, as a candidate
     * of the current step, or null. Waiting is who is changing the step before, while its decision is
     * undone and this person was a candidate after it, or null. The decision is there while the request
     * is returned or rejected, and mine says whether this person made the request.
     *
     * <p>Its requester follows the request by its state and the changes of its state, and gets neither
     * the path nor the history, which are the review's (UC25). Who reviews it gets the path and the
     * history, and no state.
     */
    record Request(
            String reference,
            String workflow,
            String status,
            String state,
            String currentStep,
            List<Step> path,
            int version,
            RequestData.Requester requester,
            List<Answer> answers,
            List<File> files,
            List<History.Line> history,
            List<StateChanges.StateChange> stateChanges,
            UUID task,
            String reviewer,
            String waiting,
            List<Notes.Note> notes,
            List<Notes.NoteFrom> notesFrom,
            Decision decision,
            boolean mine,
            Map<String, Destination> outcomes,
            List<StepAnswered> stepAnswers,
            StepForm stepForm,
            boolean finalValidation,
            List<FinalChecks.Check> checks) {}

    /**
     * The request, or empty if there is none with this reference in which the person takes part. A
     * request started but not submitted yet has no data to show (UC13). Opening its current version
     * is kept for auditing only once it is found for the person and all there ({@link Views}).
     */
    Optional<Request> open(String reference, Person person) {
        UUID me = person.id();
        return procedures
                .find(reference)
                .filter(procedure -> !Procedures.STARTED.equals(procedure.state()))
                .filter(procedure -> takesPart(procedure, me))
                .map(procedure -> {
                    List<RequestData> versions = procedures.allVersions(procedure.id());
                    // The request as it is now and, if it was corrected, the version before
                    List<RequestData> lastTwo = versions.subList(0, Math.min(2, versions.size()));
                    RequestData request = lastTwo.getFirst();
                    WorkflowSpecification specification = workflows.of(procedure);
                    List<StoredFile> stored = files.of(procedure.id());
                    Map<Integer, WhatChanged.Change> changes = WhatChanged.of(specification, versions, stored);
                    List<AuditLog.Entry> entries = auditLog.of(procedure.id());
                    Optional<Tasks.OpenTask> candidateOf = tasks.openOf(procedure.id(), me);
                    // The person decides the task only once they took it («Rever» in the inbox)
                    UUID task = candidateOf
                            .filter(open -> me.equals(open.takenBy()))
                            .map(Tasks.OpenTask::id)
                            .orElse(null);
                    String reviewer = tasks.openOf(procedure.id()).stream()
                            .filter(open -> open.takenBy() != null)
                            .findFirst()
                            .map(Tasks.OpenTask::reviewer)
                            .orElse(null);
                    boolean mine = procedure.requester().equals(me);
                    boolean finalValidation = Procedures.IN_PROGRESS.equals(procedure.state())
                            && Closings.FINAL_VALIDATION.equals(Workflows.step(specification, procedure.currentStep())
                                    .plugin()
                                    .name());
                    boolean seesAnswers = seesAnswers(procedure, person);
                    boolean seesInFull = seesInFull(procedure, specification, me, candidateOf.isPresent());
                    Request opened = new Request(
                            procedure.reference(),
                            specification.name(),
                            procedure.state(),
                            mine ? StateChanges.state(procedure.state()) : null,
                            procedure.currentStep(),
                            mine ? List.of() : path(specification),
                            request.version(),
                            request.requester(),
                            // The requester always sees their own in full, but not what a reviewer gave
                            answers(specification, lastTwo, mine || seesInFull),
                            stored.stream()
                                    .map(file -> new File(file.id(), file.filename(), file.version()))
                                    .toList(),
                            // The requester has no history, so no answers there either (UC25)
                            mine
                                    ? List.of()
                                    : entries.stream()
                                            .flatMap(entry -> History.of(entry, changes).stream())
                                            .toList(),
                            mine ? StateChanges.of(entries) : List.of(),
                            task,
                            reviewer,
                            waits.before(procedure.id(), me).orElse(null),
                            // Their own notes, while they have the task; nobody else sees them (UC19)
                            task == null ? List.of() : notes.draftOf(task),
                            candidateOf
                                    .map(open -> notesFrom(entries, open.id()))
                                    .orElseGet(() -> mine ? notesOfTheReturn(procedure, entries) : List.of()),
                            decision(procedure, entries),
                            mine,
                            task == null ? Map.of() : outcomes(specification, procedure.currentStep()),
                            seesAnswers ? stepAnswers(procedure, specification, seesInFull) : List.of(),
                            candidateOf
                                    .map(open -> stepForm(procedure, specification, me))
                                    .orElse(null),
                            finalValidation,
                            // Only a candidate of the open final-validation task sees them
                            finalValidation && candidateOf.isPresent() ? FinalChecks.of(request.answers()) : List.of());
                    // Kept for auditing last, once the request is all there to be received
                    views.ofRequest(procedure, person, request.version());
                    return opened;
                });
    }

    // The workflow's steps, each with the reasons its reviewer may return or reject the request for
    private static List<Step> path(WorkflowSpecification specification) {
        return specification.steps().stream()
                .map(step ->
                        new Step(step.id(), step.name(), step.handledBy(), step.returnReasons(), step.rejectReasons()))
                .toList();
    }

    // In the order they were given, each step once, as its last approval answered it
    private List<StepAnswered> stepAnswers(
            Procedure procedure, WorkflowSpecification specification, boolean seesInFull) {
        return stepAnswers.approved(procedure.id(), specification).stream()
                .map(given -> {
                    StepSpecification step = Workflows.step(specification, given.step());
                    return new StepAnswered(
                            step.name(),
                            given.author(),
                            StepAnswers.all(step.fields(), given.answers()).stream()
                                    .map(answer -> seesInFull ? answer : answer.masked())
                                    .toList(),
                            stepFiles.of(given.task()));
                })
                .toList();
    }

    // For a candidate of the current step, if it asks anything
    private StepForm stepForm(Procedure procedure, WorkflowSpecification specification, UUID me) {
        StepSpecification step = Workflows.step(specification, procedure.currentStep());
        if (step.fields().isEmpty()) {
            return null;
        }
        List<StepFiles.StepFile> attached = stepFiles.draftOf(procedure.id(), step.id(), me);
        return stepAnswers
                .draftOf(procedure.id(), step, me)
                .map(draft -> new StepForm(step.fields(), draft, attached, true))
                .orElseGet(() -> new StepForm(
                        step.fields(),
                        stepAnswers.approved(procedure.id(), specification).stream()
                                .filter(given -> given.step().equals(step.id()))
                                .findFirst()
                                .map(given -> startingFrom(given, step))
                                .orElse(Map.of()),
                        attached,
                        !attached.isEmpty()));
    }

    // The last approval may be somebody else's. A NIF or an IBAN the step may not see in full is left for
    // the reviewer to type again: masked, «Aprovar» would send it back and be refused (#109)
    private static Map<String, Object> startingFrom(StepAnswers.Given given, StepSpecification step) {
        return step.seesProtectedFields() ? given.answers() : ProtectedFields.leftOut(step.fields(), given.answers());
    }

    // While the request is with its requester to be corrected, they have the notes of who sent it back,
    // and only those (UC19)
    private List<Notes.NoteFrom> notesOfTheReturn(Procedure procedure, List<AuditLog.Entry> entries) {
        return Procedures.RETURNED.equals(procedure.state())
                ? lastDecision(entries).map(this::sentWith).orElse(List.of())
                : List.of();
    }

    /** Why a request came back to its requester: who returned it, why, when, and the notes they sent. */
    record Returned(Decision decision, List<Notes.NoteFrom> notes, OffsetDateTime at) {}

    /** Why the request came back to be corrected (UC20), or empty if it is not returned. */
    Optional<Returned> whyReturned(Procedure procedure) {
        if (!Procedures.RETURNED.equals(procedure.state())) {
            return Optional.empty();
        }
        List<AuditLog.Entry> entries = auditLog.of(procedure.id());
        return lastDecision(entries)
                .map(entry -> new Returned(decision(procedure, entries), sentWith(entry), entry.at()));
    }

    private static Decision decision(Procedure procedure, List<AuditLog.Entry> entries) {
        if (!Procedures.RETURNED.equals(procedure.state()) && !Procedures.REJECTED.equals(procedure.state())) {
            return null;
        }
        return lastDecision(entries)
                .map(entry -> new Decision(entry.who(), Decisions.reasonsOf(entry.details()), (String)
                        entry.details().get(Decisions.MESSAGE)))
                .orElse(null);
    }

    // What left the request as it is, when nobody has it
    private static Optional<AuditLog.Entry> lastDecision(List<AuditLog.Entry> entries) {
        return entries.stream()
                .filter(entry -> Arrays.stream(Outcome.values())
                        .anyMatch(outcome -> outcome.code().equals(entry.action())))
                .reduce((first, second) -> second);
    }

    // The notes sent with the decision that opened this task: the candidates of its step see them
    private List<Notes.NoteFrom> notesFrom(List<AuditLog.Entry> entries, UUID task) {
        return entries.stream()
                .filter(entry -> task.toString().equals(entry.details().get(Decisions.NEXT_TASK)))
                .reduce((first, second) -> second)
                .map(this::sentWith)
                .orElse(List.of());
    }

    private List<Notes.NoteFrom> sentWith(AuditLog.Entry decision) {
        return notes.sentWith(decision.task());
    }

    // By outcome, for whoever may decide, as the workflow was published (Pedro, 2026-11-29): an outcome
    // it has no transition for is not there, nor one that needs reasons when the step has none of them
    private static Map<String, Destination> outcomes(WorkflowSpecification specification, String step) {
        StepSpecification current = Workflows.step(specification, step);
        Map<String, Destination> outcomes = new LinkedHashMap<>();
        for (Outcome outcome : Outcome.values()) {
            if (outcome.hasReasons() && outcome.reasonsAt(current).isEmpty()) {
                continue;
            }
            Workflows.destination(specification, step, outcome.code())
                    .ifPresent(destination -> outcomes.put(outcome.code(), Destination.of(destination)));
        }
        return outcomes;
    }

    /** A file as it is served: what it is, and its bytes. */
    static final class ServedFile {
        private final StoredFile file;
        private final byte[] content;

        ServedFile(StoredFile file, byte[] content) {
            this.file = file;
            this.content = content;
        }

        StoredFile file() {
            return file;
        }

        byte[] content() {
            return content;
        }
    }

    /**
     * A file of the request, with its bytes, or empty if there is no such file, or no such request for
     * the person. Opening it is kept for auditing only once its bytes were read for them.
     */
    Optional<ServedFile> file(String reference, UUID id, Person person) {
        Optional<Procedure> procedure = procedures.find(reference).filter(found -> takesPart(found, person.id()));
        Optional<StoredFile> file = procedure.flatMap(
                found -> files.find(id).filter(stored -> stored.procedure().equals(found.id())));
        if (file.isPresent()) {
            ServedFile served = new ServedFile(file.get(), files.content(file.get()));
            views.ofFile(procedure.orElseThrow(), person, file.get());
            return Optional.of(served);
        }
        // Or a file a reviewer attached in a question of her step (#102)
        return procedure
                .flatMap(found -> stepFiles.find(found.id(), id, person.id(), seesAnswers(found, person)))
                .map(stored -> new ServedFile(stored, files.content(stored)));
    }

    // The reviewers see the answers of the steps' questions; the requester, only once the request is
    // approved at its last step (Pedro, 2026-12-13)
    private static boolean seesAnswers(Procedure procedure, Person person) {
        return !procedure.requester().equals(person.id()) || Procedures.CLOSED.equals(procedure.state());
    }

    // Whether the workflow lets the person see the NIF and the IBAN in full (#109). The step they handle
    // now says it, as the workflow marks it: what two steps may see does not add up. Once it is with
    // somebody else, they see what the steps they were given saw: Finance pays after the request is
    // closed. The requester is never given one.
    private boolean seesInFull(
            Procedure procedure, WorkflowSpecification specification, UUID person, boolean handlesItNow) {
        List<String> steps =
                handlesItNow ? List.of(procedure.currentStep()) : tasks.stepsGivenTo(procedure.id(), person);
        return steps.stream()
                .anyMatch(step -> Workflows.step(specification, step).seesProtectedFields());
    }

    // The questions of the request's form, in its order, with the answers of the current version:
    // each compared with the version before, if the request was resubmitted. They are masked only
    // then, so a change in the digits that do not show is still a change.
    private static List<Answer> answers(
            WorkflowSpecification specification, List<RequestData> lastTwo, boolean seesInFull) {
        Map<String, Object> now = lastTwo.getFirst().answers();
        Map<String, Object> before = lastTwo.size() < 2 ? null : lastTwo.get(1).answers();
        return Workflows.request(specification).fields().stream()
                .filter(question -> !FILES_TYPE.equals(question.type()))
                .map(question -> {
                    Object value = now.get(question.id());
                    boolean changed = before != null && !Objects.equals(before.get(question.id()), value);
                    Object previous = changed ? before.get(question.id()) : null;
                    return new Answer(
                            question.id(),
                            question.label(),
                            question.type(),
                            seesInFull ? value : ProtectedFields.masked(question.type(), value),
                            changed,
                            seesInFull ? previous : ProtectedFields.masked(question.type(), previous));
                })
                .toList();
    }

    // Only who takes part in the request may open it
    private boolean takesPart(Procedure procedure, UUID person) {
        return jdbc.sql("""
                        select exists (select 1 from engine.participant
                                       where procedure = :procedure and person = :person)""")
                .param("procedure", procedure.id())
                .param("person", person)
                .query(Boolean.class)
                .single();
    }
}
