package io.github.defiro.engine.internal;

import io.github.defiro.plugin.AssigneeRule;
import io.github.defiro.spec.StepSpecification;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/**
 * The tasks of the procedures (UC13's engine.task and engine.task_candidate): a step waiting for
 * one of the people chosen when it was created. Tasks are UC27 (Daniel); UC17 opens them, lets a
 * candidate take one, and decides them.
 *
 * <p>Two people may act on the same task at the same time. Every change is one conditional
 * statement (taking, releasing, deciding, withdrawing), so PostgreSQL locks the row only for that
 * statement: the first one changes it, and the other finds the condition no longer true and
 * changes nothing. Nothing is read first and written after.
 */
@Repository
class Tasks {

    /**
     * The outcome of a task nobody decided, completed when the decision that opened it was undone
     * or the request it waited on was resubmitted. It never picks a transition.
     */
    static final String WITHDRAWN = "withdrawn";

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Candidates candidates;
    private final Clock clock;
    private final WorkingDays workingDays;

    Tasks(JdbcClient jdbc, JsonMapper json, Candidates candidates, Clock clock, WorkingDays workingDays) {
        this.jdbc = jdbc;
        this.json = json;
        this.candidates = candidates;
        this.clock = clock;
        this.workingDays = workingDays;
    }

    /**
     * An open task, with what the inbox shows of it: the requester as the request is now, the
     * workflow's name, and the due date, or null when the step has no deadline.
     */
    record OpenTask(
            UUID id,
            UUID procedure,
            String reference,
            String stepName,
            String requesterName,
            UUID takenBy,
            String requesterJobTitle,
            String workflow,
            LocalDate dueOn,
            String reviewer) {}

    /** A task as it is now: open, taken by someone or not, or completed with its outcome. */
    record Task(UUID id, UUID procedure, String step, String outcome, UUID takenBy) {

        boolean isOpen() {
            return outcome == null;
        }
    }

    Optional<Task> find(UUID id) {
        return jdbc.sql("select id, procedure, step, outcome, taken_by from engine.task where id = :id")
                .param("id", id)
                .query((row, n) -> new Task(
                        row.getObject("id", UUID.class),
                        row.getObject("procedure", UUID.class),
                        row.getString("step"),
                        row.getString("outcome"),
                        row.getObject("taken_by", UUID.class)))
                .optional();
    }

    /** Whether the person is one of the people the task was given to. */
    boolean isCandidate(UUID task, UUID person) {
        return jdbc.sql("""
                        select exists (select 1 from engine.task_candidate where task = :task and person = :person)""")
                .param("task", task)
                .param("person", person)
                .query(Boolean.class)
                .single();
    }

    /** The steps of this request, by id, whose task the person was ever given, open or not. */
    List<String> stepsGivenTo(UUID procedure, UUID person) {
        return jdbc.sql("""
                        select distinct t.step from engine.task t
                        join engine.task_candidate c on c.task = t.id
                        where t.procedure = :procedure and c.person = :person""")
                .param("procedure", procedure)
                .param("person", person)
                .query(String.class)
                .list();
    }

    /**
     * The person takes the open task, if nobody has: the task is theirs until they decide it or
     * release it. Of two people taking it at once, only one gets true.
     */
    boolean take(UUID id, UUID person) {
        return jdbc.sql("""
                                update engine.task set taken_by = :person
                                where id = :id and completed_at is null and taken_by is null""").param("person", person).param("id", id).update() == 1;
    }

    /** Gives the open task back to every candidate, if this person has it. */
    boolean release(UUID id, UUID person) {
        return jdbc.sql("""
                                update engine.task set taken_by = null
                                where id = :id and completed_at is null and taken_by = :person""").param("id", id).param("person", person).update() == 1;
    }

    /**
     * Completes the task with the outcome, if it is still open and this person has it. Of two
     * decisions at the same time, only one gets true: the first to act wins. The task stays taken
     * by whoever decided it, so undoing gives it back to them.
     */
    boolean decide(UUID id, String outcome, UUID person) {
        return jdbc.sql("""
                                update engine.task set completed_at = now(), outcome = :outcome, completed_by = :person
                                where id = :id and completed_at is null and taken_by = :person""")
                        .param("outcome", outcome)
                        .param("id", id)
                        .param("person", person)
                        .update()
                == 1;
    }

    /**
     * Takes away a task nobody decided, when the decision that opened it is undone or the request
     * is resubmitted: it is completed as withdrawn, by who did that. Only while still open; the
     * history keeps what happened.
     */
    boolean withdraw(UUID id, UUID by) {
        return jdbc.sql("""
                                update engine.task set completed_at = now(), outcome = :withdrawn, completed_by = :by
                                where id = :id and completed_at is null""")
                        .param("withdrawn", WITHDRAWN)
                        .param("id", id)
                        .param("by", by)
                        .update()
                == 1;
    }

    /** Opens a decided task again, with no outcome, when its decision is undone. */
    void reopen(UUID id) {
        jdbc.sql("""
                        update engine.task set completed_at = null, outcome = null, completed_by = null
                        where id = :id""").param("id", id).update();
    }

    /**
     * Opens the task of a step of this request for its candidates, chosen now: the requester is
     * never one of them. It is due when the step's deadline, in working days from today, ends
     * (UC06). They take part in the procedure from now on. With nobody to handle it, no
     * task is opened (Pedro, 2026-11-29): whatever would take the request there is refused, the
     * submission and the resubmission too (UC13, UC20).
     */
    UUID open(UUID procedure, UUID requester, String requesterUnit, StepSpecification step) {
        AssigneeRule rule =
                candidates.ruleOf(step).orElseThrow(() -> new NobodyToHandleException(step.name(), step.handledBy()));
        List<UUID> people = candidates.of(rule, requesterUnit, requester);
        if (people.isEmpty()) {
            throw new NobodyToHandleException(step.name(), step.handledBy());
        }
        return open(procedure, step, candidates.stored(rule), people);
    }

    private UUID open(UUID procedure, StepSpecification step, Map<String, Object> rule, List<UUID> people) {
        UUID id = UUID.randomUUID();
        LocalDate dueOn = step.deadline() == null ? null : workingDays.dueOn(LocalDate.now(clock), step.deadline());
        jdbc.sql("""
                        insert into engine.task (id, procedure, step, assignee_rule, due_on)
                        values (:id, :procedure, :step, cast(:rule as jsonb), :dueOn)""")
                .param("id", id)
                .param("procedure", procedure)
                .param("step", step.id())
                .param("rule", json.writeValueAsString(rule))
                .param("dueOn", dueOn)
                .update();
        for (UUID candidate : people) {
            jdbc.sql("insert into engine.task_candidate (task, person) values (:task, :person)")
                    .param("task", id)
                    .param("person", candidate)
                    .update();
            jdbc.sql("""
                            insert into engine.participant (procedure, person) values (:procedure, :person)
                            on conflict do nothing""")
                    .param("procedure", procedure)
                    .param("person", candidate)
                    .update();
        }
        return id;
    }

    /** The open tasks of a procedure. */
    List<OpenTask> openOf(UUID procedure) {
        return jdbc.sql(OPEN_OF_PROCEDURE)
                .param("taken", Decisions.TAKEN)
                .param("procedure", procedure)
                .query(Tasks::openTask)
                .list();
    }

    /**
     * The open tasks this person may act on: their inbox, the most urgent first, by due date, then
     * those with no due date, the oldest first.
     */
    List<OpenTask> openFor(UUID person) {
        return jdbc.sql(OPEN_FOR_PERSON)
                .param("taken", Decisions.TAKEN)
                .param("person", person)
                .query(Tasks::openTask)
                .list();
    }

    /** The open task of a procedure this person may act on, if any. */
    Optional<OpenTask> openOf(UUID procedure, UUID person) {
        return jdbc.sql(OPEN_FOR_PERSON_ON_PROCEDURE)
                .param("taken", Decisions.TAKEN)
                .param("person", person)
                .param("procedure", procedure)
                .query(Tasks::openTask)
                .optional();
    }

    // The last «taken» entry has the reviewer's name and job title at the time. A release
    // clears taken_by, so the former reviewer must no longer appear in the inbox.
    private static final String OPEN = """
            select t.id, t.procedure, p.reference, t.taken_by, t.due_on,
                   (select s ->> 'name' from jsonb_array_elements(p.specification -> 'steps') s
                    where s ->> 'id' = t.step) as step_name,
                   p.specification ->> 'name' as workflow,
                   latest.requester ->> 'name' as requester_name,
                   latest.requester ->> 'jobTitle' as requester_job_title,
                   taken.details ->> 'name' as reviewer_name,
                   taken.details ->> 'jobTitle' as reviewer_job_title
            from engine.task t
            join engine.procedure p on p.id = t.procedure
            """ + Procedures.CURRENT_REQUESTER + """
            left join lateral (
                select a.details from engine.audit_entry a
                where t.taken_by is not null and a.procedure = t.procedure
                  and a.task = t.id and a.action = :taken
                order by a.id desc limit 1
            ) taken on true
            where t.completed_at is null
            """;

    private static final String OPEN_OF_PROCEDURE = OPEN + """
            and t.procedure = :procedure
            order by t.created_at""";

    private static final String CANDIDATE = """
            and exists (select 1 from engine.task_candidate c where c.task = t.id and c.person = :person)
            """;

    private static final String OPEN_FOR_PERSON = OPEN + CANDIDATE + """
            order by t.due_on nulls last, t.created_at""";

    private static final String OPEN_FOR_PERSON_ON_PROCEDURE = OPEN + CANDIDATE + """
            and t.procedure = :procedure
            order by t.due_on nulls last, t.created_at limit 1""";

    private static OpenTask openTask(ResultSet row, int n) throws SQLException {
        String reviewer = row.getString("reviewer_name");
        return new OpenTask(
                row.getObject("id", UUID.class),
                row.getObject("procedure", UUID.class),
                row.getString("reference"),
                row.getString("step_name"),
                row.getString("requester_name"),
                row.getObject("taken_by", UUID.class),
                row.getString("requester_job_title"),
                row.getString("workflow"),
                row.getObject("due_on", LocalDate.class),
                reviewer == null ? null : AuditLog.Entry.who(reviewer, row.getString("reviewer_job_title")));
    }
}
