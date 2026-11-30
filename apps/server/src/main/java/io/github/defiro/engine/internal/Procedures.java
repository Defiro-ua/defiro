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
 * (engine.request_data). Creating them is UC13 (Dinis); until then only the acceptance tests do.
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

    private static final TypeReference<Map<String, Object>> ANSWERS = new TypeReference<>() {};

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
