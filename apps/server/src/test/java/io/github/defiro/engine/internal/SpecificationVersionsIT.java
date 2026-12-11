package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.defiro.TestPeople;
import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class SpecificationVersionsIT {

    @Autowired
    Deployment deployment;

    @Autowired
    SpecificationVersions versions;

    @Autowired
    JdbcClient jdbc;

    final UUID draft = UUID.randomUUID();

    TestPeople people;
    UUID sofia;

    @BeforeEach
    void sofiaIsRegistered() {
        people = new TestPeople(jdbc);
        people.clear();
        sofia = people.register("Sofia Almeida", "sofia.almeida@cm.test");
    }

    @Test
    void theFirstDeploymentIsVersionOne() {
        assertThat(deployment.deploy(specification("Ajudas de custo"), new Publication(sofia, draft, 1)))
                .isEqualTo(1);
    }

    @Test
    void aNewRevisionOfTheDraftIsTheNextVersion() {
        deployment.deploy(specification("Ajudas de custo"), new Publication(sofia, draft, 1));

        assertThat(deployment.deploy(specification("Ajudas de custo"), new Publication(sofia, draft, 4)))
                .isEqualTo(2);
    }

    @Test
    void deployingTheSameRevisionAgainGivesTheSameVersion() {
        deployment.deploy(specification("Ajudas de custo"), new Publication(sofia, draft, 1));

        assertThat(deployment.deploy(specification("Ajudas de custo"), new Publication(sofia, draft, 1)))
                .isEqualTo(1);
    }

    @Test
    void eachWorkflowCountsItsOwnVersions() {
        deployment.deploy(specification("Ajudas de custo"), new Publication(sofia, draft, 1));

        assertThat(deployment.deploy(
                        specification("Horas extraordinárias"), new Publication(sofia, UUID.randomUUID(), 1)))
                .isEqualTo(1);
    }

    @Test
    void aVersionKeepsTheSpecificationItWasDeployedWith() {
        WorkflowSpecification first = specification("Ajudas de custo");
        deployment.deploy(first, new Publication(sofia, draft, 1));
        deployment.deploy(specification("Ajudas de custo e transporte"), new Publication(sofia, draft, 2));

        assertThat(deployment.version(draft, 1)).contains(first);
    }

    @Test
    void aDeployedVersionCannotBeChanged() {
        UUID ana = people.register("Ana Ferreira", "ana.ferreira@cm.test");
        deployment.deploy(specification("Ajudas de custo"), new Publication(sofia, draft, 1));

        assertThatThrownBy(() -> jdbc.sql(
                                "update engine.specification_version set published_by = :other where draft = :draft")
                        .param("other", ana)
                        .param("draft", draft)
                        .update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("Uma versão publicada nunca muda");
        assertThat(deployment.version(draft, 1)).contains(specification("Ajudas de custo"));
    }

    @Test
    void aDeployedVersionCannotBeDeleted() {
        deployment.deploy(specification("Ajudas de custo"), new Publication(sofia, draft, 1));

        assertThatThrownBy(() -> jdbc.sql("delete from engine.specification_version where draft = :draft")
                        .param("draft", draft)
                        .update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("Uma versão publicada nunca muda");
        assertThat(deployment.version(draft, 1)).isPresent();
    }

    @Test
    void publishedByMustBeAPerson() {
        assertThatThrownBy(() -> deployment.deploy(
                        specification("Ajudas de custo"), new Publication(UUID.randomUUID(), draft, 1)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aVersionNeverDeployedIsNotFound() {
        deployment.deploy(specification("Ajudas de custo"), new Publication(sofia, draft, 1));

        assertThat(deployment.version(draft, 2)).isEmpty();
        assertThat(deployment.version(UUID.randomUUID(), 1)).isEmpty();
    }

    @Test
    void aNewProcedureStartsOnTheLatestVersion() {
        deployment.deploy(specification("Ajudas de custo"), new Publication(sofia, draft, 1));
        deployment.deploy(specification("Ajudas de custo e transporte"), new Publication(sofia, draft, 2));

        assertThat(versions.latest(draft))
                .contains(new SpecificationVersions.Version(2, specification("Ajudas de custo e transporte")));
    }

    @Test
    void eachWorkflowIsOfferedAtItsLatestVersion() {
        UUID other = UUID.randomUUID();
        deployment.deploy(specification("Ajudas de custo"), new Publication(sofia, draft, 1));
        deployment.deploy(specification("Ajudas de custo e transporte"), new Publication(sofia, draft, 2));
        deployment.deploy(specification("Requisição de material"), new Publication(sofia, other, 1));

        // Other tests deploy workflows of their own
        assertThat(versions.latestOfEach())
                .contains(
                        new SpecificationVersions.Latest(
                                draft,
                                new SpecificationVersions.Version(2, specification("Ajudas de custo e transporte"))),
                        new SpecificationVersions.Latest(
                                other, new SpecificationVersions.Version(1, specification("Requisição de material"))))
                .noneMatch(latest ->
                        latest.draft().equals(draft) && latest.version().number() == 1);
    }

    @Test
    void aWorkflowNeverDeployedHasNoLatestVersion() {
        assertThat(versions.latest(draft)).isEmpty();
    }

    static WorkflowSpecification specification(String name) {
        StepSpecification request = new StepSpecification(
                "pedido",
                new PluginRef("submission", "0.1.0"),
                "Pedido",
                "Todos os trabalhadores",
                null,
                List.of(),
                List.of(),
                List.of());
        return new WorkflowSpecification(WorkflowSpecification.SCHEMA_VERSION, name, List.of(request), List.of());
    }
}
