package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

// Tasks opened before UC27 have no due date. The migration gives them the step's deadline in working
// days from the day they were opened (Wednesday 01/04/2026 + 5 = Thursday 09/04, past Good Friday
// and the weekend), and leaves alone a step with no deadline and a due date already there.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class TaskDueDatesIT {

    static final String UNIT = "Divisão de Obras Municipais";

    @Autowired
    Staff staff;

    @Autowired
    ProcedureSeed seed;

    @Autowired
    Deployment deployment;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    DataSource dataSource;

    @Autowired
    TaskDueDates migration;

    @Autowired
    Flyway flyway;

    Person ana;
    Person publisher;

    final StepSpecification request = step("Pedido", "submission", null);
    final StepSpecification withDeadline = step("Validação da chefia", "review", 5);
    final StepSpecification withoutDeadline = step("Verificação financeira", "review", null);

    @BeforeEach
    void theOrganization() {
        staff.startWithNobody();
        staff.join("Rui Matos", UNIT, "Chefe de Divisão");
        ana = staff.join("Ana Ferreira", "Outra unidade", "Técnica Superior");
        publisher = staff.join("Sofia Almeida", null, null);
    }

    @Test
    void flywayRunsItAfterCreatingTheTaskTable() {
        assertThat(Arrays.stream(flyway.info().applied()).map(MigrationInfo::getVersion))
                .containsSubsequence(MigrationVersion.fromVersion("2026.11.23.1"), migration.getVersion());
    }

    @Test
    void aTaskOpenedBeforeUc27IsDueAfterItsStepsDeadline() throws Exception {
        UUID task = openedOnFirstOfApril(withDeadline);

        fill();

        assertThat(dueOn(task)).isEqualTo(LocalDate.of(2026, 4, 9));
    }

    @Test
    void aStepWithNoDeadlineKeepsNoDueDate() throws Exception {
        UUID task = openedOnFirstOfApril(withoutDeadline);

        fill();

        assertThat(dueOn(task)).isNull();
    }

    @Test
    void aDueDateAlreadyThereIsKept() throws Exception {
        UUID task = openedOnFirstOfApril(withDeadline);
        jdbc.sql("update engine.task set due_on = date '2026-04-20' where id = :id")
                .param("id", task)
                .update();

        fill();

        assertThat(dueOn(task)).isEqualTo(LocalDate.of(2026, 4, 20));
    }

    private UUID openedOnFirstOfApril(StepSpecification step) {
        UUID draft = UUID.randomUUID();
        int version = deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION,
                        "Ajudas de custo",
                        List.of(request, withDeadline, withoutDeadline),
                        List.of()),
                new Publication(publisher.id(), draft, 1));
        UUID task = seed.submit(
                        "IT-" + UUID.randomUUID().toString().substring(0, 8),
                        draft,
                        version,
                        step,
                        ana.id(),
                        new RequestData.Requester("Ana Ferreira", "Técnica Superior", "Outra unidade", "Rui Matos"),
                        Map.of())
                .task();
        // As UC13 left it before UC27: no due date, opened on Wednesday 01/04/2026 in Lisbon
        jdbc.sql("""
                        update engine.task set due_on = null, created_at = timestamptz '2026-04-01 10:00:00 Europe/Lisbon'
                        where id = :id""").param("id", task).update();
        return task;
    }

    private void fill() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            migration.fill(connection);
        }
    }

    private LocalDate dueOn(UUID task) {
        return jdbc.sql("select due_on from engine.task where id = :id")
                .param("id", task)
                .query(LocalDate.class)
                .optional()
                .orElse(null);
    }

    private static StepSpecification step(String name, String plugin, Integer deadline) {
        return new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef(plugin, "0.1.0"),
                name,
                UNIT,
                deadline,
                List.of(),
                List.of(),
                List.of());
    }
}
