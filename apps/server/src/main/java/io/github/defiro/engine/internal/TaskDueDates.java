package io.github.defiro.engine.internal;

import java.sql.Connection;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.migration.Context;
import org.flywaydb.core.api.migration.JavaMigration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.stereotype.Component;

/**
 * Gives a due date to the tasks opened before UC27, which left {@code engine.task.due_on} empty:
 * the step's deadline in working days (UC06) from the day the task was opened, in Lisbon. A step
 * with no deadline keeps none. A Java migration, because the working days are counted in Java
 * ({@link WorkingDays}); Spring Boot hands Flyway every bean of this type.
 */
@Component
class TaskDueDates implements JavaMigration {

    private static final String WITHOUT_DUE_DATE = """
            select t.id, t.created_at, cast(s ->> 'deadline' as integer) as deadline
            from engine.task t
            join engine.procedure p on p.id = t.procedure
            cross join lateral jsonb_array_elements(p.specification -> 'steps') s
            where t.due_on is null and s ->> 'id' = t.step and s ->> 'deadline' is not null""";

    private final WorkingDays workingDays;

    TaskDueDates(WorkingDays workingDays) {
        this.workingDays = workingDays;
    }

    private record Missing(UUID task, OffsetDateTime openedAt, int deadline) {}

    @Override
    public MigrationVersion getVersion() {
        return MigrationVersion.fromVersion("2026.12.12.1");
    }

    @Override
    public String getDescription() {
        return "engine task due dates";
    }

    @Override
    public Integer getChecksum() {
        return null;
    }

    @Override
    public boolean canExecuteInTransaction() {
        return true;
    }

    @Override
    public void migrate(Context context) {
        fill(context.getConnection());
    }

    /** Fills the missing due dates, on this connection, which stays open. */
    void fill(Connection connection) {
        JdbcClient jdbc = JdbcClient.create(new SingleConnectionDataSource(connection, true));
        List<Missing> missing = jdbc.sql(WITHOUT_DUE_DATE)
                .query((row, n) -> new Missing(
                        row.getObject("id", UUID.class),
                        row.getObject("created_at", OffsetDateTime.class),
                        row.getInt("deadline")))
                .list();
        for (Missing task : missing) {
            LocalDate openedOn = task.openedAt().atZoneSameInstant(Time.LISBON).toLocalDate();
            jdbc.sql("update engine.task set due_on = :dueOn where id = :id")
                    .param("dueOn", workingDays.dueOn(openedOn, task.deadline()))
                    .param("id", task.task())
                    .update();
        }
    }
}
