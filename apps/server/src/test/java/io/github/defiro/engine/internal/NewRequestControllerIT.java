package io.github.defiro.engine.internal;

import static io.github.defiro.TestPeople.signedInAs;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class NewRequestControllerIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    Deployment deployment;

    @Autowired
    Staff staff;

    Person ana;
    Person carla;
    Person sofia;
    final UUID draft = UUID.randomUUID();

    @BeforeEach
    void theOrganization() {
        staff.startWithNobody();
        ana = staff.join("Ana Ferreira", "Divisão de Obras Municipais", "Técnica Superior");
        staff.reportsTo(ana, staff.join("Rui Matos", "Divisão de Obras Municipais", "Chefe de Divisão"));
        // Someone in the unit of the first review step, so a submitted request has someone to review it
        carla = staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira");
        sofia = staff.join("Sofia Almeida", "Modernização Administrativa", "Gestora de workflows");
    }

    @Test
    void startingARequestGivesItsReferenceAndTheRequestersProfile() throws Exception {
        deploy("Todos os trabalhadores");

        start(ana)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reference", matchesPattern("AC-\\d{4}-\\d{4}")))
                .andExpect(header().string(HttpHeaders.LOCATION, matchesPattern("/api/engine/procedures/AC-.*")))
                .andExpect(jsonPath("$.requester.name").value("Ana Ferreira"))
                .andExpect(jsonPath("$.requester.jobTitle").value("Técnica Superior"))
                .andExpect(jsonPath("$.requester.unit").value("Divisão de Obras Municipais"))
                .andExpect(jsonPath("$.requester.manager").value("Rui Matos"));
    }

    @Test
    void novoPedidoListsTheWorkflowsThePersonMayStart() throws Exception {
        deploy("Todos os trabalhadores");

        mvc.perform(get("/api/engine/workflows").with(signedInAs(ana.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.workflow == '" + draft + "')].name").value("Ajudas de custo"))
                .andExpect(jsonPath("$[?(@.workflow == '" + draft + "')].path[*]")
                        .value(contains("Pedido", "Verificação financeira")));
    }

    @Test
    void novoPedidoDoesNotListAWorkflowThePersonMayNotStart() throws Exception {
        deploy("Divisão Financeira");

        mvc.perform(get("/api/engine/workflows").with(signedInAs(ana.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.workflow == '" + draft + "')]").isEmpty());
    }

    @Test
    void aWorkflowNeverPublishedIsNotFound() throws Exception {
        start(ana).andExpect(status().isNotFound());
    }

    @Test
    void someoneWhoMayNotMakeTheRequestIsNotAllowedToStartIt() throws Exception {
        deploy("Divisão Financeira");

        start(ana).andExpect(status().isForbidden());
    }

    @Test
    void aStartedRequestGivesItsForm() throws Exception {
        deploy("Todos os trabalhadores");
        String reference = started(ana);

        mvc.perform(get("/api/engine/procedures/{reference}/form", reference).with(signedInAs(ana.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workflow").value("Ajudas de custo"))
                .andExpect(jsonPath("$.requester.manager").value("Rui Matos"))
                .andExpect(jsonPath("$.fields[0].id").value("destino"))
                .andExpect(jsonPath("$.fields[0].type").value("short-text"))
                .andExpect(jsonPath("$.fields[0].required").value(true));
        mvc.perform(get("/api/engine/procedures/{reference}/form", reference).with(signedInAs(carla.id())))
                .andExpect(status().isNotFound());
    }

    @Test
    void submittingTellsWhereTheRequestWent() throws Exception {
        deploy("Todos os trabalhadores");
        String reference = started(ana);

        submit(reference, ana, "{\"answers\": {\"destino\": \"Lisboa\"}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reference").value(reference))
                .andExpect(jsonPath("$.step").value("Verificação financeira"))
                .andExpect(jsonPath("$.handledBy").value("Divisão Financeira"));
    }

    @Test
    void answersWithMistakesAreRefusedFieldByField() throws Exception {
        deploy("Todos os trabalhadores");
        String reference = started(ana);

        submit(reference, ana, "{\"answers\": {\"nome\": \"Outra Pessoa\"}}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.fields.destino").value("Preencha «Destino»."))
                .andExpect(jsonPath("$.fields.nome").value("Este campo não faz parte do pedido."));
    }

    @Test
    void aRequestSubmittedTwiceIsRefused() throws Exception {
        deploy("Todos os trabalhadores");
        String reference = started(ana);
        submit(reference, ana, "{\"answers\": {\"destino\": \"Lisboa\"}}");

        submit(reference, ana, "{\"answers\": {\"destino\": \"Lisboa\"}}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("O pedido " + reference + " já foi submetido."));
    }

    @Test
    void someoneElsesRequestIsNotFound() throws Exception {
        deploy("Todos os trabalhadores");
        String reference = started(ana);

        submit(reference, carla, "{\"answers\": {\"destino\": \"Lisboa\"}}").andExpect(status().isNotFound());
    }

    private ResultActions start(Person person) throws Exception {
        return mvc.perform(post("/api/engine/procedures")
                .with(signedInAs(person.id()))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"workflow\": \"" + draft + "\"}"));
    }

    private String started(Person person) throws Exception {
        String body = start(person)
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(body, "$.reference");
    }

    private ResultActions submit(String reference, Person person, String json) throws Exception {
        return mvc.perform(post("/api/engine/procedures/{reference}/submission", reference)
                .with(signedInAs(person.id()))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private void deploy(String requestedBy) {
        StepSpecification request = new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef("submission", "0.1.0"),
                "Pedido",
                requestedBy,
                null,
                List.of(),
                List.of(),
                List.of(new FieldSpecification("destino", "Destino", "short-text", true, List.of())));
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
        deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION, "Ajudas de custo", steps, Flows.asTheDesigner(steps)),
                new Publication(sofia.id(), draft, 1));
    }
}
