package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RequestsIT {

    @Autowired
    Requests requests;

    @Autowired
    Decisions decisions;

    @Autowired
    ProcedureSeed seed;

    @Autowired
    Deployment deployment;

    @Autowired
    JdbcClient jdbc;

    final String reference = "IT-" + UUID.randomUUID().toString().substring(0, 8);
    final RequestData.Requester asAna =
            new RequestData.Requester("Ana Ferreira", "Técnica Superior", "Divisão de Obras Municipais", "Rui Matos");

    Person ana;
    Person carla;
    Person outra;
    Person rui;
    Person sofia;

    @Autowired
    Staff staff;

    ProcedureSeed.Submitted submitted;
    StepSpecification review;
    UUID draft;
    int version;

    @BeforeEach
    void anaSubmittedARequest() {
        staff.startWithNobody();
        ana = staff.join("ana", "Divisão de Obras Municipais", "Técnica Superior");
        carla = staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira");
        outra = staff.join("outra", "Divisão Financeira", "Técnico");
        rui = staff.join("rui", "Divisão de Obras Municipais", "Técnico");
        sofia = staff.join("sofia", "Modernização Administrativa", "Técnico");
        StepSpecification request = step("Pedido", "submission", "Todos os trabalhadores");
        // A unit, so the test needs no group ids.
        review = step("Verificação financeira", "review", "Divisão Financeira");
        draft = UUID.randomUUID();
        version = deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION, "Ajudas de custo", List.of(request, review), List.of()),
                new Publication(sofia.id(), draft, 1));
        submitted = seed.submit(reference, draft, version, review, ana.id(), asAna, Map.of("destino", "Lisboa"));
    }

    @Test
    void theRequesterOpensTheirRequest() {
        assertThat(requests.open(reference, ana))
                .hasValueSatisfying(opened -> assertThat(opened.answers())
                        // By the form's questions; never resubmitted, so nothing is marked as changed.
                        .containsExactly(
                                new Requests.Answer("destino", "Destino", "short-text", "Lisboa", false, null)));
    }

    @Test
    void aCandidateOfTheCurrentStepOpensIt() {
        assertThat(requests.open(reference, carla)).hasValueSatisfying(opened -> {
            assertThat(opened.task()).as("a task she has not taken yet").isNull();
            assertThat(opened.reviewer()).isNull();
        });
    }

    @Test
    void aCandidateWhoTookTheTaskMayDecideIt() {
        decisions.take(submitted.task(), carla);

        assertThat(requests.open(reference, carla))
                .hasValueSatisfying(opened ->
                        assertThat(opened.task()).as("the task she may decide").isEqualTo(submitted.task()));
    }

    @Test
    void theOtherCandidatesSeeWhoTookTheTaskAndMayNotDecideIt() {
        decisions.take(submitted.task(), carla);

        assertThat(requests.open(reference, outra)).hasValueSatisfying(opened -> {
            assertThat(opened.task()).isNull();
            assertThat(opened.reviewer()).isEqualTo("Carla Dias, Técnica da Divisão Financeira");
        });
    }

    @Test
    void theRequesterHasNoTaskToDecide() {
        assertThat(requests.open(reference, ana))
                .hasValueSatisfying(opened -> assertThat(opened.task()).isNull());
    }

    @Test
    void aParticipantOpensIt() {
        // As the candidates of an earlier task are (UC13)
        jdbc.sql("insert into engine.participant (procedure, person) values (:procedure, :person)")
                .param("procedure", submitted.procedure())
                .param("person", rui.id())
                .update();

        assertThat(requests.open(reference, rui)).isPresent();
    }

    @Test
    void forAnyoneElseThereIsNoSuchRequest() {
        assertThat(requests.open(reference, sofia)).isEmpty();
    }

    @Test
    void theRequestIsItsNewestVersion() {
        jdbc.sql("""
                        insert into engine.request_data (procedure, version, answers, requester)
                        values (:procedure, 2, '{"destino": "Porto"}', cast(:requester as jsonb))""")
                .param("procedure", submitted.procedure())
                .param("requester", ProcedureTablesIT.REQUESTER)
                .update();

        assertThat(requests.open(reference, carla)).hasValueSatisfying(opened -> {
            assertThat(opened.version()).isEqualTo(2);
            assertThat(opened.answers())
                    .containsExactly(new Requests.Answer("destino", "Destino", "short-text", "Porto", true, "Lisboa"));
        });
    }

    @Test
    void thereIsNoRequestWithAnUnknownReference() {
        assertThat(requests.open("IT-unknown", ana)).isEmpty();
    }

    @Test
    void aFileOfAnotherRequestIsNotFoundThroughThisOne() {
        ProcedureSeed.Submitted elsewhere =
                seed.submit(reference + "-b", draft, version, review, ana.id(), asAna, Map.of());
        UUID file = seed.attach(elsewhere, "fatura_hotel.pdf", new byte[] {1});

        assertThat(requests.file(reference, file, ana)).isEmpty();
    }

    @Test
    void aCandidateOfTheFinalValidationSeesTheChecks() {
        String ref = finalValidationRequest();

        assertThat(requests.open(ref, carla)).hasValueSatisfying(opened -> {
            assertThat(opened.finalValidation()).isTrue();
            assertThat(opened.checks())
                    .extracting(FinalChecks.Check::name)
                    .containsExactly(FinalChecks.DATES, FinalChecks.RECEIPTS, FinalChecks.EARLIER_STEPS);
            assertThat(opened.checks()).allMatch(FinalChecks.Check::passed);
        });
    }

    @Test
    void theRequesterSeesNoChecks() {
        String ref = finalValidationRequest();

        assertThat(requests.open(ref, ana)).hasValueSatisfying(opened -> {
            assertThat(opened.finalValidation()).isTrue();
            assertThat(opened.checks()).isEmpty();
        });
    }

    @Test
    void noChecksAtAnotherStep() {
        assertThat(requests.open(reference, carla)).hasValueSatisfying(opened -> {
            assertThat(opened.finalValidation()).isFalse();
            assertThat(opened.checks()).isEmpty();
        });
    }

    // As AC-2026-0122: the certificate matches the trip and the two expenses have their receipts
    private String finalValidationRequest() {
        String ref = "IT-" + UUID.randomUUID().toString().substring(0, 8);
        StepSpecification last = step("Validação final", "final-validation", "Divisão Financeira");
        UUID finalDraft = UUID.randomUUID();
        int finalVersion = deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION,
                        "Ajudas de custo",
                        List.of(step("Pedido", "submission", "Todos os trabalhadores"), last),
                        List.of()),
                new Publication(UUID.randomUUID(), finalDraft, 1));
        seed.submit(
                ref,
                finalDraft,
                finalVersion,
                last,
                ana.id(),
                asAna,
                Map.of(
                        "destino",
                        "Coimbra",
                        "partida",
                        "2026-10-23T08:00",
                        "regresso",
                        "2026-10-24T18:30",
                        "certIni",
                        "2026-10-23",
                        "certFim",
                        "2026-10-24",
                        "despesas",
                        List.of(
                                Map.of(
                                        "valor",
                                        "43.20",
                                        "comprovativo",
                                        UUID.randomUUID().toString()),
                                Map.of(
                                        "valor",
                                        "62.00",
                                        "comprovativo",
                                        UUID.randomUUID().toString()))));
        return ref;
    }

    private static StepSpecification step(String name, String plugin, String handledBy) {
        return new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef(plugin, "0.1.0"),
                name,
                handledBy,
                null,
                List.of(),
                List.of(),
                // The request's form; the review steps have none
                "submission".equals(plugin) ? List.of(DESTINO) : List.of());
    }

    static final FieldSpecification DESTINO =
            new FieldSpecification("destino", "Destino", "short-text", true, List.of());
}
