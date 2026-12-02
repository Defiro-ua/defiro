package io.github.defiro.engine.internal;

import static io.github.defiro.TestTokens.TRUSTED_KEY;
import static io.github.defiro.TestTokens.bearer;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.defiro.TestTokens;
import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@Import({TestcontainersConfiguration.class, TestTokens.TrustedIssuer.class})
@SpringBootTest
@AutoConfigureMockMvc
class NewRequestControllerIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    Deployment deployment;

    final String ana = UUID.randomUUID().toString();
    final UUID draft = UUID.randomUUID();

    NewRequestControllerIT() {
        // Someone in the unit of the first review step, so a submitted request has someone to review it
        Staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira");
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

        mvc.perform(get("/api/engine/workflows").header(HttpHeaders.AUTHORIZATION, tokenOf(ana)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.workflow == '" + draft + "')].name").value("Ajudas de custo"))
                .andExpect(jsonPath("$[?(@.workflow == '" + draft + "')].path[*]")
                        .value(contains("Pedido", "Verificação financeira")));
    }

    @Test
    void novoPedidoDoesNotListAWorkflowThePersonMayNotStart() throws Exception {
        deploy("Divisão Financeira");

        mvc.perform(get("/api/engine/workflows").header(HttpHeaders.AUTHORIZATION, tokenOf(ana)))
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

        mvc.perform(get("/api/engine/procedures/{reference}/form", reference)
                        .header(HttpHeaders.AUTHORIZATION, tokenOf(ana)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workflow").value("Ajudas de custo"))
                .andExpect(jsonPath("$.requester.manager").value("Rui Matos"))
                .andExpect(jsonPath("$.fields[0].id").value("destino"))
                .andExpect(jsonPath("$.fields[0].type").value("short-text"))
                .andExpect(jsonPath("$.fields[0].required").value(true));
        mvc.perform(get("/api/engine/procedures/{reference}/form", reference)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                tokenOf(UUID.randomUUID().toString())))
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

        submit(reference, UUID.randomUUID().toString(), "{\"answers\": {\"destino\": \"Lisboa\"}}")
                .andExpect(status().isNotFound());
    }

    private ResultActions start(String person) throws Exception {
        return mvc.perform(post("/api/engine/procedures")
                .header(HttpHeaders.AUTHORIZATION, tokenOf(person))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"workflow\": \"" + draft + "\"}"));
    }

    private String started(String person) throws Exception {
        String body = start(person)
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(body, "$.reference");
    }

    private ResultActions submit(String reference, String person, String json) throws Exception {
        return mvc.perform(post("/api/engine/procedures/{reference}/submission", reference)
                .header(HttpHeaders.AUTHORIZATION, tokenOf(person))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    // Ana Ferreira's token, as Entra ID gives it, for the person with this id
    private static String tokenOf(String person) {
        return bearer(
                TRUSTED_KEY,
                claims -> claims.subject(person)
                        .claim("name", "Ana Ferreira")
                        .claim("jobTitle", "Técnica Superior")
                        .claim("department", "Divisão de Obras Municipais")
                        .claim("manager", "Rui Matos"));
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
                new Publication("sofia", draft, 1));
    }
}
