package io.github.defiro.engine.internal;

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
 * Who did what to a procedure, in which role, and when (UC13's engine.audit_entry, which only ever
 * grows). UC17 writes its decisions here; the history screen and its rules (order, who sees it) are
 * UC25 (Bernardo).
 */
@Repository
class AuditLog {

    static final String REQUESTER = "requester";
    /** A final validator counts as a reviewer. */
    static final String REVIEWER = "reviewer";

    /** A reviewer opened a version of the request for the first time ({@link Views}). */
    static final String VIEWED = "viewed";
    /** A reviewer opened a file of the request for the first time ({@link Views}). */
    static final String VIEWED_FILE = "viewed-file";

    private static final TypeReference<Map<String, Object>> DETAILS = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final JsonMapper json;

    AuditLog(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * One entry, about a task or about the whole request. The details keep the person's name and
     * job title at the time, and what the action needs.
     */
    record Entry(UUID actor, String action, UUID task, Map<String, Object> details, OffsetDateTime at) {

        /** Who did it, as they were then: «Rui Matos, Chefe de Divisão», or «Rui Matos» with no job title. */
        String who() {
            return who(details.get("name"), details.get("jobTitle"));
        }

        static String who(Object name, Object jobTitle) {
            return jobTitle == null || jobTitle.toString().isBlank() ? String.valueOf(name) : name + ", " + jobTitle;
        }
    }

    /** Adds an entry about a task of the procedure, or about the whole request when there is no task. */
    void append(UUID actor, String role, UUID procedure, String action, UUID task, Map<String, Object> details) {
        jdbc.sql("""
                        insert into engine.audit_entry (procedure, actor, actor_role, action, task, details)
                        values (:procedure, :actor, :role, :action, :task, cast(:details as jsonb))""")
                .param("procedure", procedure)
                .param("actor", actor)
                .param("role", role)
                .param("action", action)
                .param("task", task)
                .param("details", json.writeValueAsString(details))
                .update();
    }

    /** As the other append, at the given time rather than now: the one instant of a closing (UC22). */
    void append(
            UUID actor,
            String role,
            UUID procedure,
            String action,
            UUID task,
            Map<String, Object> details,
            OffsetDateTime at) {
        jdbc.sql("""
                        insert into engine.audit_entry (procedure, actor, actor_role, action, task, details, at)
                        values (:procedure, :actor, :role, :action, :task, cast(:details as jsonb), :at)""")
                .param("procedure", procedure)
                .param("actor", actor)
                .param("role", role)
                .param("action", action)
                .param("task", task)
                .param("details", json.writeValueAsString(details))
                .param("at", at)
                .update();
    }

    /** The newest entry with this action about this task, such as the decision on it. */
    Optional<Entry> last(String action, UUID task) {
        return jdbc.sql("""
                        select actor, action, task, details, at from engine.audit_entry
                        where action = :action and task = :task order by id desc limit 1""")
                .param("action", action)
                .param("task", task)
                .query(this::entry)
                .optional();
    }

    /** The procedure's newest entry with this action. */
    Optional<Entry> latest(UUID procedure, String action) {
        return jdbc.sql("""
                        select actor, action, task, details, at from engine.audit_entry
                        where procedure = :procedure and action = :action order by id desc limit 1""")
                .param("procedure", procedure)
                .param("action", action)
                .query(this::entry)
                .optional();
    }

    /** Whether the person has an entry with this action about the procedure, with this value in its details. */
    boolean has(UUID procedure, String action, UUID actor, String detail, Object value) {
        return jdbc.sql("""
                        select exists (select 1 from engine.audit_entry
                                       where procedure = :procedure and action = :action and actor = :actor
                                         and details ->> :detail = :value)""")
                .param("procedure", procedure)
                .param("action", action)
                .param("actor", actor)
                .param("detail", detail)
                .param("value", String.valueOf(value))
                .query(Boolean.class)
                .single();
    }

    /** The procedure's entries, the oldest first. */
    List<Entry> of(UUID procedure) {
        return jdbc.sql("""
                        select actor, action, task, details, at from engine.audit_entry
                        where procedure = :procedure order by id""").param("procedure", procedure).query(this::entry).list();
    }

    private Entry entry(ResultSet row, int n) throws SQLException {
        return new Entry(
                row.getObject("actor", UUID.class),
                row.getString("action"),
                row.getObject("task", UUID.class),
                details(row.getString("details")),
                row.getObject("at", OffsetDateTime.class));
    }

    private Map<String, Object> details(String stored) {
        return stored == null ? Map.of() : json.readValue(stored, DETAILS);
    }
}
