package io.github.defiro.designer.internal;

import static io.github.defiro.TestPeople.signedInAs;
import static io.github.defiro.designer.internal.WorkflowDraftTest.complete;
import static io.github.defiro.designer.internal.WorkflowDraftTest.withSteps;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.defiro.TestPeople;
import io.github.defiro.TestcontainersConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

// A workflow travels as a file: the published version goes out, and a file comes in as a new draft.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class DraftFilesIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    Drafts drafts;

    @Autowired
    JdbcClient jdbc;

    TestPeople people;
    UUID sofia;

    @BeforeEach
    void sofiaIsAWorkflowManager() {
        people = new TestPeople(jdbc);
        people.clear();
        sofia = people.register("Sofia Almeida", "sofia.almeida@cm.test");
        people.grant(sofia, "WORKFLOW_MANAGER");
    }

    @Test
    void theFileOfAWorkflowIsNamedAfterItAndItsVersion() throws Exception {
        UUID id = drafts.add(WorkflowDraftTest.named("Ajudas de custo – Ação Social", complete("Validação da chefia")))
                .id();
        mvc.perform(post("/api/designer/drafts/" + id + "/publish")
                        .with(signedInAs(sofia))
                        .with(csrf()))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/designer/drafts/" + id + "/specification").with(signedInAs(sofia)))
                .andExpect(status().isOk())
                .andExpect(header().string(
                                HttpHeaders.CONTENT_DISPOSITION,
                                "attachment; filename=\"ajudas-de-custo-acao-social-v1.json\""))
                .andExpect(jsonPath("$.schemaVersion").value(1))
                .andExpect(jsonPath("$.name").value("Ajudas de custo – Ação Social"))
                .andExpect(jsonPath("$.steps[0].fields[0].label").value("Material pedido"))
                .andExpect(jsonPath("$.steps[0].fields[0].type").value("short-text"))
                .andExpect(jsonPath("$.steps[1].fields").isEmpty())
                .andExpect(jsonPath("$.transitions").isNotEmpty());
    }

    @Test
    void aWorkflowNeverCreatedHasNoFile() throws Exception {
        UUID id = drafts.add(withSteps(complete("Validação da chefia"))).id();

        mvc.perform(get("/api/designer/drafts/" + id + "/specification").with(signedInAs(sofia)))
                .andExpect(status().isNotFound());
    }

    @Test
    void anOldFileLosesOnlyTheRequestDeadlineWhenLoaded() throws Exception {
        String file = """
                {"schemaVersion": 1, "name": "Ajudas de custo",
                 "steps": [{"id": "p", "plugin": {"name": "submission", "version": "0.1.0"}, "name": "Pedido",
                            "deadline": 7, "returnReasons": [], "rejectReasons": []},
                           {"id": "r", "plugin": {"name": "review", "version": "0.1.0"}, "name": "Revisão",
                            "deadline": 5, "returnReasons": [], "rejectReasons": []}]}""";

        mvc.perform(post("/api/designer/drafts/import")
                        .with(signedInAs(sofia))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(file))
                .andExpect(status().isCreated())
                .andExpect(header().string("Defiro-Request-Deadline-Removed", "true"))
                .andExpect(jsonPath("$.steps[0].deadline").isEmpty())
                .andExpect(jsonPath("$.steps[1].deadline").value(5));
        assertThat(drafts.all()).singleElement().satisfies(stored -> {
            assertThat(stored.draft().steps().getFirst().deadline()).isNull();
            assertThat(stored.draft().steps().getLast().deadline()).isEqualTo(5);
        });
    }

    @Test
    void aFileWithTheRequestMarkedLosesOnlyThatMarkWhenLoaded() throws Exception {
        String file = """
                {"schemaVersion": 1, "name": "Ajudas de custo",
                 "steps": [{"id": "p", "plugin": {"name": "submission", "version": "0.1.0"}, "name": "Pedido",
                            "returnReasons": [], "rejectReasons": [], "seesProtectedFields": true},
                           {"id": "f", "plugin": {"name": "review", "version": "0.1.0"}, "name": "Verificação financeira",
                            "deadline": 5, "returnReasons": [], "rejectReasons": [], "seesProtectedFields": true}]}""";

        mvc.perform(post("/api/designer/drafts/import")
                        .with(signedInAs(sofia))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(file))
                .andExpect(status().isCreated())
                .andExpect(header().string("Defiro-Request-Mark-Removed", "true"))
                .andExpect(header().doesNotExist("Defiro-Request-Deadline-Removed"))
                .andExpect(jsonPath("$.steps[0].seesProtectedFields").value(false))
                .andExpect(jsonPath("$.steps[1].seesProtectedFields").value(true));
        assertThat(drafts.all()).singleElement().satisfies(stored -> {
            assertThat(stored.draft().steps().getFirst().seesProtectedFields()).isFalse();
            assertThat(stored.draft().steps().getLast().seesProtectedFields()).isTrue();
        });
    }

    @Test
    void aFileStartsANewDraft() throws Exception {
        String file = """
                {"schemaVersion": 1, "name": "Horas extraordinárias", "transitions": [],
                 "steps": [{"id": "pedido", "plugin": {"name": "submission", "version": "0.1.0"}, "name": "Pedido",
                            "handledBy": "Todos os trabalhadores", "deadline": null,
                            "returnReasons": [], "rejectReasons": [],
                            "fields": [{"id": "q1", "label": "Transporte", "type": "single-choice", "required": true,
                                        "options": ["Carro próprio", "Comboio"]}]}]}""";

        mvc.perform(post("/api/designer/drafts/import")
                        .with(signedInAs(sofia))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(file))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Defiro-Request-Deadline-Removed"))
                .andExpect(header().doesNotExist("Defiro-Request-Mark-Removed"))
                .andExpect(jsonPath("$.name").value("Horas extraordinárias"))
                .andExpect(jsonPath("$.steps[0].name").value("Pedido"))
                .andExpect(jsonPath("$.steps[0].fields[0].label").value("Transporte"))
                .andExpect(jsonPath("$.steps[0].fields[0].options[1]").value("Comboio"))
                .andExpect(jsonPath("$.steps[0].seesProtectedFields").value(false))
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.publishedVersion").doesNotExist());
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "olá                                                   | O ficheiro não é um workflow da defiro.",
                "{\"title\": \"Lista de compras\"}                     | O ficheiro não é um workflow da defiro.",
                "{\"schemaVersion\": 7, \"name\": \"X\", \"steps\": [{}]} | O ficheiro é de uma versão do formato que esta defiro não conhece (7).",
                "{\"schemaVersion\": 1, \"name\": \"X\", \"steps\": []}  | O ficheiro não tem passos."
            })
    void aFileThatIsNotAWorkflowIsRefused(String file, String message) throws Exception {
        mvc.perform(post("/api/designer/drafts/import")
                        .with(signedInAs(sofia))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(file))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(message));
    }
}
