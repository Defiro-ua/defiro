package io.github.defiro.engine.internal;

import static io.github.defiro.TestTokens.TRUSTED_KEY;
import static io.github.defiro.TestTokens.bearer;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.defiro.TestTokens;
import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.identity.Person;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@Import({TestcontainersConfiguration.class, TestTokens.TrustedIssuer.class})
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

    final String anaId = UUID.randomUUID().toString();
    // Ana as her token says she is
    final Person ana = new Person(
            anaId, "Ana Ferreira", "Técnica Superior", "Divisão de Obras Municipais", "Rui Matos", List.of());
    final Person carla = Staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira");
    String reference;

    @BeforeEach
    void carlaReturnedTheRequestAnaSubmitted() {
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
                new Publication("sofia", draft, 1));
        reference = newRequests.start(draft, ana).orElseThrow().reference();
        newRequests.submit(reference, Map.of("destino", "Lisbo"), ana);
        UUID task = tasks.openOf(procedures.find(reference).orElseThrow().id())
                .getFirst()
                .id();
        decisions.take(task, carla);
        decisions.sendBack(task, List.of("Preenchido incorretamente"), "Corrija o destino.", carla);
    }

    @Test
    void theInboxListsTheRequestsThatCameBack() throws Exception {
        mvc.perform(get("/api/engine/returned").header(HttpHeaders.AUTHORIZATION, tokenOf(anaId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.reference == '" + reference + "')].by")
                        .value("Carla Dias, Técnica da Divisão Financeira"))
                .andExpect(jsonPath("$[?(@.reference == '" + reference + "')].reasons[0]")
                        .value("Preenchido incorretamente"));
    }

    @Test
    void theCorrectionHasTheLastAnswersAndWhyItCameBack() throws Exception {
        mvc.perform(get("/api/engine/procedures/{reference}/correction", reference)
                        .header(HttpHeaders.AUTHORIZATION, tokenOf(anaId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.answers.destino").value("Lisbo"))
                .andExpect(jsonPath("$.fields[0].id").value("destino"))
                .andExpect(jsonPath("$.returned.message").value("Corrija o destino."));
        mvc.perform(get("/api/engine/procedures/{reference}/correction", reference)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                tokenOf(UUID.randomUUID().toString())))
                .andExpect(status().isNotFound());
    }

    @Test
    void resubmittingTellsTheVersionAndWhereItWent() throws Exception {
        resubmit("{\"answers\": {\"destino\": \"Lisboa\"}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.step").value("Verificação financeira"))
                .andExpect(jsonPath("$.handledBy").value("Divisão Financeira"));
        mvc.perform(get("/api/engine/returned").header(HttpHeaders.AUTHORIZATION, tokenOf(anaId)))
                .andExpect(jsonPath("$[?(@.reference == '" + reference + "')]", hasSize(0)));
    }

    @Test
    void aCorrectionWithAMistakeIsRefusedFieldByField() throws Exception {
        resubmit("{\"answers\": {}}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.fields.destino").value("Preencha «Destino»."));
    }

    @Test
    void aRequestResubmittedAlreadyIsAConflict() throws Exception {
        resubmit("{\"answers\": {\"destino\": \"Lisboa\"}}").andExpect(status().isOk());

        resubmit("{\"answers\": {\"destino\": \"Porto\"}}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("O pedido " + reference + " não está à espera de correção."));
    }

    private ResultActions resubmit(String json) throws Exception {
        return mvc.perform(post("/api/engine/procedures/{reference}/resubmission", reference)
                .header(HttpHeaders.AUTHORIZATION, tokenOf(anaId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    // Ana's token, as Entra ID gives it, for the person with this id
    private static String tokenOf(String person) {
        return bearer(
                TRUSTED_KEY,
                claims -> claims.subject(person)
                        .claim("name", "Ana Ferreira")
                        .claim("jobTitle", "Técnica Superior")
                        .claim("department", "Divisão de Obras Municipais")
                        .claim("manager", "Rui Matos"));
    }
}
