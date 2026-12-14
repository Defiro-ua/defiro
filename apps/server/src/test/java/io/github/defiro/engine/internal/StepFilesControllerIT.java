package io.github.defiro.engine.internal;

import static io.github.defiro.TestPeople.signedInAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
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
 * refuse for a request. Her draft is hers, not the task's; a file of an approval is opened by who
 * sees the answers.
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

    @Autowired
    StepFiles stepFiles;

    Person ana;
    Person carla;
    Person outra;
    Person joana;
    String reference;
    UUID task;

    @BeforeEach
    void carlaTookTheRequestAtAStepWithQuestions() {
        staff.startWithNobody();
        ana = staff.join("Ana Ferreira", "Divisão de Obras Municipais", "Técnica Superior");
        carla = staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira");
        outra = staff.join("outra", "Divisão Financeira", "Técnica da Divisão Financeira");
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

    // The web app before #102 sends «Aprovar» as JSON with no body: that is an approval with no answers
    @Test
    void anApprovalSentAsJsonWithNoBodyHasNoAnswers() throws Exception {
        mvc.perform(post("/api/engine/tasks/{id}/approve", task)
                        .with(signedInAs(carla.id()))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.fields.valor").value("Preencha «Valor a reembolsar»."));
    }

    // Whoever takes the task after her does not see her draft (Pedro, 2026-12-13)
    @Test
    void herDraftIsHersNotTheTasks() throws Exception {
        keep(carla, "{\"answers\": {\"valor\": 86.4}}").andExpect(status().isNoContent());
        String file = attached(carla);
        decisions.release(task, carla);

        decisions.take(task, outra);
        Requests.StepForm theirs = requests.open(reference, outra).orElseThrow().stepForm();
        assertThat(theirs.answers()).isEmpty();
        assertThat(theirs.files()).isEmpty();
        open(outra, file).andExpect(status().isNotFound());
        decisions.release(task, outra);

        decisions.take(task, carla);
        Requests.StepForm hers = requests.open(reference, carla).orElseThrow().stepForm();
        assertThat(hers.answers()).containsEntry("valor", 86.4);
        assertThat(hers.files()).extracting(StepFiles.StepFile::filename).containsExactly("mapa_calculo.pdf");
    }

    // Once someone approves the step, a draft another reviewer left there is older than that approval
    @Test
    void anApprovalOfTheStepDropsTheDraftsOfTheOthers() throws Exception {
        keep(carla, "{\"answers\": {\"valor\": 80}}").andExpect(status().isNoContent());
        String file = attached(carla);
        decisions.release(task, carla);
        decisions.take(task, outra);

        decisions.approve(task, Map.of("valor", 86.4), outra);

        open(carla, file).andExpect(status().isNotFound());
        decisions.undo(task, outra);
        decisions.release(task, outra);
        decisions.take(task, carla);
        Requests.StepForm hers = requests.open(reference, carla).orElseThrow().stepForm();
        assertThat(hers.answers()).isEmpty();
        assertThat(hers.files()).isEmpty();
    }

    // «Aprovar» while a file is still on its way: the file goes with the approval, or is refused, and
    // is never left behind in her draft
    @Test
    void aFileAttachedWhileSheApprovesGoesWithTheApprovalOrIsRefused() throws Exception {
        Queue<Callable<Boolean>> racers = new ConcurrentLinkedQueue<>(List.of(
                () -> decisions.approve(task, Map.of("valor", 86.4), carla).isPresent(),
                () -> attach(carla, "mapa", "mapa_calculo.pdf", AttachmentsTest.PDF)
                                .andReturn()
                                .getResponse()
                                .getStatus()
                        == 201));

        List<Boolean> done = Flows.race(() -> racers.poll().call());

        Procedures.Procedure procedure = procedures.find(reference).orElseThrow();
        String step = tasks.find(task).orElseThrow().step();
        assertThat(stepFiles.draftOf(procedure.id(), step, carla.id()))
                .as("her draft")
                .isEmpty();
        assertThat(stepFiles.of(task)).hasSize(done.contains(false) ? 0 : 1);
    }

    // An approval that does not go through, as when nobody can handle the next step, drops nothing
    @Test
    void aRefusedApprovalLeavesTheDraftsOfTheOthersWhole() throws Exception {
        String file = attached(carla);
        decisions.release(task, carla);
        decisions.take(task, outra);
        staff.deactivate(joana);

        assertThatThrownBy(() -> decisions.approve(task, Map.of("valor", 86.4), outra))
                .isInstanceOf(NobodyToHandleException.class);

        open(carla, file).andExpect(status().isOk()).andExpect(content().bytes(AttachmentsTest.PDF));
    }

    // The reviewers see the answers; the requester, once the request is approved at its last step
    @Test
    void herFileIsOpenedByWhoSeesTheAnswers() throws Exception {
        String file = attached(carla);
        open(carla, file).andExpect(status().isOk()).andExpect(content().bytes(AttachmentsTest.PDF));

        decisions.approve(task, Map.of("valor", 86.4), carla);

        open(joana, file).andExpect(status().isOk()).andExpect(content().bytes(AttachmentsTest.PDF));
        open(ana, file).andExpect(status().isNotFound());
    }

    @Test
    void undoingTheApprovalGivesHerFilesBackToHerDraft() throws Exception {
        attached(carla);
        decisions.approve(task, Map.of("valor", 86.4), carla);

        decisions.undo(task, carla);

        assertThat(requests.open(reference, carla).orElseThrow().stepForm().files())
                .extracting(StepFiles.StepFile::filename)
                .containsExactly("mapa_calculo.pdf");
    }

    private String attached(Person person) throws Exception {
        return JsonPath.read(
                attach(person, "mapa", "mapa_calculo.pdf", AttachmentsTest.PDF)
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(),
                "$.id");
    }

    private ResultActions open(Person person, String file) throws Exception {
        return mvc.perform(get("/api/engine/procedures/{reference}/files/{file}", reference, file)
                .with(signedInAs(person.id())));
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
    // and, as in the scenarios of #102, «Mapa de cálculo», then «Validação final», Joana's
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
        StepSpecification last = new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef("final-validation", "0.1.0"),
                "Validação final",
                "Recursos Humanos",
                5,
                List.of(),
                List.of(),
                List.of());
        List<StepSpecification> steps = List.of(request, review, last);
        deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION, "Ajudas de custo", steps, Flows.asTheDesigner(steps)),
                new Publication(publisher.id(), draft, 1));
    }
}
