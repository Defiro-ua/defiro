package io.github.defiro.engine.internal;

import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The procedures (UC13's engine.procedure) and the versions of their request's data
 * (engine.request_data). A requester starts and submits them (UC13, NewRequests).
 */
@Repository
class Procedures {

    /** The requester as of the latest submission, for lists that join engine.procedure as p. */
    static final String CURRENT_REQUESTER = """
            cross join lateral (
                select d.requester from engine.request_data d
                where d.procedure = p.id order by d.version desc limit 1
            ) latest
            """;

    private static final TypeReference<Map<String, Object>> ANSWERS = new TypeReference<>() {};

    static final String STARTED = "started";
    static final String IN_PROGRESS = "in-progress";
    static final String RETURNED = "returned";
    static final String REJECTED = "rejected";
    static final String CLOSED = "closed";

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final ProtectedFields protectedFields;

    Procedures(JdbcClient jdbc, JsonMapper json, ProtectedFields protectedFields) {
        this.jdbc = jdbc;
        this.json = json;
        this.protectedFields = protectedFields;
    }

    /**
     * A procedure, on its own copy of the workflow's specification, waiting at its current step,
     * or stopped at the step that ended it.
     */
    record Procedure(
            UUID id,
            String reference,
            WorkflowSpecification specification,
            String state,
            String currentStep,
            UUID requester) {}

    /**
     * A procedure starts on its own copy of this version of the workflow, with its reference, and
     * waits at the request's step for its requester, who takes part in it from now on.
     *
     * @return the procedure's id
     */
    UUID start(UUID draft, SpecificationVersions.Version version, String reference, UUID requester, OffsetDateTime at) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        insert into engine.procedure
                            (id, draft, version, specification, reference, current_step, requester, started_at)
                        values (:id, :draft, :version, cast(:specification as jsonb), :reference, :step, :requester, :at)""")
                .param("id", id)
                .param("draft", draft)
                .param("version", version.number())
                .param("specification", json.writeValueAsString(version.specification()))
                .param("reference", reference)
                .param("step", Workflows.request(version.specification()).id())
                .param("requester", requester)
                .param("at", at)
                .update();
        jdbc.sql("insert into engine.participant (procedure, person) values (:procedure, :person)")
                .param("procedure", id)
                .param("person", requester)
                .update();
        return id;
    }

    /**
     * The procedure's request was submitted, as this version of its data: its answers, and the
     * requester as they were then. Its protected answers, the NIF and the IBAN, are stored encrypted, as
     * the procedure's own copy of the specification says which they are.
     */
    void addVersion(UUID procedure, int version, RequestData.Requester requester, Map<String, Object> answers) {
        Map<String, Object> stored = protectedFields.sealed(procedure, formOf(procedure), answers);
        jdbc.sql("""
                        insert into engine.request_data (procedure, version, answers, requester)
                        values (:procedure, :version, cast(:answers as jsonb), cast(:requester as jsonb))""")
                .param("procedure", procedure)
                .param("version", version)
                .param("answers", json.writeValueAsString(stored))
                .param("requester", json.writeValueAsString(requester))
                .update();
    }

    /** The request was submitted for the first time, and the procedure goes on at this step (UC13). */
    void submitted(UUID procedure, String step, OffsetDateTime at) {
        jdbc.sql("""
                        update engine.procedure set state = :state, current_step = :step, submitted_at = :at
                        where id = :id""")
                .param("state", IN_PROGRESS)
                .param("step", step)
                .param("at", at)
                .param("id", procedure)
                .update();
    }

    /**
     * The procedure, locked until the transaction ends, so whoever comes next at the same time waits
     * and finds it as this one left it: a request submitted twice at once, or a file attached while
     * it is submitted (UC13, UC15).
     *
     * <p>{@code for no key update}, not {@code for update}: rows that only point at the procedure,
     * such as the history entry of a failed submission written in a transaction of its own
     * ({@link Failures}), go in without waiting for this one to end, which would be never.
     */
    Optional<Procedure> findToChange(String reference) {
        return jdbc.sql("""
                        select id, reference, specification, state, current_step, requester
                        from engine.procedure where reference = :reference for no key update""")
                .param("reference", reference)
                .query(this::procedure)
                .optional();
    }

    Optional<Procedure> find(String reference) {
        return jdbc.sql("""
                        select id, reference, specification, state, current_step, requester
                        from engine.procedure where reference = :reference""")
                .param("reference", reference)
                .query(this::procedure)
                .optional();
    }

    /**
     * A request of this requester, as «Os meus pedidos» lists it. The names are the procedure's own
     * copy of the specification's, the status is its state, and the current step is null once it
     * is closed.
     */
    record Mine(
            String reference,
            String workflow,
            String status,
            String currentStep,
            OffsetDateTime closedAt,
            boolean hasDocument) {}

    /** The requester's procedures, the newest first: one query, reading the names off each one's specification. */
    List<Mine> of(UUID requester) {
        return jdbc.sql("""
                        select p.reference,
                               p.specification ->> 'name' as workflow,
                               p.state,
                               case when p.state <> 'closed' then
                                   (select s ->> 'name' from jsonb_array_elements(p.specification -> 'steps') s
                                    where s ->> 'id' = p.current_step)
                               end as current_step,
                               p.closed_at,
                               (p.state = 'closed' and g.procedure is not null) as has_document
                        from engine.procedure p
                        left join engine.generated_document g on g.procedure = p.id
                        where p.requester = :requester
                        order by p.started_at desc, p.id""")
                .param("requester", requester)
                .query((row, n) -> new Mine(
                        row.getString("reference"),
                        row.getString("workflow"),
                        row.getString("state"),
                        row.getString("current_step"),
                        row.getObject("closed_at", OffsetDateTime.class),
                        row.getBoolean("has_document")))
                .list();
    }

    Optional<Procedure> find(UUID id) {
        return jdbc.sql("""
                        select id, reference, specification, state, current_step, requester
                        from engine.procedure where id = :id""").param("id", id).query(this::procedure).optional();
    }

    private Procedure procedure(ResultSet row, int n) throws SQLException {
        return new Procedure(
                row.getObject("id", UUID.class),
                row.getString("reference"),
                json.readValue(row.getString("specification"), WorkflowSpecification.class),
                row.getString("state"),
                row.getString("current_step"),
                row.getObject("requester", UUID.class));
    }

    record ReturnedRequest(
            String reference,
            String workflow,
            String step,
            String requester,
            String requesterJobTitle,
            String by,
            List<String> reasons,
            OffsetDateTime at) {}

    // A failed resubmission can follow the decision. Read only the last decision and the latest
    // requester, leaving the answers, field notes and full history for the correction screen.
    private static final String RETURNED_TO = """
            select p.reference, p.specification ->> 'name' as workflow,
                   decision.details ->> 'step' as step,
                   latest.requester ->> 'name' as requester_name,
                   latest.requester ->> 'jobTitle' as requester_job_title,
                   decision.details ->> 'name' as reviewer_name,
                   decision.details ->> 'jobTitle' as reviewer_job_title,
                   coalesce(decision.details -> 'reasons', '[]'::jsonb) as reasons, decision.at
            from engine.procedure p
            """ + CURRENT_REQUESTER + """
            cross join lateral (
                select a.id, a.details, a.at from engine.audit_entry a
                where a.procedure = p.id and a.action in (:outcomes)
                order by a.id desc limit 1
            ) decision
            where p.requester = :requester and p.state = :state
            order by decision.at, decision.id""";

    private static final TypeReference<List<String>> REASONS = new TypeReference<>() {};

    /** The requests this person made that came back to them to be corrected (UC20), the oldest first. */
    List<ReturnedRequest> returnedTo(UUID requester) {
        return jdbc.sql(RETURNED_TO)
                .param("requester", requester)
                .param("state", RETURNED)
                .param(
                        "outcomes",
                        Arrays.stream(Outcome.values()).map(Outcome::code).toList())
                .query((row, n) -> new ReturnedRequest(
                        row.getString("reference"),
                        row.getString("workflow"),
                        row.getString("step"),
                        row.getString("requester_name"),
                        row.getString("requester_job_title"),
                        AuditLog.Entry.who(row.getString("reviewer_name"), row.getString("reviewer_job_title")),
                        json.readValue(row.getString("reasons"), REASONS),
                        row.getObject("at", OffsetDateTime.class)))
                .list();
    }

    /** The procedure goes on, and waits at this step now. */
    void goOnAt(UUID procedure, String step) {
        waitAt(procedure, step, IN_PROGRESS);
    }

    /** The request went back to the requester, at the request's step, to be corrected (UC20). */
    void sendBack(UUID procedure, String step) {
        waitAt(procedure, step, RETURNED);
    }

    /** The procedure ended, with this state, at the step that ended it. */
    void end(UUID procedure, String state) {
        jdbc.sql("update engine.procedure set state = :state, closed_at = now() where id = :id")
                .param("state", state)
                .param("id", procedure)
                .update();
    }

    /** The procedure is closed by its final validation (UC22), at the closing's own instant. */
    void close(UUID procedure, OffsetDateTime at) {
        jdbc.sql("update engine.procedure set state = :closed, closed_at = :at where id = :id")
                .param("closed", CLOSED)
                .param("at", at)
                .param("id", procedure)
                .update();
    }

    private void waitAt(UUID procedure, String step, String state) {
        jdbc.sql("""
                        update engine.procedure set current_step = :step, state = :state, closed_at = null
                        where id = :id""")
                .param("step", step)
                .param("state", state)
                .param("id", procedure)
                .update();
    }

    /**
     * The procedure goes on again, after the decision on this task that sent it back or ended it was
     * undone. Gives false, and changes nothing, if it is no longer as that decision left it: the
     * requester resubmitted it, even if it was decided again since. As in Tasks, one conditional
     * statement.
     */
    boolean takeBack(UUID task) {
        return jdbc.sql("""
                                update engine.procedure p set state = :inProgress, closed_at = null
                                from engine.task t
                                where t.id = :task and t.completed_at is not null
                                  and p.id = t.procedure and p.state <> :inProgress
                                  and not exists (select 1 from engine.task later
                                                  where later.procedure = p.id and later.created_at > t.completed_at)""")
                        .param("inProgress", IN_PROGRESS)
                        .param("task", task)
                        .update()
                == 1;
    }

    /** The request as it is now: the newest version of its data. */
    RequestData request(UUID procedure) {
        return versions(procedure, 1).getFirst();
    }

    /** Every version of the request's data, the newest first: the request as it is now comes first. */
    List<RequestData> allVersions(UUID procedure) {
        return versions(procedure, Integer.MAX_VALUE);
    }

    private List<RequestData> versions(UUID procedure, int last) {
        List<FieldSpecification> form = formOf(procedure);
        return jdbc.sql("""
                        select version, requester, answers from engine.request_data
                        where procedure = :procedure order by version desc limit :last""")
                .param("procedure", procedure)
                .param("last", last)
                .query((row, n) -> new RequestData(
                        row.getInt("version"),
                        json.readValue(row.getString("requester"), RequestData.Requester.class),
                        protectedFields.opened(procedure, form, json.readValue(row.getString("answers"), ANSWERS))))
                .list();
    }

    // The questions of the procedure's request, on its own copy of the specification
    private List<FieldSpecification> formOf(UUID procedure) {
        String specification = jdbc.sql("select specification from engine.procedure where id = :id")
                .param("id", procedure)
                .query(String.class)
                .single();
        return Workflows.request(json.readValue(specification, WorkflowSpecification.class))
                .fields();
    }
}
