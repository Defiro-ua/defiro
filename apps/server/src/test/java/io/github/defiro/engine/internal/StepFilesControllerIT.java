package io.github.defiro.engine.internal;

import static io.github.defiro.TestPeople.signedInAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * The reviewer's answers and files at her step (#102), through the task's endpoints: only she, while
 * she has the task, keeps a draft, attaches and removes files, and UC15's checks refuse what they
 * refuse for a request.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class StepFilesControllerIT {

    @Autowired
    MockMvc mvc;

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
    Deployment deployment;

    @Autowired
    Staff staff;

    Person carla;
    Person joana;
    String reference;
    UUID task;

    @BeforeEach
    void carlaTookTheRequestAtAStepWithQuestions() {
        staff.startWithNobody();
        Person ana = staff.join("Ana Ferreira", "Divisão de Obras Municipais", "Técnica Superior");
        carla = staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira");
        joana = staff.join("Joana Pires", "Recursos Humanos", "Técnica de Recursos Humanos");
        Person sofia = staff.join("Sofia Almeida", "Modernização Administrativa", "Gestora de workflows");
        UUID draft = UUID.randomUUID();
        deploy(draft, sofia);
        reference = newRequests.start(draft, ana).orElseThrow().reference();
        newRequests.submit(reference, Map.of("destino", "Lisboa"), ana);
        task = tasks.openOf(procedures.find(reference).orElseThrow().id())
                .getFirst()
                .id();
        decisions.take(task, carla);
    }

    @Test
    void aFileIsAttachedInItsQuestionAndRemoved() throws Exception {
        String id = JsonPath.read(
                attach(carla, "mapa", "mapa_calculo.pdf", AttachmentsTest.PDF)
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.field").value("mapa"))
                        .andExpect(jsonPath("$.filename").value("mapa_calculo.pdf"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString(),
                "$.id");
        assertThat(requests.open(reference, carla).orElseThrow().stepForm().files())
                .singleElement()
                .satisfies(file -> assertThat(file.filename()).isEqualTo("mapa_calculo.pdf"));

        remove(carla, id).andExpect(status().isNoContent());
        remove(carla, id).andExpect(status().isNotFound());
        assertThat(requests.open(reference, carla).orElseThrow().stepForm().files())
                .isEmpty();
    }

    @Test
    void whatUc15RefusesIsRefused() throws Exception {
        attach(carla, "mapa", "mapa.docx", AttachmentsTest.DOCX)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Não foi possível juntar «mapa.docx»: não é PDF, JPG nem PNG."));
        attach(carla, "valor", "mapa_calculo.pdf", AttachmentsTest.PDF)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("«Valor a reembolsar» não leva ficheiros."));
        attach(carla, "fatura", "mapa_calculo.pdf", AttachmentsTest.PDF)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(Answers.NOT_IN_THE_FORM));
    }

    @Test
    void onlyWhoHasTheTaskKeepsADraftOrAttachesFiles() throws Exception {
        String id = JsonPath.read(
                attach(carla, "mapa", "mapa_calculo.pdf", AttachmentsTest.PDF)
                        .andReturn()
                        .getResponse()
                        .getContentAsString(),
                "$.id");

        attach(joana, "mapa", "outro.pdf", AttachmentsTest.PDF).andExpect(status().isNotFound());
        remove(joana, id).andExpect(status().isNotFound());
        keep(joana, "{\"answers\": {\"valor\": 86.4}}").andExpect(status().isNotFound());
    }

    @Test
    void herDraftIsWhatSheSentLast() throws Exception {
        keep(carla, "{\"answers\": {\"valor\": 86.4}}").andExpect(status().isNoContent());
        assertThat(requests.open(reference, carla).orElseThrow().stepForm().answers())
                .containsEntry("valor", 86.4);

        // She erased it: a body with no answers is a draft with none
        keep(carla, "{}").andExpect(status().isNoContent());
        assertThat(requests.open(reference, carla).orElseThrow().stepForm().answers())
                .doesNotContainKey("valor");
    }

    @Test
    void anApprovalWithoutItsAnswersIsRefusedQuestionByQuestion() throws Exception {
        mvc.perform(post("/api/engine/tasks/{id}/approve", task)
                        .with(signedInAs(carla.id()))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.fields.valor").value("Preencha «Valor a reembolsar»."))
                .andExpect(jsonPath("$.fields", aMapWithSize(1)));
    }

    private ResultActions attach(Person person, String field, String filename, byte[] content) throws Exception {
        return mvc.perform(multipart("/api/engine/tasks/{id}/files", task)
                .file(new MockMultipartFile("file", filename, "application/octet-stream", content))
                .param("field", field)
                .with(signedInAs(person.id()))
                .with(csrf()));
    }

    private ResultActions remove(Person person, String file) throws Exception {
        return mvc.perform(delete("/api/engine/tasks/{id}/files/{file}", task, file)
                .with(signedInAs(person.id()))
                .with(csrf()));
    }

    private ResultActions keep(Person person, String body) throws Exception {
        return mvc.perform(put("/api/engine/tasks/{id}/answers", task)
                .with(signedInAs(person.id()))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    // A request with a destination, then «Verificação financeira», which asks «Valor a reembolsar» (#31)
    // and, as in the scenarios of #102, «Mapa de cálculo»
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
                        new FieldSpecification("valor", "Valor a reembolsar", "number", true, List.of()),
                        new FieldSpecification("mapa", "Mapa de cálculo", "files", false, List.of())));
        List<StepSpecification> steps = List.of(request, review);
        deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION, "Ajudas de custo", steps, Flows.asTheDesigner(steps)),
                new Publication(publisher.id(), draft, 1));
    }
}
