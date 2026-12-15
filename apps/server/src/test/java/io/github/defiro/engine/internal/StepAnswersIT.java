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
 * A review step's answers (#102) keep a NIF or an IBAN encrypted, as the request's are (#91): in the
 * reviewer's draft and in her approval, read back as she typed it, and never in the history. Her
 * draft keeps only answers to the step's questions.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class StepAnswersIT {

    static final String IBAN = "PT50003500001234567890163";

    @Autowired
    NewRequests newRequests;

    @Autowired
    Decisions decisions;

    @Autowired
    Requests requests;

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

    Person carla;
    String reference;
    UUID procedure;
    UUID task;

    @BeforeEach
    void carlaTookTheRequestAtAStepThatAsksForAnIban() {
        staff.startWithNobody();
        Person ana = staff.join("Ana Ferreira", "Divisão de Obras Municipais", "Técnica Superior");
        carla = staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira");
        Person sofia = staff.join("Sofia Almeida", "Modernização Administrativa", "Gestora de workflows");
        UUID draft = UUID.randomUUID();
        deploy(draft, sofia);
        reference = newRequests.start(draft, ana).orElseThrow().reference();
        procedure = procedures.find(reference).orElseThrow().id();
        newRequests.submit(reference, Map.of("destino", "Lisboa"), ana);
        task = tasks.openOf(procedure).getFirst().id();
        decisions.take(task, carla);
    }

    @Test
    void herDraftKeepsTheIbanEncrypted() {
        assertThat(decisions.keepAnswers(task, Map.of("iban", IBAN), carla)).isTrue();

        assertThat(stored()).startsWith("enc:v1:").doesNotContain("1234567890163");
        assertThat(requests.open(reference, carla).orElseThrow().stepForm().answers())
                .containsEntry("iban", IBAN);
    }

    @Test
    void herApprovalKeepsItEncryptedAndTheHistoryNeverHasIt() {
        decisions.approve(task, Map.of("iban", IBAN), carla);

        assertThat(stored()).startsWith("enc:v1:").doesNotContain("1234567890163");
        assertThat(requests.open(reference, carla).orElseThrow().stepAnswers())
                .singleElement()
                .satisfies(answered ->
                        assertThat(answered.answers()).containsExactly(new StepAnswers.Shown("IBAN", "iban", IBAN)));
        assertThat(auditLog.of(procedure))
                .allSatisfy(entry -> assertThat(String.valueOf(entry.details())).doesNotContain("1234567890163"));
    }

    // As a client other than the web app could send it: a NIF as a number, and an answer to no question
    @Test
    void herDraftHasOnlyTheStepsQuestionsAndANifSentAsANumberIsEncryptedToo() {
        assertThat(decisions.keepAnswers(task, Map.of("nif", 234567414, "destino", "Lisboa"), carla))
                .isTrue();

        assertThat(stored("nif")).startsWith("enc:v1:").doesNotContain("234567414");
        assertThat(jdbc.sql(
                                "select jsonb_exists(answers, 'destino') from engine.step_answers where procedure = :procedure")
                        .param("procedure", procedure)
                        .query(Boolean.class)
                        .single())
                .as("an answer to no question of the step")
                .isFalse();
        assertThat(requests.open(reference, carla).orElseThrow().stepForm().answers())
                .containsExactly(Map.entry("nif", "234567414"));
    }

    private String stored() {
        return stored("iban");
    }

    private String stored(String question) {
        return jdbc.sql("select answers ->> :question from engine.step_answers where procedure = :procedure")
                .param("question", question)
                .param("procedure", procedure)
                .query(String.class)
                .single();
    }

    // A request with a destination, then a review step that asks its reviewer for a NIF and an IBAN
    private void deploy(UUID draft, Person publisher) {
        StepSpecification request = new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef("submission", "0.1.0"),
                "Pedido",
                "Todos os trabalhadores",
                null,
                List.of(),
                List.of(),
                List.of(NewRequestsIT.DESTINO));
        StepSpecification review = new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef("review", "0.1.0"),
                "Verificação financeira",
                "Divisão Financeira",
                5,
                List.of(),
                List.of(),
                List.of(
                        new FieldSpecification("nif", "NIF", "nif", false, List.of()),
                        new FieldSpecification("iban", "IBAN", "iban", true, List.of())),
                // It sees them in full (#109)
                true);
        List<StepSpecification> steps = List.of(request, review);
        deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION, "Ajudas de custo", steps, Flows.asTheDesigner(steps)),
                new Publication(publisher.id(), draft, 1));
    }
}
