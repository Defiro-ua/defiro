package io.github.defiro.engine.internal;

import static io.github.defiro.TestPeople.signedInAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AttachmentControllerIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    Deployment deployment;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    Staff staff;

    Person ana;
    Person carla;
    Person sofia;
    final UUID draft = UUID.randomUUID();
    String reference;

    @BeforeEach
    void anaStartedARequest() throws Exception {
        staff.startWithNobody();
        ana = staff.join("Ana Ferreira", "Divisão de Obras Municipais", "Técnica Superior");
        // Someone in the unit of the first review step, so a submitted request has someone to review it
        carla = staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira");
        sofia = staff.join("Sofia Almeida", "Modernização Administrativa", "Gestora de workflows");
        deploy();
        String body = mvc.perform(post("/api/engine/procedures")
                        .with(signedInAs(ana.id()))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workflow\": \"" + draft + "\"}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        reference = JsonPath.read(body, "$.reference");
    }

    @Test
    void aFileIsAttachedInItsFieldAndTheFormListsIt() throws Exception {
        attach(ana, "certificado", "certificado_presenca.pdf", AttachmentsTest.PDF)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.field").value("certificado"))
                .andExpect(jsonPath("$.filename").value("certificado_presenca.pdf"))
                .andExpect(jsonPath("$.size").value(AttachmentsTest.PDF.length));

        form().andExpect(jsonPath("$.files", hasSize(1)))
                .andExpect(jsonPath("$.files[0].filename").value("certificado_presenca.pdf"));
    }

    @Test
    void aFileThatIsNotAPdfAJpgOrAPngIsRefused() throws Exception {
        attach(ana, "outros", "programa.docx", AttachmentsTest.DOCX)
                .andExpect(status().isUnprocessableContent())
                .andExpect(
                        jsonPath("$.detail").value("Não foi possível juntar «programa.docx»: não é PDF, JPG nem PNG."));
    }

    @Test
    void aFileGoesOnlyInAFieldThatTakesFiles() throws Exception {
        attach(ana, "destino", "bilhete.pdf", AttachmentsTest.PDF)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("«Destino» não leva ficheiros."));
        attach(ana, "fatura", "bilhete.pdf", AttachmentsTest.PDF)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Este campo não faz parte do pedido."));
    }

    @Test
    void aRemovedFileIsNoLongerInTheForm() throws Exception {
        String id = attached(ana, "outros", "bilhete_comboio.pdf");

        mvc.perform(delete("/api/engine/procedures/{reference}/files/{id}", reference, id)
                        .with(signedInAs(ana.id()))
                        .with(csrf()))
                .andExpect(status().isNoContent());

        form().andExpect(jsonPath("$.files", hasSize(0)));
        mvc.perform(delete("/api/engine/procedures/{reference}/files/{id}", reference, id)
                        .with(signedInAs(ana.id()))
                        .with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void nobodyElseAttachesOrRemovesFilesOfTheRequest() throws Exception {
        String id = attached(ana, "outros", "bilhete_comboio.pdf");

        // Carla did not start it
        attach(carla, "outros", "outro.pdf", AttachmentsTest.PDF).andExpect(status().isNotFound());
        mvc.perform(delete("/api/engine/procedures/{reference}/files/{id}", reference, id)
                        .with(signedInAs(carla.id()))
                        .with(csrf()))
                .andExpect(status().isNotFound());
        form().andExpect(jsonPath("$.files", hasSize(1)));
    }

    @Test
    void aSubmittedRequestKeepsItsFiles() throws Exception {
        String id = attached(ana, "certificado", "certificado_presenca.pdf");
        submit().andExpect(status().isOk());

        attach(ana, "outros", "bilhete.pdf", AttachmentsTest.PDF)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("O pedido " + reference + " já foi submetido."));
        mvc.perform(delete("/api/engine/procedures/{reference}/files/{id}", reference, id)
                        .with(signedInAs(ana.id()))
                        .with(csrf()))
                .andExpect(status().isConflict());
    }

    @Test
    void theFilesGoWithTheSubmittedRequestInTheirFields() throws Exception {
        String certificate = attached(ana, "certificado", "certificado_presenca.pdf");
        String ticket = attached(ana, "outros", "bilhete_comboio.pdf");

        submit().andExpect(status().isOk());

        mvc.perform(get("/api/engine/procedures/{reference}", reference).with(signedInAs(ana.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.files[*].filename")
                        .value(containsInAnyOrder("certificado_presenca.pdf", "bilhete_comboio.pdf")))
                .andExpect(jsonPath("$.files[*].version").value(everyItem(is(1))));
        assertThat(jdbc.sql("""
                                select answers -> 'certificado' ->> 0 from engine.request_data
                                where procedure = (select id from engine.procedure where reference = :reference)""")
                        .param("reference", reference)
                        .query(String.class)
                        .single())
                .isEqualTo(certificate);
        assertThat(ticket).isNotEqualTo(certificate);
    }

    @Test
    void aRequestWithoutItsCertificateIsNotSubmitted() throws Exception {
        attached(ana, "outros", "bilhete_comboio.pdf");

        submit().andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.fields.certificado").value("Junte um ficheiro em «Certificado de presença»."));
    }

    private ResultActions submit() throws Exception {
        return mvc.perform(post("/api/engine/procedures/{reference}/submission", reference)
                .with(signedInAs(ana.id()))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"answers\": {\"destino\": \"Lisboa\"}}"));
    }

    private ResultActions attach(Person person, String field, String filename, byte[] content) throws Exception {
        return mvc.perform(multipart("/api/engine/procedures/{reference}/files", reference)
                .file(new MockMultipartFile("file", filename, "application/octet-stream", content))
                .param("field", field)
                .with(signedInAs(person.id()))
                .with(csrf()));
    }

    private String attached(Person person, String field, String filename) throws Exception {
        String body = attach(person, field, filename, AttachmentsTest.PDF)
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private ResultActions form() throws Exception {
        return mvc.perform(get("/api/engine/procedures/{reference}/form", reference)
                        .with(signedInAs(ana.id())))
                .andExpect(status().isOk());
    }

    // «Ajudas de custo» with a certificate and other documents, as the prototype asks for them
    private void deploy() {
        StepSpecification request = new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef("submission", "0.1.0"),
                "Pedido",
                "Todos os trabalhadores",
                null,
                List.of(),
                List.of(),
                List.of(
                        new FieldSpecification("destino", "Destino", "short-text", true, List.of()),
                        new FieldSpecification("certificado", "Certificado de presença", "files", true, List.of()),
                        new FieldSpecification("outros", "Outros documentos", "files", false, List.of())));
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
