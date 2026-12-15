package io.github.defiro.acceptance.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.datatable.DataTable;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.github.defiro.acceptance.Organization;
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
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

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
    private static final String FILES = "files";
    private static final String NIF = "nif";
    private static final String IBAN = "iban";

    // The form of «Ajudas de custo» (UC04), with the prototype's field ids and choices
    // (apps/web/src/pages/RequestFormPage.tsx), on its screens: with «Rever e submeter», 8 steps. The
    // dates of the certificate are two, «Início do certificado» and «Fim do certificado» (Pedro,
    // 2026-11-28), and the receipts of the expenses are files (UC15).
    static final List<FieldSpecification> FORM = List.of(
            on("Os seus dados", NIF, "NIF", NIF, true),
            on("Os seus dados", IBAN, "IBAN", IBAN, true),
            choice("Deslocação", "motivo", "Motivo", "Formação", "Reunião", "Serviço externo"),
            on("Deslocação", "destino", "Destino", "short-text", true),
            on("Deslocação", "desc", "Descrição", "long-text", false),
            on("Datas", "partida", "Partida", DATE_TIME, true),
            endOf("partida", "Datas", "regresso", "Regresso", DATE_TIME),
            on("Certificado de presença", "certIni", "Início do certificado", DATE, true),
            endOf("certIni", "Certificado de presença", "certFim", "Fim do certificado", DATE),
            on("Certificado de presença", "certificado", "Certificado de presença", FILES, true),
            choice(
                    "Transporte",
                    "transporte",
                    "Transporte",
                    "Viatura própria",
                    "Transportes públicos",
                    "Viatura de serviço"),
            on("Despesas", "despesas", "Comprovativos de despesas", FILES, false),
            on("Outros documentos", "outros", "Outros documentos", FILES, false));

    private static FieldSpecification on(String screen, String id, String label, String type, boolean required) {
        return new FieldSpecification(id, label, type, required, List.of(), screen, null);
    }

    private static FieldSpecification choice(String screen, String id, String label, String... options) {
        return new FieldSpecification(
                id, label, FieldSpecification.SINGLE_CHOICE, true, List.of(options), screen, null);
    }

    /** The end of the period that starts at that question: it cannot be before it. */
    private static FieldSpecification endOf(String start, String screen, String id, String label, String type) {
        return new FieldSpecification(id, label, type, true, List.of(), screen, start);
    }

    // As the scenarios write them, as the screen shows them
    private static final DateTimeFormatter SHOWN_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter SHOWN_DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final Map<String, Deployed> workflows = new HashMap<>();
    private final People people = new People();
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

    @Autowired
    Organization organization;

    @Autowired
    JdbcClient jdbc;

    record Deployed(UUID draft, int version, WorkflowSpecification specification) {}

    /** The workflow as a scenario deployed it, with the given name. */
    Deployed deployed(String workflow) {
        Deployed deployed = workflows.get(workflow);
        assertThat(deployed).as("the workflow " + workflow).isNotNull();
        return deployed;
    }

    @Given("the workflow {string} has the path")
    public void theWorkflowHasThePath(String name, DataTable path) {
        deploy(name, path.asMaps());
    }

    /** The workflow, with a step for each row: its «step» and who it is «handled by». */
    void deploy(String name, List<Map<String, String>> rows) {
        deploy(name, null, rows);
    }

    void deploy(String name, String code, List<Map<String, String>> rows) {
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
                    k == 0 ? FORM : List.of(),
                    "yes".equals(rows.get(k).get("sees the NIF and the IBAN in full"))));
        }
        WorkflowSpecification specification = new WorkflowSpecification(
                WorkflowSpecification.SCHEMA_VERSION, name, code, steps, Flows.asTheDesigner(steps));
        UUID draft = UUID.randomUUID();
        int version = deployment.deploy(specification, new Publication(publisher(), draft, 1));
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
        this.answers = new LinkedHashMap<>();
        answers.forEach(row -> this.answers.put(field(row.get("field")), stored(row.get("field"), row.get("answer"))));
        this.answers.putAll(more);
        firstReview = steps.get(1);
        request = seed.submit(
                reference,
                deployed.draft(),
                deployed.version(),
                firstReview,
                organization.id(person),
                requesterOf(person),
                this.answers);
        requester = person;
        this.reference = reference;
        waitingAt = firstReview.name();
        return request;
    }

    /**
     * The requester sends the corrected request again, as UC20's screen does, and the Engine takes
     * it or refuses it with the text the requester is shown. A correction that sends it again is
     * UC20's own step (CorrectSteps).
     */
    @When("{person} corrects {string} to {string} and resubmits the request {string}")
    public void correctsAndResubmits(String person, String field, String answer, String reference) {
        Map<String, Object> corrected = new HashMap<>(answers);
        corrected.put(field(field), stored(field, answer));
        Response resubmitted = people.of(person)
                .request()
                .contentType(ContentType.JSON)
                .body(Map.of("expectedVersion", seed.version(request), "answers", corrected))
                .post("/api/engine/procedures/" + reference + "/resubmission");
        assertThat(resubmitted.statusCode()).as(person + " resubmits").isIn(200, 409);
        refusal = resubmitted.statusCode() == 409 ? resubmitted.jsonPath().getString("detail") : null;
    }

    @Then("the Engine refuses it, telling her «{}»")
    public void theEngineRefusesIt(String text) {
        assertThat(refusal).as("the Engine's refusal").isEqualTo(text);
    }

    // The candidates are chosen when a task is created, so this changes the tasks opened from now on
    @Given("nobody in the organization belongs to {string} any more")
    public void nobodyBelongsTo(String group) {
        jdbc.sql(
                        "delete from identity.group_member where group_id = (select id from identity.app_group where name = :group)")
                .param("group", group)
                .update();
    }

    /**
     * The requester corrects some answers and adds some files, and the request goes back to its
     * first review step as the given version, as UC20 does but without its checks: the seeded
     * request has no answers for the form's files questions (ProcedureSeed#resubmit).
     *
     * @param corrections the label of each corrected question, and its answer as the screen shows it
     */
    public void resubmit(String person, Map<String, String> corrections, List<String> newFiles, int version) {
        assertThat(request).as("a submitted request").isNotNull();
        corrections.forEach((label, answer) -> {
            assertThat(answers).as("the answers of the request").containsKey(field(label));
            answers.put(field(label), stored(label, answer));
        });
        Map<String, byte[]> added = new LinkedHashMap<>();
        newFiles.forEach(filename -> added.put(filename, SampleFiles.named(filename)));
        ProcedureSeed.Resubmitted resubmitted =
                seed.resubmit(request, requesterOf(person), answers, added, firstReview);
        assertThat(resubmitted.version()).isEqualTo(version);
        request = resubmitted.request();
        waitingAt = firstReview.name();
    }

    /** UC22 (Bernardo) stand-in: the reviewer who took the last step's task closes the procedure. */
    void closed(String person, String reference) {
        Requester as = requesterOf(person);
        seed.close(reference, organization.id(person), as.name(), as.jobTitle());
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

    /**
     * A reviewer of the submitted request: the requester gets its state, not its path or its history
     * (UC25), so the steps that read those read them as this candidate of its first review step.
     */
    String reviewer() {
        return reviewerOf(reference);
    }

    /** A candidate of the first review step of the request with this reference, by name. */
    String reviewerOf(String reference) {
        return jdbc.sql("""
                        select u.name from engine.task t
                        join engine.procedure p on p.id = t.procedure
                        join engine.task_candidate c on c.task = t.id
                        join identity.app_user u on u.id = c.person
                        where p.reference = :reference
                        order by t.created_at, u.name limit 1""").param("reference", reference).query(String.class).single();
    }

    /** The step the submitted request waits at, and its task. */
    String waitingAt() {
        return waitingAt;
    }

    /**
     * The task the request waits at now: a new one once it was sent again (UC20), or the task it was
     * submitted with while none is open, as when it was returned.
     */
    UUID task() {
        return seed.openTask(request).orElse(request.task());
    }

    /** The task open on the request now, if any: none while it is returned to its requester. */
    Optional<UUID> openTask() {
        return seed.openTask(request);
    }

    /** The request as the Engine keeps it, for the steps that change its copy of the workflow. */
    ProcedureSeed.Submitted submitted() {
        return request;
    }

    /** The id the Engine gave a file of the request, whichever version it came with. */
    UUID fileId(String filename) {
        assertThat(request).as("a submitted request").isNotNull();
        return seed.fileId(request, filename)
                .orElseThrow(() -> new AssertionError("The request has no file " + filename));
    }

    /** The bytes a file of the request was attached with: the sample file of that name, as UC20 attaches it. */
    byte[] attached(String filename) {
        fileId(filename);
        return SampleFiles.named(filename);
    }

    private void attach(String filename) {
        assertThat(request).as("a submitted request").isNotNull();
        seed.attach(request, filename, SampleFiles.named(filename));
    }

    // The Workflow Manager of the mockup publishes the workflows: registered if the scenario has not
    private UUID publisher() {
        String name = "Sofia Almeida";
        return jdbc.sql("select id from identity.app_user where name = :name")
                .param("name", name)
                .query(UUID.class)
                .optional()
                .orElseGet(() -> organization.people().register(name, Organization.email(name)));
    }

    // The requester as defiro knows them when they submit
    private Requester requesterOf(String person) {
        return jdbc.sql("""
                        select p.name, p.job_title, p.department, m.name as manager
                        from identity.app_user p
                        left join identity.app_user m on m.id = p.manager_id
                        where p.id = :person""")
                .param("person", organization.id(person))
                .query((row, number) -> new Requester(
                        row.getString("name"),
                        row.getString("job_title"),
                        row.getString("department"),
                        row.getString("manager")))
                .single();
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

    /** The key of a field of the request, by its label; «Unidade orgânica» is the requester's unit (UC01). */
    static String fieldOf(String label) {
        return "Unidade orgânica".equals(label) ? "unit" : field(label);
    }

    static String field(String label) {
        return question(label).id();
    }

    /** The title of the screen the question with this label is on. */
    static String screen(String label) {
        return question(label).screen();
    }

    private static FieldSpecification question(String label) {
        return FORM.stream()
                .filter(question -> question.label().equals(label))
                .findFirst()
                .orElseThrow(() -> new AssertionError("The form has no question «" + label + "»"));
    }

    /** Whether the form's field with this label takes a date, or a date and a time. */
    static boolean isADate(String label) {
        String type = question(label).type();
        return DATE.equals(type) || DATE_TIME.equals(type);
    }

    /**
     * An answer as the Engine keeps it (UC13): dates and times as ISO 8601, the NIF and the IBAN
     * without spaces, the IBAN in capitals.
     */
    static Object stored(String label, String shown) {
        return switch (question(label).type()) {
            case DATE -> LocalDate.parse(shown, SHOWN_DATE).toString();
            case DATE_TIME -> LocalDateTime.parse(shown, SHOWN_DATE_TIME).toString();
            case NIF -> shown.replaceAll("\\s", "");
            case IBAN -> shown.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
            default -> shown;
        };
    }

    /**
     * An answer as the Engine gives it, as the screen shows it: the NIF and the IBAN grouped, or with
     * the dots the Engine masked them with (#109).
     */
    static String shown(String label, String stored) {
        return stored == null ? null : shownAs(question(label).type(), stored);
    }

    static String shownAs(String type, String stored) {
        if (stored.contains("•")) {
            return stored;
        }
        return switch (type) {
            case DATE -> LocalDate.parse(stored).format(SHOWN_DATE);
            case DATE_TIME -> LocalDateTime.parse(stored).format(SHOWN_DATE_TIME);
            case NIF -> grouped(stored, 3);
            case IBAN -> grouped(stored, 4);
            default -> stored;
        };
    }

    // In groups of n characters, as the request form types them: 234 567 414
    private static String grouped(String value, int n) {
        return value.replaceAll("(.{" + n + "})(?=.)", "$1 ");
    }
}
