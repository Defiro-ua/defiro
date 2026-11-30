package io.github.defiro.acceptance.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.datatable.DataTable;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.github.defiro.FakeEntraId;
import io.github.defiro.FakeEntraId.Account;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.engine.internal.Flows;
import io.github.defiro.engine.internal.ProcedureSeed;
import io.github.defiro.engine.internal.ProcedureSeed.Submitted;
import io.github.defiro.engine.internal.RequestData.Requester;
import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The requests the review stories (UC17, UC18, UC19) start from. Until UC13 (Dinis) exists there is
 * no request form, so a request is put in the database by {@link ProcedureSeed}, on a workflow
 * deployed straight to the Engine, as the Designer does when it publishes one. Each scenario gets a
 * new instance, so the fields hold that scenario's workflows, request and files.
 */
public class RequestSteps {

    // The plugins of the built-in steps (registry), at the version the Designer publishes.
    private static final String PLUGIN_VERSION = "0.1.0";

    private static final String DATE = "date";
    private static final String DATE_TIME = "date-time";

    // The form of «Ajudas de custo» (UC04), with the prototype's field ids and choices
    // (apps/web/src/pages/RequestFormPage.tsx). The dates of the certificate are two dates, «Início
    // do certificado» and «Fim do certificado» (Pedro, 2026-11-28).
    static final List<FieldSpecification> FORM = List.of(
            new FieldSpecification(
                    "motivo",
                    "Motivo",
                    FieldSpecification.SINGLE_CHOICE,
                    true,
                    List.of("Formação", "Reunião", "Serviço externo")),
            new FieldSpecification("destino", "Destino", "short-text", true, List.of()),
            new FieldSpecification("desc", "Descrição", "long-text", false, List.of()),
            new FieldSpecification("partida", "Partida", DATE_TIME, true, List.of()),
            new FieldSpecification("regresso", "Regresso", DATE_TIME, true, List.of()),
            new FieldSpecification("certIni", "Início do certificado", DATE, true, List.of()),
            new FieldSpecification("certFim", "Fim do certificado", DATE, true, List.of()),
            new FieldSpecification(
                    "transporte",
                    "Transporte",
                    FieldSpecification.SINGLE_CHOICE,
                    true,
                    List.of("Viatura própria", "Transportes públicos", "Viatura de serviço")),
            new FieldSpecification("nif", "NIF", "short-text", true, List.of()),
            new FieldSpecification("iban", "IBAN", "short-text", true, List.of()));

    // As the scenarios write them, as the screen shows them
    private static final DateTimeFormatter SHOWN_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter SHOWN_DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final FakeEntraId entraId = FakeEntraId.instance();
    private final Map<String, Deployed> workflows = new HashMap<>();
    private final Map<String, byte[]> attached = new LinkedHashMap<>();
    private final Map<String, UUID> fileIds = new HashMap<>();
    private Submitted request;
    private String requester;
    private String reference;
    private String waitingAt;
    // Why the Engine refused the last resubmission, or null
    private String refusal;
    private Map<String, Object> answers;
    private StepSpecification firstReview;

    @Autowired
    Deployment deployment;

    @Autowired
    ProcedureSeed seed;

    record Deployed(UUID draft, int version, WorkflowSpecification specification) {}

    @Given("the workflow {string} has the path")
    public void theWorkflowHasThePath(String name, DataTable path) {
        List<Map<String, String>> rows = path.asMaps();
        List<StepSpecification> steps = new ArrayList<>();
        for (int k = 0; k < rows.size(); k++) {
            steps.add(new StepSpecification(
                    UUID.randomUUID().toString(),
                    new PluginRef(plugin(k, rows.size()), PLUGIN_VERSION),
                    rows.get(k).get("step"),
                    rows.get(k).get("handled by"),
                    null,
                    reasons(rows.get(k).get("reasons to return")),
                    reasons(rows.get(k).get("reasons to reject")),
                    k == 0 ? FORM : List.of()));
        }
        WorkflowSpecification specification = new WorkflowSpecification(
                WorkflowSpecification.SCHEMA_VERSION, name, steps, Flows.asTheDesigner(steps));
        UUID draft = UUID.randomUUID();
        // Published by the Workflow Manager of the mockup.
        String publishedBy = FakeEntraId.idOf("Sofia Almeida");
        int version = deployment.deploy(specification, new Publication(publishedBy, draft, 1));
        workflows.put(name, new Deployed(draft, version, specification));
    }

    @Given("{person} submitted the request {string} for {string} with")
    public void submittedTheRequest(String person, String reference, String workflow, DataTable answers) {
        submitted(person, reference, workflow, answers.asMaps());
    }

    /** The request, submitted with these answers: each row is a «field» and its «answer». */
    void submitted(String person, String reference, String workflow, List<Map<String, String>> answers) {
        submitted(person, reference, workflow, answers, Map.of());
    }

    /**
     * The request, submitted with these answers and, by their field ids, the answers the form of
     * UC04 does not have yet (UC15's expenses and certificate).
     */
    Submitted submitted(
            String person,
            String reference,
            String workflow,
            List<Map<String, String>> answers,
            Map<String, Object> more) {
        Deployed deployed = workflows.get(workflow);
        assertThat(deployed).as("the workflow " + workflow).isNotNull();
        List<StepSpecification> steps = deployed.specification().steps();
        Account account = entraId.account(person);
        this.answers = new LinkedHashMap<>();
        answers.forEach(row -> this.answers.put(field(row.get("field")), stored(row.get("field"), row.get("answer"))));
        this.answers.putAll(more);
        firstReview = steps.get(1);
        request = seed.submit(
                reference,
                deployed.draft(),
                deployed.version(),
                firstReview,
                UUID.fromString(account.id()),
                requesterOf(account),
                this.answers);
        requester = person;
        this.reference = reference;
        waitingAt = firstReview.name();
        return request;
    }

    @Given(
            "{person} corrected {string} to {string} and attached {string}, resubmitting the request {string} as version {int}")
    public void correctedAndResubmitted(
            String person, String field, String answer, String filename, String reference, int version) {
        assertThat(request).as("a submitted request").isNotNull();
        assertThat(answers).as("the answers of the request").containsKey(field(field));
        answers.put(field(field), stored(field, answer));
        byte[] content = contentOf(filename);
        ProcedureSeed.Resubmitted resubmitted = seed.resubmit(
                request, requesterOf(entraId.account(person)), answers, Map.of(filename, content), firstReview);
        assertThat(resubmitted.version()).isEqualTo(version);
        request = resubmitted.request();
        waitingAt = firstReview.name();
        fileIds.put(filename, resubmitted.newFiles().getFirst());
        attached.put(filename, content);
    }

    /**
     * As UC20 will: the stand-in resubmits the request, or the Engine refuses it with the text the
     * requester is shown.
     */
    @When("{person} corrects {string} to {string} and resubmits the request {string}")
    public void correctsAndResubmits(String person, String field, String answer, String reference) {
        Map<String, Object> corrected = new HashMap<>(answers);
        corrected.put(field(field), stored(field, answer));
        try {
            request = seed.resubmit(request, requesterOf(entraId.account(person)), corrected, Map.of(), firstReview)
                    .request();
            answers.putAll(corrected);
            refusal = null;
        } catch (RuntimeException refused) {
            refusal = refused.getMessage();
        }
    }

    @Then("the Engine refuses it, telling her «{}»")
    public void theEngineRefusesIt(String text) {
        assertThat(refusal).as("the Engine's refusal").isEqualTo(text);
    }

    // The candidates are chosen when a task is created, so this changes the tasks opened from now on
    @Given("nobody in Entra ID belongs to {string} any more")
    public void nobodyBelongsTo(String group) {
        entraId.empty(group);
    }

    @Given("{person} corrected {string} to {string} and attached {string}, resubmitting it as version {int}")
    public void correctedAndResubmittedIt(String person, String field, String answer, String filename, int version) {
        correctedAndResubmitted(person, field, answer, filename, reference, version);
    }

    @Given("with the files {string} and {string}")
    public void withTheFiles(String file, String otherFile) {
        attach(file);
        attach(otherFile);
    }

    /** The names of the steps of a deployed workflow, in the order of its path. */
    List<String> path(String workflow) {
        Deployed deployed = workflows.get(workflow);
        assertThat(deployed).as("the workflow " + workflow).isNotNull();
        return deployed.specification().steps().stream()
                .map(StepSpecification::name)
                .toList();
    }

    /** The reference of the submitted request. */
    String reference() {
        return reference;
    }

    /** Who submitted the request. */
    String requester() {
        return requester;
    }

    /** The step the submitted request waits at, and its task. */
    String waitingAt() {
        return waitingAt;
    }

    UUID task() {
        return request.task();
    }

    /** The id the Engine gave a file of the request when it was attached. */
    UUID fileId(String filename) {
        attached(filename);
        return fileIds.get(filename);
    }

    /** The bytes a file of the request was attached with. */
    byte[] attached(String filename) {
        byte[] content = attached.get(filename);
        assertThat(content).as("the file " + filename + " was attached").isNotNull();
        return content;
    }

    private void attach(String filename) {
        assertThat(request).as("a submitted request").isNotNull();
        byte[] content = contentOf(filename);
        fileIds.put(filename, seed.attach(request, filename, content));
        attached.put(filename, content);
    }

    // Stands for the file's bytes: the tests only check they come back the same.
    private static byte[] contentOf(String filename) {
        return ("Conteúdo de " + filename).getBytes(StandardCharsets.UTF_8);
    }

    private static Requester requesterOf(Account account) {
        return new Requester(account.name(), account.jobTitle(), account.unit(), account.manager());
    }

    // «One reason; another», as the history shows them (UC18); UC17 and UC19 need none
    static List<String> reasons(String cell) {
        return cell == null || cell.isBlank() ? List.of() : List.of(cell.split("; "));
    }

    // As the Designer publishes a path: the request, then reviews, and the final validation last,
    // which is closed (UC22), never approved.
    private static String plugin(int step, int steps) {
        if (step == 0) {
            return "submission";
        }
        return step == steps - 1 ? "final-validation" : "review";
    }

    /** The key of a field of the request, by its label; «Unidade orgânica» is Entra ID's unit. */
    static String fieldOf(String label) {
        return "Unidade orgânica".equals(label) ? "unit" : field(label);
    }

    private static String field(String label) {
        return question(label).id();
    }

    private static FieldSpecification question(String label) {
        return FORM.stream()
                .filter(question -> question.label().equals(label))
                .findFirst()
                .orElseThrow(() -> new AssertionError("The form has no question «" + label + "»"));
    }

    /** An answer as the Engine keeps it (UC13): dates and times as ISO 8601. */
    static Object stored(String label, String shown) {
        return switch (question(label).type()) {
            case DATE -> LocalDate.parse(shown, SHOWN_DATE).toString();
            case DATE_TIME -> LocalDateTime.parse(shown, SHOWN_DATE_TIME).toString();
            default -> shown;
        };
    }

    /** An answer as the Engine gives it, as the screen shows it. */
    static String shown(String label, String stored) {
        if (stored == null) {
            return null;
        }
        return switch (question(label).type()) {
            case DATE -> LocalDate.parse(stored).format(SHOWN_DATE);
            case DATE_TIME -> LocalDateTime.parse(stored).format(SHOWN_DATE_TIME);
            default -> stored;
        };
    }
}
