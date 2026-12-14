package io.github.defiro.engine.internal;

import static io.github.defiro.TestPeople.signedInAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Who sees a request's NIF and IBAN in full (#109): its requester, and whoever handles a step the
 * workflow marks («seesProtectedFields»). Everybody else gets them masked from the Engine, wherever
 * it gives answers back: the request's, and the ones before a correction.
 *
 * <p>The path is «Validação da chefia», not marked, then «Verificação financeira», marked, then
 * «Validação final», not marked.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class MaskedFieldsIT {

    static final String NIF = "234567414";
    static final String MASKED_NIF = "••• ••• 414";
    static final String IBAN = "PT50003500001234567890163";
    static final String MASKED_IBAN = "PT50 •••• 9016 3";
    // Another valid one, that ends the same: masked, it cannot be told from the first
    static final String SAME_ENDING = "PT50003500001000002490163";
    static final Map<String, Object> ANSWERS = Map.of("destino", "Lisboa", "nif", NIF, "iban", IBAN);

    static final String REASON = "Preenchido incorretamente";

    @Autowired
    NewRequests newRequests;

    @Autowired
    Corrections corrections;

    @Autowired
    Decisions decisions;

    @Autowired
    Requests requests;

    @Autowired
    Procedures procedures;

    @Autowired
    Tasks tasks;

    @Autowired
    Deployment deployment;

    @Autowired
    Staff staff;

    @Autowired
    MockMvc mvc;

    Person ana;
    Person rui;
    Person outraChefia;
    Person carla;
    Person joana;
    String reference;

    @BeforeEach
    void anaSubmittedARequestWithHerNifAndIban() {
        staff.startWithNobody();
        ana = staff.join("Ana Ferreira", "Divisão de Obras Municipais", "Técnica Superior");
        rui = staff.join("Rui Matos", "Divisão de Obras Municipais", "Chefe de Divisão", "Chefias");
        outraChefia = staff.join("outra", "Divisão de Obras Municipais", "Chefe de Divisão", "Chefias");
        carla = staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira");
        joana = staff.join("Joana Pires", "Recursos Humanos", "Técnica de Recursos Humanos");
        Person sofia = staff.join("Sofia Almeida", "Modernização Administrativa", "Gestora de workflows");
        UUID draft = UUID.randomUUID();
        deploy(draft, sofia);
        reference = newRequests.start(draft, ana).orElseThrow().reference();
        newRequests.submit(reference, ANSWERS, ana);
    }

    @Test
    void whoHandlesAStepNotMarkedSeesThemMaskedAndTheOtherAnswersAsTheyAre() {
        assertThat(answer(rui, "nif").value()).isEqualTo(MASKED_NIF);
        assertThat(answer(rui, "iban").value()).isEqualTo(MASKED_IBAN);
        assertThat(answer(rui, "destino").value()).isEqualTo("Lisboa");

        take(rui);
        assertThat(answer(rui, "iban").value()).as("once he has the task too").isEqualTo(MASKED_IBAN);
    }

    @Test
    void whoHandlesAMarkedStepSeesThemInFull() {
        approve(rui);

        assertThat(answer(carla, "nif").value()).isEqualTo(NIF);
        assertThat(answer(carla, "iban").value()).isEqualTo(IBAN);
    }

    @Test
    void theRequesterAlwaysSeesTheirOwnInFull() {
        assertThat(answer(ana, "nif").value()).isEqualTo(NIF);
        assertThat(answer(ana, "iban").value()).isEqualTo(IBAN);

        sendBack(rui);

        assertThat(answer(ana, "iban").value()).as("once it is returned").isEqualTo(IBAN);
        assertThat(corrections.correction(reference, ana).orElseThrow().answers())
                .as("to correct it")
                .containsEntry("nif", NIF)
                .containsEntry("iban", IBAN);
    }

    // A person who is not handling the request now sees what their own step saw
    @Test
    void onceTheRequestGoesOnEachPersonSeesWhatTheirOwnStepSaw() {
        approve(rui);
        assertThat(answer(rui, "iban").value())
                .as("the manager, at Finance's step")
                .isEqualTo(MASKED_IBAN);

        approve(carla);
        approve(joana);

        assertThat(requests.open(reference, carla).orElseThrow().status()).isEqualTo("closed");
        assertThat(answer(carla, "iban").value()).as("Finance, who pays it").isEqualTo(IBAN);
        assertThat(answer(rui, "iban").value()).as("the manager").isEqualTo(MASKED_IBAN);
        assertThat(answer(joana, "iban").value()).as("the final validation").isEqualTo(MASKED_IBAN);
    }

    // The permissions of two steps do not add up: at the manager's step, this is what the manager sees
    @Test
    void whoHandlesBothKindsOfStepSeesWhatTheStepTheyHandleNowDoes() {
        Person both = staff.join(
                "Duas Funções", "Divisão de Obras Municipais", "Chefe de Divisão", "Chefias", "Divisão Financeira");
        sendBack(rui);
        resubmit(Map.of("destino", "Porto", "nif", NIF, "iban", IBAN));
        assertThat(answer(both, "iban").value()).as("at the manager's step").isEqualTo(MASKED_IBAN);

        approve(rui);
        assertThat(answer(both, "iban").value()).as("at Finance's step").isEqualTo(IBAN);

        sendBack(carla);
        resubmit(Map.of("destino", "Faro", "nif", NIF, "iban", IBAN));
        assertThat(answer(both, "iban").value())
                .as("back at the manager's step")
                .isEqualTo(MASKED_IBAN);
    }

    @Test
    void theAnswerBeforeACorrectionIsMaskedTooAndStillMarkedAsChanged() {
        sendBack(rui);
        resubmit(Map.of("destino", "Lisboa", "nif", NIF, "iban", SAME_ENDING));

        assertThat(answer(rui, "iban"))
                .as("a change only in the digits he does not see")
                .isEqualTo(new Requests.Answer("iban", "IBAN", "iban", MASKED_IBAN, true, MASKED_IBAN));
        assertThat(answer(rui, "nif").changed()).isFalse();

        approve(rui);
        assertThat(answer(carla, "iban"))
                .isEqualTo(new Requests.Answer("iban", "IBAN", "iban", SAME_ENDING, true, IBAN));
    }

    // The whole answer, as the browser gets it: the full values are nowhere in it
    @Test
    void theFullValuesNeverLeaveTheServerForAStepNotMarked() throws Exception {
        approve(rui);
        sendBack(carla);
        resubmit(Map.of("destino", "Porto", "nif", NIF, "iban", SAME_ENDING));

        assertThat(sent(outraChefia))
                .contains(MASKED_NIF, MASKED_IBAN, "Porto")
                .doesNotContain(NIF)
                .doesNotContain("0035000")
                .doesNotContain("enc:v1:");
        assertThat(sent(ana)).contains(NIF, SAME_ENDING);
    }

    private String sent(Person person) throws Exception {
        return mvc.perform(get("/api/engine/procedures/{reference}", reference).with(signedInAs(person.id())))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    private Requests.Answer answer(Person person, String field) {
        return requests.open(reference, person).orElseThrow().answers().stream()
                .filter(answer -> answer.field().equals(field))
                .findFirst()
                .orElseThrow();
    }

    private UUID take(Person person) {
        UUID procedure = procedures.find(reference).orElseThrow().id();
        UUID task = tasks.openOf(procedure).getFirst().id();
        decisions.take(task, person);
        return task;
    }

    private void approve(Person person) {
        decisions.approve(take(person), Map.of(), person);
    }

    private void sendBack(Person person) {
        decisions.sendBack(take(person), List.of(REASON), "Corrija, por favor.", person);
    }

    private void resubmit(Map<String, Object> answers) {
        int version = corrections.correction(reference, ana).orElseThrow().version();
        corrections.resubmit(reference, version, answers, ana);
    }

    private void deploy(UUID draft, Person publisher) {
        List<StepSpecification> steps = List.of(
                step(
                        "Pedido",
                        "submission",
                        "Todos os trabalhadores",
                        false,
                        NewRequestsIT.DESTINO,
                        new FieldSpecification("nif", "NIF", "nif", true, List.of()),
                        new FieldSpecification("iban", "IBAN", "iban", true, List.of())),
                step("Validação da chefia", "review", "Chefias da unidade do requerente", false),
                step("Verificação financeira", "review", "Divisão Financeira", true),
                step("Validação final", "final-validation", "Recursos Humanos", false));
        deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION, "Ajudas de custo", steps, Flows.asTheDesigner(steps)),
                new Publication(publisher.id(), draft, 1));
    }

    private static StepSpecification step(
            String name, String plugin, String handledBy, boolean marked, FieldSpecification... fields) {
        boolean request = plugin.equals("submission");
        return new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef(plugin, "0.1.0"),
                name,
                handledBy,
                request ? null : 5,
                request ? List.of() : List.of(REASON),
                List.of(),
                List.of(fields),
                marked);
    }
}
