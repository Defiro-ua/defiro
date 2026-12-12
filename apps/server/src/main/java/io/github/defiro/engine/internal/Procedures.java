package io.github.defiro.engine.internal;

import io.github.defiro.spec.WorkflowSpecification;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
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

    /**
     * The requester of the procedure {@code p} as the request is now, in its newest version of the
     * data: a subquery, with aliases of its own, for queries that join engine.procedure as p.
     */
    static final String CURRENT_REQUESTER_OF_P = """
            (select current_data.requester from engine.request_data current_data
             where current_data.procedure = p.id
             order by current_data.version desc limit 1)""";

    /**
     * What a list of requests shows of the procedure {@code p}: the workflow's name, from its own copy
     * of the specification, and the requester's name and job title as the request is now. Columns
     * workflow, requester_name and requester_job_title, for queries that join engine.procedure as p.
     */
    static final String WORKFLOW_AND_REQUESTER_OF_P = "p.specification ->> 'name' as workflow, "
            + CURRENT_REQUESTER_OF_P + " ->> 'name' as requester_name, "
            + CURRENT_REQUESTER_OF_P + " ->> 'jobTitle' as requester_job_title";

    /**
     * The name of a step of the procedure {@code p}, by its id in this column, from the procedure's
     * own copy of the specification. Only for queries kept in constants: none is built at run time.
     */
    static String stepNameOfP(String stepColumn) {
        return "(select s ->> 'name' from jsonb_array_elements(p.specification -> 'steps') s where s ->> 'id' = "
                + stepColumn + ")";
    }

    private static final TypeReference<Map<String, Object>> ANSWERS = new TypeReference<>() {};
    private static final TypeReference<List<String>> REASONS = new TypeReference<>() {};

    static final String STARTED = "started";
    static final String IN_PROGRESS = "in-progress";
    static final String RETURNED = "returned";
    static final String REJECTED = "rejected";
    static final String CLOSED = "closed";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    Procedures(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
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
     * requester as they were then.
     */
    void addVersion(UUID procedure, int version, RequestData.Requester requester, Map<String, Object> answers) {
        jdbc.sql("""
                        insert into engine.request_data (procedure, version, answers, requester)
                        values (:procedure, :version, cast(:answers as jsonb), cast(:requester as jsonb))""")
                .param("procedure", procedure)
                .param("version", version)
                .param("answers", json.writeValueAsString(answers))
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

    /**
     * A request returned to its requester to be corrected (UC20), with what the inbox shows of it:
     * the step it waits at, the workflow's name, the requester as the request is now, and the
     * reasons it was returned for.
     */
    record Returned(
            String reference,
            String stepName,
            String workflow,
            String requesterName,
            String requesterJobTitle,
            List<String> reasons) {}

    /** The requests returned to this person to be corrected, the oldest first. */
    List<Returned> returnedTo(UUID requester) {
        return jdbc.sql(RETURNED_TO)
                .param("requester", requester)
                .param("returned", RETURNED)
                .param("returnedAction", Outcome.RETURNED.code())
                .query((row, n) -> new Returned(
                        row.getString("reference"),
                        row.getString("step_name"),
                        row.getString("workflow"),
                        row.getString("requester_name"),
                        row.getString("requester_job_title"),
                        json.readValue(row.getString("reasons"), REASONS)))
                .list();
    }

    // The reasons of the procedure p's newest return, as the history keeps them (see Decisions)
    private static final String REASONS_OF_LAST_RETURN_OF_P = "coalesce((select a.details -> '"
            + Decisions.REASONS + "' from engine.audit_entry a"
            + " where a.procedure = p.id and a.action = :returnedAction order by a.id desc limit 1), cast('[]' as jsonb))";

    private static final String RETURNED_TO = "select p.reference, "
            + stepNameOfP("p.current_step") + " as step_name, "
            + WORKFLOW_AND_REQUESTER_OF_P + ", "
            + REASONS_OF_LAST_RETURN_OF_P + " as reasons" + """

            from engine.procedure p
            where p.requester = :requester and p.state = :returned
            order by p.submitted_at""";

    /** The request as it is now: the newest version of its data. */
    RequestData request(UUID procedure) {
        return versions(procedure, 1).getFirst();
    }

    /** The request as it is now and, if it was corrected, the version before: the newest first. */
    List<RequestData> lastTwo(UUID procedure) {
        return versions(procedure, 2);
    }

    private List<RequestData> versions(UUID procedure, int last) {
        return jdbc.sql("""
                        select version, requester, answers from engine.request_data
                        where procedure = :procedure order by version desc limit :last""")
                .param("procedure", procedure)
                .param("last", last)
                .query((row, n) -> new RequestData(
                        row.getInt("version"),
                        json.readValue(row.getString("requester"), RequestData.Requester.class),
                        json.readValue(row.getString("answers"), ANSWERS)))
                .list();
    }
}
