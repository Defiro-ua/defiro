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

/**
 * The NIF and the IBAN are protected fields (legal requirements §3.2 and §7.2): each value is stored
 * encrypted on its own, even inside the database, and never goes into the history.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ProtectedFieldsIT {

    static final String NIF = "234567414";
    static final String IBAN = "PT50003500001234567890163";
    static final Map<String, Object> ANSWERS = Map.of("destino", "Lisboa", "nif", NIF, "iban", IBAN);

    @Autowired
    NewRequests newRequests;

    @Autowired
    Corrections corrections;

    @Autowired
    Decisions decisions;

    @Autowired
    Procedures procedures;

    @Autowired
    Tasks tasks;

    @Autowired
    AuditLog auditLog;

    @Autowired
    Deployment deployment;

    @Autowired
    Staff staff;

    @Autowired
    JdbcClient jdbc;

    Person ana;
    Person carla;
    String reference;
    UUID procedure;

    @BeforeEach
    void anaSubmittedARequestWithHerNifAndIban() {
        staff.startWithNobody();
        ana = staff.join("Ana Ferreira", "Divisão de Obras Municipais", "Técnica Superior");
        carla = staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira");
        Person sofia = staff.join("Sofia Almeida", "Modernização Administrativa", "Gestora de workflows");
        UUID draft = UUID.randomUUID();
        deploy(draft, sofia);
        reference = newRequests.start(draft, ana).orElseThrow().reference();
        procedure = procedures.find(reference).orElseThrow().id();
        newRequests.submit(reference, ANSWERS, ana);
    }

    @Test
    void theNifAndTheIbanAreStoredEncryptedAndTheOtherAnswersAsTheyWereTyped() {
        assertThat(stored(1, "nif")).startsWith("enc:v1:").doesNotContain(NIF);
        assertThat(stored(1, "iban")).startsWith("enc:v1:").doesNotContain("1234567890163");
        assertThat(stored(1, "destino")).isEqualTo("Lisboa");
    }

    @Test
    void theEngineReadsThemAsTheyWereTyped() {
        assertThat(procedures.request(procedure).answers()).isEqualTo(ANSWERS);
    }

    // Bernardo, on #91: nobody could open the request again, nor decide on it
    @Test
    void aTextAnswerThatLooksEncryptedIsReadAsItWasTyped() {
        UUID task = tasks.openOf(procedure).getFirst().id();
        decisions.take(task, carla);
        decisions.sendBack(task, List.of("Preenchido incorretamente"), "Corrija o destino.", carla);
        Map<String, Object> typed = Map.of("destino", "enc:v1:abc", "nif", NIF, "iban", IBAN);

        corrections.resubmit(reference, 1, typed, ana);

        assertThat(procedures.request(procedure).answers()).isEqualTo(typed);
        assertThat(procedures.allVersions(procedure))
                .extracting(version -> version.answers().get("destino"))
                .containsExactly("enc:v1:abc", "Lisboa");
    }

    @Test
    void aCorrectedRequestStoresThemEncryptedToo() {
        UUID task = tasks.openOf(procedure).getFirst().id();
        decisions.take(task, carla);
        decisions.sendBack(task, List.of("Preenchido incorretamente"), "Corrija o destino.", carla);

        corrections.resubmit(reference, 1, Map.of("destino", "Porto", "nif", NIF, "iban", IBAN), ana);

        assertThat(stored(2, "nif")).startsWith("enc:v1:").doesNotContain(NIF);
        assertThat(stored(2, "iban")).startsWith("enc:v1:").doesNotContain("1234567890163");
        assertThat(procedures.allVersions(procedure))
                .allSatisfy(version ->
                        assertThat(version.answers()).containsEntry("nif", NIF).containsEntry("iban", IBAN));
    }

    @Test
    void theHistoryNeverHasThem() {
        assertThat(auditLog.of(procedure))
                .isNotEmpty()
                .allSatisfy(entry -> assertThat(String.valueOf(entry.details()))
                        .doesNotContain(NIF)
                        .doesNotContain("1234567890163"));
    }

    private String stored(int version, String field) {
        return jdbc.sql("""
                        select answers ->> :field from engine.request_data
                        where procedure = :procedure and version = :version""")
                .param("field", field)
                .param("procedure", procedure)
                .param("version", version)
                .query(String.class)
                .single();
    }

    // A request with a destination, a NIF and an IBAN, then a review that may send it back
    private void deploy(UUID draft, Person publisher) {
        StepSpecification request = new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef("submission", "0.1.0"),
                "Pedido",
                "Todos os trabalhadores",
                null,
                List.of(),
                List.of(),
                List.of(
                        NewRequestsIT.DESTINO,
                        new FieldSpecification("nif", "NIF", "nif", true, List.of()),
                        new FieldSpecification("iban", "IBAN", "iban", true, List.of())));
        StepSpecification review = new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef("review", "0.1.0"),
                "Verificação financeira",
                "Divisão Financeira",
                5,
                List.of("Preenchido incorretamente"),
                List.of(),
                List.of());
        List<StepSpecification> steps = List.of(request, review);
        deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION, "Ajudas de custo", steps, Flows.asTheDesigner(steps)),
                new Publication(publisher.id(), draft, 1));
    }
}
