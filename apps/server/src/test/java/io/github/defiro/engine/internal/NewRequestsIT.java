package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.identity.Person;
import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.time.Year;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class NewRequestsIT {

    static final FieldSpecification DESTINO =
            new FieldSpecification("destino", "Destino", "short-text", true, List.of());

    @Autowired
    NewRequests newRequests;

    @Autowired
    Deployment deployment;

    @Autowired
    Procedures procedures;

    @Autowired
    JdbcClient jdbc;

    // Ana makes the requests; she is in no group, and her manager is Rui Matos
    final Person ana = new Person(
            UUID.randomUUID().toString(),
            "Ana Ferreira",
            "Técnica Superior",
            "Divisão de Obras Municipais",
            "Rui Matos",
            List.of());

    final UUID draft = UUID.randomUUID();

    @Test
    void aRequestStartsOnTheWorkflowsLatestVersion() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);
        WorkflowSpecification latest = deploy("Ajudas de custo", "Todos os trabalhadores", 2);

        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        assertThat(procedures.find(reference).orElseThrow().specification()).isEqualTo(latest);
        assertThat(jdbc.sql("select version from engine.procedure where reference = :reference")
                        .param("reference", reference)
                        .query(Integer.class)
                        .single())
                .isEqualTo(2);
    }

    @Test
    void aRequestGetsItsReferenceWhenItStarts() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);

        String first = newRequests.start(draft, ana).orElseThrow().reference();
        String next = newRequests.start(draft, ana).orElseThrow().reference();

        // Other tests start requests of «Ajudas de custo» too, so only the year and the order are known
        int year = Year.now(Time.LISBON).getValue();
        assertThat(first).matches("AC-" + year + "-\\d{4}");
        assertThat(number(next)).isEqualTo(number(first) + 1);
    }

    @Test
    void aStartedRequestWaitsForItsRequesterAtTheRequestStep() {
        WorkflowSpecification specification = deploy("Ajudas de custo", "Todos os trabalhadores", 1);

        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        Procedures.Procedure started = procedures.find(reference).orElseThrow();
        assertThat(started.state()).isEqualTo(Procedures.STARTED);
        assertThat(started.currentStep())
                .isEqualTo(specification.steps().getFirst().id());
        assertThat(started.requester()).isEqualTo(PersonIds.of(ana));
        assertThat(participants(started.id())).containsExactly(PersonIds.of(ana));
    }

    @Test
    void aStartedRequestHasNoDataYet() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);

        String reference = newRequests.start(draft, ana).orElseThrow().reference();

        assertThat(jdbc.sql("""
                                select count(*) from engine.request_data d join engine.procedure p on p.id = d.procedure
                                where p.reference = :reference""")
                        .param("reference", reference)
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    @Test
    void aRequestStartsWithTheRequestersProfile() {
        deploy("Ajudas de custo", "Todos os trabalhadores", 1);

        assertThat(newRequests.start(draft, ana).orElseThrow().requester())
                .isEqualTo(new RequestData.Requester(
                        "Ana Ferreira", "Técnica Superior", "Divisão de Obras Municipais", "Rui Matos"));
    }

    @Test
    void someoneWhoMayNotMakeTheRequestCannotStartIt() {
        deploy("Requisição de material", "Divisão Financeira", 1);

        assertThatThrownBy(() -> newRequests.start(draft, ana)).isInstanceOf(NotAllowedException.class);
    }

    @Test
    void someoneOfTheUnitThatMakesTheRequestCanStartIt() {
        deploy("Requisição de material", "Divisão Financeira", 1);
        Person carla = new Person(
                UUID.randomUUID().toString(),
                "Carla Dias",
                "Técnica da Divisão Financeira",
                "Divisão Financeira",
                "Rui Matos",
                List.of());

        assertThat(newRequests.start(draft, carla).orElseThrow().reference()).startsWith("RM-");
    }

    @Test
    void aWorkflowNeverDeployedCannotBeStarted() {
        assertThat(newRequests.start(UUID.randomUUID(), ana)).isEmpty();
    }

    private WorkflowSpecification deploy(String name, String requestedBy, int revision) {
        StepSpecification request = new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef("submission", "0.1.0"),
                "Pedido",
                requestedBy,
                null,
                List.of(),
                List.of(),
                List.of(DESTINO));
        StepSpecification review = new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef("review", "0.1.0"),
                "Verificação financeira",
                "Divisão Financeira",
                null,
                List.of(),
                List.of(),
                List.of());
        List<StepSpecification> steps = List.of(request, review);
        WorkflowSpecification specification = new WorkflowSpecification(
                WorkflowSpecification.SCHEMA_VERSION, name, steps, Flows.asTheDesigner(steps));
        deployment.deploy(specification, new Publication("sofia", draft, revision));
        return specification;
    }

    private List<UUID> participants(UUID procedure) {
        return jdbc.sql("select person from engine.participant where procedure = :procedure")
                .param("procedure", procedure)
                .query(UUID.class)
                .list();
    }

    private static int number(String reference) {
        return Integer.parseInt(reference.substring(reference.lastIndexOf('-') + 1));
    }
}
