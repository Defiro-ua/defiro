package io.github.defiro.engine.internal;

import static io.github.defiro.TestPeople.signedInAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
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

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class CorrectionControllerIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    Deployment deployment;

    @Autowired
    NewRequests newRequests;

    @Autowired
    Decisions decisions;

    @Autowired
    Procedures procedures;

    @Autowired
    Tasks tasks;

    @Autowired
    Staff staff;

    Person ana;
    Person carla;
    String reference;
    UUID returnedTask;

    @BeforeEach
    void carlaReturnedTheRequestAnaSubmitted() {
        staff.startWithNobody();
        ana = staff.join("Ana Ferreira", "Divisão de Obras Municipais", "Técnica Superior");
        carla = staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira");
        Person sofia = staff.join("Sofia Almeida", "Modernização Administrativa", "Gestora de workflows");
        UUID draft = UUID.randomUUID();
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
                List.of("Preenchido incorretamente"),
                List.of(),
                List.of());
        List<StepSpecification> steps = List.of(request, review);
        deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION, "Ajudas de custo", steps, Flows.asTheDesigner(steps)),
                new Publication(sofia.id(), draft, 1));
        reference = newRequests.start(draft, ana).orElseThrow().reference();
        newRequests.submit(reference, Map.of("destino", "Lisbo"), ana);
        UUID task = tasks.openOf(procedures.find(reference).orElseThrow().id())
                .getFirst()
                .id();
        decisions.take(task, carla);
        decisions.sendBack(task, List.of("Preenchido incorretamente"), "Corrija o destino.", carla);
        returnedTask = task;
    }

    @Test
    void whileTheReturnIsUndoneTheRequesterIsToldToWait() throws Exception {
        decisions.undo(returnedTask, carla);
        String carlaIsChangingIt =
                "Aguarde um momento, Carla Dias, Técnica da Divisão Financeira, está a alterar o passo anterior.";

        mvc.perform(get("/api/engine/procedures/{reference}/correction", reference)
                        .with(signedInAs(ana.id())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(carlaIsChangingIt));
        mvc.perform(multipart("/api/engine/procedures/{reference}/files", reference)
                        .file(new MockMultipartFile("file", "bilhete.pdf", "application/pdf", AttachmentsTest.PDF))
                        .param("field", "destino")
                        .with(signedInAs(ana.id()))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(carlaIsChangingIt));
    }

    @Test
    void theInboxListsTheRequestsThatCameBack() throws Exception {
        mvc.perform(get("/api/engine/returned").with(signedInAs(ana.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.reference == '" + reference + "')].by")
                        .value("Carla Dias, Técnica da Divisão Financeira"))
                .andExpect(jsonPath("$[?(@.reference == '" + reference + "')].reasons[0]")
                        .value("Preenchido incorretamente"));
    }

    @Test
    void theCorrectionHasTheLastAnswersAndWhyItCameBack() throws Exception {
        mvc.perform(get("/api/engine/procedures/{reference}/correction", reference)
                        .with(signedInAs(ana.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.answers.destino").value("Lisbo"))
                .andExpect(jsonPath("$.fields[0].id").value("destino"))
                .andExpect(jsonPath("$.returned.message").value("Corrija o destino."));
        // Carla returned it, but it is not hers to correct
        mvc.perform(get("/api/engine/procedures/{reference}/correction", reference)
                        .with(signedInAs(carla.id())))
                .andExpect(status().isNotFound());
    }

    @Test
    void resubmittingTellsTheVersionAndWhereItWent() throws Exception {
        resubmit("{\"expectedVersion\": 1, \"answers\": {\"destino\": \"Lisboa\"}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.step").value("Verificação financeira"))
                .andExpect(jsonPath("$.handledBy").value("Divisão Financeira"));
        mvc.perform(get("/api/engine/returned").with(signedInAs(ana.id())))
                .andExpect(jsonPath("$[?(@.reference == '" + reference + "')]", hasSize(0)));
    }

    @Test
    void aCorrectionWithAMistakeIsRefusedFieldByField() throws Exception {
        resubmit("{\"expectedVersion\": 1, \"answers\": {}}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.fields.destino").value("Preencha «Destino»."));
    }

    @Test
    void aRequestResubmittedAlreadyIsAConflict() throws Exception {
        resubmit("{\"expectedVersion\": 1, \"answers\": {\"destino\": \"Lisboa\"}}")
                .andExpect(status().isOk());

        resubmit("{\"expectedVersion\": 1, \"answers\": {\"destino\": \"Porto\"}}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("O pedido " + reference + " não está à espera de correção."));
    }

    @Test
    void aPageLeftOpenOnAnEarlierVersionDoesNotUndoWhatWasCorrectedSince() throws Exception {
        // Ana has version 1 open in two tabs: she corrects it in one, and Carla returns version 2
        resubmit("{\"expectedVersion\": 1, \"answers\": {\"destino\": \"Lisboa\"}}")
                .andExpect(status().isOk());
        UUID procedure = procedures.find(reference).orElseThrow().id();
        UUID second = tasks.openOf(procedure).getFirst().id();
        decisions.take(second, carla);
        decisions.sendBack(second, List.of("Preenchido incorretamente"), "Falta um documento.", carla);

        resubmit("{\"expectedVersion\": 1, \"answers\": {\"destino\": \"Lisbo\"}}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(oldPage(2)));

        assertThat(procedures.request(procedure).version()).isEqualTo(2);
        assertThat(procedures.request(procedure).answers()).containsEntry("destino", "Lisboa");
        assertThat(procedures.find(reference).orElseThrow().state()).isEqualTo(Procedures.RETURNED);
        assertThat(tasks.openOf(procedure)).isEmpty();

        resubmit("{\"expectedVersion\": 2, \"answers\": {\"destino\": \"Lisboa\"}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(3));
    }

    @Test
    void aPageThatDoesNotSayItsVersionIsAskedToReload() throws Exception {
        resubmit("{\"answers\": {\"destino\": \"Lisboa\"}}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(oldPage(1)));
    }

    private String oldPage(int version) {
        return "Esta página tem uma versão antiga do pedido " + reference + ". Recarregue-a para corrigir a versão "
                + version + ".";
    }

    private ResultActions resubmit(String json) throws Exception {
        return mvc.perform(post("/api/engine/procedures/{reference}/resubmission", reference)
                .with(signedInAs(ana.id()))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }
}
