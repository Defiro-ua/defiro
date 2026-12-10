package io.github.defiro.engine.internal;

import io.github.defiro.engine.internal.Files.StoredFile;
import io.github.defiro.engine.internal.Procedures.Procedure;
import io.github.defiro.identity.Person;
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
 * A request as the people who take part in it see it: its data, its files, its path and its
 * history. Taking part (UC13's engine.participant) means having made it, or having been given one of
 * its tasks. For anybody else there is no such request, nor files (Pedro, 2026-11-29): they do not
 * learn that it exists, as references are sequential.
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
    private final Decisions decisions;
    private final Notes notes;
    private final Waits waits;

    Requests(
            Procedures procedures,
            Workflows workflows,
            Tasks tasks,
            Files files,
            AuditLog auditLog,
            JdbcClient jdbc,
            Decisions decisions,
            Notes notes,
            Waits waits) {
        this.procedures = procedures;
        this.workflows = workflows;
        this.tasks = tasks;
        this.files = files;
        this.auditLog = auditLog;
        this.jdbc = jdbc;
        this.decisions = decisions;
        this.notes = notes;
        this.waits = waits;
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
     * is marked, with the answer of the version before.
     */
    record Answer(String field, String label, String type, Object value, boolean changed, Object previous) {}

    /** A file, with the version of the request it was attached in. */
    record File(UUID id, String filename, int version) {}

    /**
     * The request as this person sees it. The task is the one they may decide now, as a candidate
     * of the current step, or null. Waiting is who is changing the step before, while its decision is
     * undone and this person was a candidate after it, or null. The decision is there while the request
     * is returned or rejected, and mine says whether this person made the request.
     */
    record Request(
            String reference,
            String workflow,
            String status,
            String currentStep,
            List<Step> path,
            int version,
            RequestData.Requester requester,
            List<Answer> answers,
            List<File> files,
            List<History.Line> history,
            UUID task,
            String reviewer,
            String waiting,
            List<Notes.Note> notes,
            List<Notes.NoteFrom> notesFrom,
            Decision decision,
            boolean mine,
            Map<String, Destination> outcomes) {}

    /**
     * The request, or empty if there is none with this reference in which the person takes part. A
     * request started but not submitted yet has no data to show (UC13).
     */
    Optional<Request> open(String reference, Person person) {
        UUID me = PersonIds.of(person);
        return procedures
                .find(reference)
                .filter(procedure -> !Procedures.STARTED.equals(procedure.state()))
                .filter(procedure -> takesPart(procedure, me))
                .map(procedure -> {
                    List<RequestData> lastTwo = procedures.lastTwo(procedure.id());
                    RequestData request = lastTwo.getFirst();
                    WorkflowSpecification specification = workflows.of(procedure);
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
                            .flatMap(open -> decisions.reviewer(open.id()))
                            .orElse(null);
                    boolean mine = procedure.requester().equals(me);
                    return new Request(
                            procedure.reference(),
                            specification.name(),
                            procedure.state(),
                            procedure.currentStep(),
                            specification.steps().stream()
                                    .map(step -> new Step(
                                            step.id(),
                                            step.name(),
                                            step.handledBy(),
                                            step.returnReasons(),
                                            step.rejectReasons()))
                                    .toList(),
                            request.version(),
                            request.requester(),
                            answers(specification, lastTwo),
                            files.of(procedure.id()).stream()
                                    .map(file -> new File(file.id(), file.filename(), file.version()))
                                    .toList(),
                            entries.stream()
                                    .flatMap(entry -> History.of(entry).stream())
                                    .toList(),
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
                            task == null ? Map.of() : outcomes(specification, procedure.currentStep()));
                });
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

    /** A file of the request, or empty if there is no such file, or no such request for the person. */
    Optional<StoredFile> file(String reference, UUID id, Person person) {
        return procedures
                .find(reference)
                .filter(procedure -> takesPart(procedure, PersonIds.of(person)))
                .flatMap(procedure ->
                        files.find(id).filter(file -> file.procedure().equals(procedure.id())));
    }

    // The questions of the request's form, in its order, with the answers of the current version:
    // each compared with the version before, if the request was resubmitted.
    private static List<Answer> answers(WorkflowSpecification specification, List<RequestData> lastTwo) {
        Map<String, Object> now = lastTwo.getFirst().answers();
        Map<String, Object> before = lastTwo.size() < 2 ? null : lastTwo.get(1).answers();
        return Workflows.request(specification).fields().stream()
                .filter(question -> !FILES_TYPE.equals(question.type()))
                .map(question -> {
                    Object value = now.get(question.id());
                    boolean changed = before != null && !Objects.equals(before.get(question.id()), value);
                    return new Answer(
                            question.id(),
                            question.label(),
                            question.type(),
                            value,
                            changed,
                            changed ? before.get(question.id()) : null);
                })
                .toList();
    }

    byte[] content(StoredFile file) {
        return files.content(file);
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
