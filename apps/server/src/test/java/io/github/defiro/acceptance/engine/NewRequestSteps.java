package io.github.defiro.acceptance.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.datatable.DataTable;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.github.defiro.FakeEntraId;
import io.github.defiro.FakeEntraId.Account;
import io.github.defiro.acceptance.AccessSteps;
import io.github.defiro.acceptance.SettableClock;
import io.github.defiro.acceptance.designer.AssignGroupsSteps;
import io.github.defiro.acceptance.designer.CreateWorkflowSteps;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** UC13: a requester starts a request and submits it. */
public class NewRequestSteps {

    private static final String PROCEDURES = "/api/engine/procedures";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    // The «Requerente» part of the request, which comes from the profile, by its label on the form
    private static final Map<String, String> PROFILE =
            Map.of("Nome", "name", "Cargo", "jobTitle", "Unidade orgânica", "unit", "Chefia direta", "manager");

    private final People people = new People();
    private final FakeEntraId entraId = FakeEntraId.instance();
    // The workflows' codes, as the scenarios give them
    private final Map<String, String> codes = new HashMap<>();

    @Autowired
    RequestSteps requests;

    @Autowired
    CreateWorkflowSteps designer;

    @Autowired
    AssignGroupsSteps groups;

    @Autowired
    AccessSteps access;

    @Autowired
    SettableClock clock;

    @Autowired
    JdbcClient jdbc;

    private String requester;
    private String reference;
    private Response started;
    private Response submitted;
    private Response offered;
    // The workflows the Designer created in this scenario, by name
    private final Map<String, UUID> created = new HashMap<>();

    // Each scenario counts its requests from its own Given, so none of another scenario is left
    @Before("@UC13 or @UC15")
    public void noRequestsYet() {
        jdbc.sql("truncate engine.procedure, engine.file_content, engine.reference_counter cascade")
                .update();
    }

    @After
    public void backToTheRealTime() {
        clock.reset();
    }

    // TEMPORARY, for UC01 (Daniel): defiro knows the people of the fake Entra ID until it keeps them
    @Given("defiro knows these people")
    public void defiroKnowsThesePeople(DataTable table) {
        entraId.directory(table.asMaps().stream()
                .map(row -> new Account(
                        row.get("name"),
                        row.get("unit"),
                        row.get("job title"),
                        row.get("manager"),
                        null,
                        Arrays.stream(row.get("groups").split(","))
                                .map(String::strip)
                                .toList()))
                .toList());
    }

    // TEMPORARY, for UC03 (Duarte): until the Designer asks for the code, the Engine takes it from
    // the initials of the workflow's name, so «Ajudas de custo» is AC
    @Given("the workflow {string}, with the code {string}, has the path")
    public void theWorkflowWithTheCodeHasThePath(String workflow, String code, DataTable path) {
        requests.theWorkflowHasThePath(workflow, path);
        codes.put(workflow, code);
    }

    @Given("the workflow {string} can only be requested by {string}")
    public void canOnlyBeRequestedBy(String workflow, String requestedBy) {
        requests.deploy(
                workflow,
                List.of(
                        Map.of("step", "Pedido", "handled by", requestedBy),
                        Map.of("step", "Verificação financeira", "handled by", "Divisão Financeira")));
    }

    @Given("{int} requests for {string} were started in {int}")
    public void requestsWereStartedIn(int count, String workflow, int year) {
        counted(codes.get(workflow), year, count);
    }

    @Given("the last request for {string} started in {int} was {string}")
    public void theLastRequestWas(String workflow, int year, String reference) {
        counted(codes.get(workflow), year, numberOf(reference));
    }

    @Given("{person} started the request {string} and left it without submitting")
    public void startedTheRequestAndLeftIt(String person, String reference) {
        String code = reference.substring(0, reference.indexOf('-'));
        int year = Integer.parseInt(reference.split("-")[1]);
        counted(code, year, numberOf(reference) - 1);
        clock.setDay(LocalDate.of(year, 1, 2));
        startsARequestFor(person, workflowWithTheCode(code));
        assertThat(this.reference).isEqualTo(reference);
    }

    // UC05's scenario: Sofia Almeida creates the workflow she is designing
    @Given("{string} was created for {string} only")
    public void wasCreatedForOnly(String workflow, String requestedBy) {
        groups.theRequestCanBeMadeBy(requestedBy);
        designer.wasCreated(workflow);
        created.put(workflow, UUID.fromString(designer.draftId()));
    }

    @When("{person} opens «Novo pedido»")
    public void opensNovoPedido(String person) {
        requester = person;
        offered = people.of(person).request().get("/api/engine/workflows");
        access.answered(offered);
    }

    @When("{person}, who is not in {string}, opens «Novo pedido»")
    public void whoIsNotInOpensNovoPedido(String person, String unit) {
        // UC05's feature lists no people: they work where Ana Ferreira does in UC13's, in no group
        String elsewhere = "Divisão de Obras Municipais";
        assertThat(elsewhere).isNotEqualTo(unit);
        entraId.save(new Account(person, elsewhere, "Técnica Superior", "Rui Matos", null));
        opensNovoPedido(person);
    }

    @Then("(s)he sees {string}")
    public void sees(String workflow) {
        assertThat(namesOffered(workflow)).as("«Novo pedido»").containsExactly(workflow);
    }

    @Then("(s)he does not see {string}")
    public void doesNotSee(String workflow) {
        assertThat(namesOffered(workflow)).as("«Novo pedido»").isEmpty();
    }

    @When("{person} starts a request for {string}")
    public void startsARequestFor(String person, String workflow) {
        requester = person;
        started = people.of(person)
                .request()
                .contentType(ContentType.JSON)
                .body(Map.of("workflow", requests.deployed(workflow).draft()))
                .post(PROCEDURES);
        access.answered(started);
        reference = started.statusCode() == 201 ? started.jsonPath().getString("reference") : null;
    }

    @When("{person} starts a request for {string} on {word}")
    public void startsARequestOn(String person, String workflow, String day) {
        clock.setDay(LocalDate.parse(day, DAY));
        startsARequestFor(person, workflow);
    }

    @When("{person} submits a request for {string}")
    public void submitsARequestFor(String person, String workflow) {
        submits(person, workflow, example(), Map.of());
    }

    @When("{person} submits a request for {string} with {string} {string}")
    public void submitsARequestWith(String person, String workflow, String label, String answer) {
        Map<String, String> answers = example();
        Map<String, String> profile = new HashMap<>();
        if (PROFILE.containsKey(label)) {
            profile.put(PROFILE.get(label), answer);
        } else {
            answers.put(label, answer);
        }
        submits(person, workflow, answers, profile);
    }

    // The form checks each answer as it is given; the Engine checks them all again at the submission,
    // with the same messages, so the answer is given here as a submission with it
    @When("{person} gives the {word} {string}")
    public void givesThe(String person, String label, String answer) {
        gives(person, Map.of(label, answer));
    }

    @When("{person} gives {string} {string}")
    public void gives(String person, String label, String answer) {
        gives(person, Map.of(label, answer));
    }

    @When("{person} gives {string} {string} and {string} {string}")
    public void gives(String person, String label, String answer, String label2, String answer2) {
        gives(person, Map.of(label, answer, label2, answer2));
    }

    @Then("(s)he is told next to {string}: {string}")
    public void isToldNextTo(String label, String message) {
        isRefusedWith(label, message);
    }

    @When("{person} submits a request for {string} without {string}")
    public void submitsARequestWithout(String person, String workflow, String label) {
        Map<String, String> answers = example();
        answers.remove(label);
        submits(person, workflow, answers, Map.of());
    }

    @Then("the request gets the reference {string}")
    public void theRequestGetsTheReference(String expected) {
        assertThat(started.statusCode()).as("the request starts").isEqualTo(201);
        assertThat(reference).isEqualTo(expected);
    }

    @Then("the request has {string} {string}, {string} {string} and {string} {string}")
    public void theRequestHas(
            String label, String answer, String label2, String answer2, String label3, String answer3) {
        assertThat(started.statusCode()).as("the request starts").isEqualTo(201);
        Map.of(label, answer, label2, answer2, label3, answer3)
                .forEach((profile, value) -> assertThat(
                                started.jsonPath().getString("requester." + PROFILE.get(profile)))
                        .as(profile)
                        .isEqualTo(value));
    }

    @Then("the request keeps {string} {string}")
    public void theRequestKeeps(String label, String value) {
        assertThat(submitted.statusCode()).as("the request is submitted").isEqualTo(200);
        assertThat(asTheRequesterSeesIt().jsonPath().getString("requester." + PROFILE.get(label)))
                .isEqualTo(value);
    }

    @Then("it is refused with {string}: {string}")
    public void isRefusedWith(String label, String message) {
        assertThat(submitted.statusCode()).isEqualTo(422);
        assertThat(submitted.jsonPath().getString("fields." + RequestSteps.field(label)))
                .isEqualTo(message);
    }

    @Then("the request is not submitted")
    public void theRequestIsNotSubmitted() {
        // A request is only shown once it is submitted
        assertThat(asTheRequesterSeesIt().statusCode()).isEqualTo(404);
    }

    @Then("a task for «{}» reaches {person} and {person}")
    public void aTaskReaches(String step, String one, String other) {
        assertThat(candidatesOfTheTaskAt(step)).containsExactlyInAnyOrder(idOf(one), idOf(other));
    }

    @Then("a task for «{}» reaches {person} only")
    public void aTaskReachesOnly(String step, String person) {
        assertThat(candidatesOfTheTaskAt(step)).containsExactly(idOf(person));
    }

    @Then("the history shows that {person}, {}, submitted it")
    public void theHistoryShowsThatSubmittedIt(String person, String jobTitle) {
        assertThat(asTheRequesterSeesIt().jsonPath().getList("history.text", String.class))
                .contains(person + ", " + jobTitle + ", submeteu o pedido");
    }

    private void gives(String person, Map<String, String> given) {
        Map<String, String> answers = example();
        answers.putAll(given);
        submits(person, "Ajudas de custo", answers, Map.of());
    }

    // As the web app does: the request is started, its certificate attached (UC15), then «Submeter»
    // on its last screen
    private void submits(String person, String workflow, Map<String, String> shown, Map<String, String> profile) {
        startsARequestFor(person, workflow);
        assertThat(started.statusCode()).as(person + " starts the request").isEqualTo(201);
        assertThat(attach(person, reference, "Certificado de presença", "certificado_presenca.pdf", SampleFiles.pdf())
                        .statusCode())
                .as(person + " attaches the certificate")
                .isEqualTo(201);
        submitsTheRequestStarted(person, shown, profile);
    }

    /** The requester submits the request they started, with a complete request's answers (UC15). */
    public void submitsTheRequestStarted() {
        submitsTheRequestStarted(requester, example(), Map.of());
    }

    private void submitsTheRequestStarted(String person, Map<String, String> shown, Map<String, String> profile) {
        Map<String, Object> answers = new LinkedHashMap<>();
        shown.forEach((label, answer) -> answers.put(RequestSteps.field(label), iso(label, answer)));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("answers", answers);
        // Whatever the requester sends about themselves, the request has their profile
        if (!profile.isEmpty()) {
            body.put("requester", profile);
        }
        submitted = people.of(person)
                .request()
                .contentType(ContentType.JSON)
                .body(body)
                .post(PROCEDURES + "/" + reference + "/submission");
        access.answered(submitted);
    }

    /** The person attaches a file in the files field with this label of the request (UC15). */
    public Response attach(String person, String reference, String label, String filename, byte[] content) {
        return as(person)
                .multiPart("file", filename, content)
                .multiPart("field", RequestSteps.field(label))
                .post(PROCEDURES + "/" + reference + "/files");
    }

    /** A request to the server as the person, signed in. */
    public RequestSpecification as(String person) {
        return people.of(person).request();
    }

    /** The request the scenario started, and who started it. */
    public String reference() {
        return reference;
    }

    public String requester() {
        return requester;
    }

    public Response submitted() {
        return submitted;
    }

    // The names «Novo pedido» shows for this scenario's workflow: other scenarios publish workflows
    // with the same name, which are never deleted
    private List<String> namesOffered(String workflow) {
        assertThat(offered.statusCode()).isEqualTo(200);
        String draft = created.containsKey(workflow)
                ? created.get(workflow).toString()
                : requests.deployed(workflow).draft().toString();
        return offered.jsonPath().getList("findAll { it.workflow == '" + draft + "' }.name", String.class);
    }

    private Response asTheRequesterSeesIt() {
        return people.of(requester).request().get(PROCEDURES + "/" + reference);
    }

    private List<UUID> candidatesOfTheTaskAt(String step) {
        assertThat(submitted.statusCode()).as("the request is submitted").isEqualTo(200);
        assertThat(submitted.jsonPath().getString("step")).isEqualTo(step);
        return jdbc.sql("""
                        select c.person from engine.task_candidate c
                        join engine.task t on t.id = c.task join engine.procedure p on p.id = t.procedure
                        where p.reference = :reference and t.outcome is null""").param("reference", reference).query(UUID.class).list();
    }

    private void counted(String code, int year, int count) {
        jdbc.sql("""
                        insert into engine.reference_counter (code, year, last_number) values (:code, :year, :count)
                        on conflict (code, year) do update set last_number = excluded.last_number""")
                .param("code", code)
                .param("year", year)
                .param("count", count)
                .update();
    }

    private String workflowWithTheCode(String code) {
        return codes.entrySet().stream()
                .filter(workflow -> workflow.getValue().equals(code))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow();
    }

    // A date or a date and time as the form sends it, ISO 8601, even one that does not exist, such as
    // 31/02/2026: the Engine is the one to say so
    private static String iso(String label, String shown) {
        Matcher written =
                Pattern.compile("(\\d{2})/(\\d{2})/(\\d{4})( (\\d{2}:\\d{2}))?").matcher(shown);
        if (!written.matches() || !RequestSteps.isADate(label)) {
            return shown;
        }
        String day = written.group(3) + "-" + written.group(2) + "-" + written.group(1);
        return written.group(5) == null ? day : day + "T" + written.group(5);
    }

    private static int numberOf(String reference) {
        return Integer.parseInt(reference.substring(reference.lastIndexOf('-') + 1));
    }

    private static UUID idOf(String person) {
        return UUID.fromString(FakeEntraId.idOf(person));
    }

    // A complete request for «Ajudas de custo», with the answers of the UC17 draft, but a NIF and
    // an IBAN whose check digits are right
    private static Map<String, String> example() {
        Map<String, String> answers = new LinkedHashMap<>();
        answers.put("Motivo", "Formação");
        answers.put("Destino", "Lisboa");
        answers.put("Descrição", "Formação em Contratação Pública");
        answers.put("Partida", "08/11/2026 07:30");
        answers.put("Regresso", "10/11/2026 19:40");
        answers.put("Início do certificado", "08/11/2026");
        answers.put("Fim do certificado", "09/11/2026");
        answers.put("Transporte", "Transportes públicos");
        answers.put("NIF", "234 567 414");
        answers.put("IBAN", "PT50 0035 0000 1234 5678 9016 3");
        return answers;
    }
}
