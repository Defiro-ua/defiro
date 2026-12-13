package io.github.defiro.acceptance.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.datatable.DataTable;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.github.defiro.acceptance.Organization;
import io.github.defiro.acceptance.SettableClock;
import io.github.defiro.acceptance.designer.AssignGroupsSteps;
import io.github.defiro.acceptance.designer.CreateWorkflowSteps;
import io.github.defiro.acceptance.designer.LegalDeadlinesSteps;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.engine.internal.Flows;
import io.github.defiro.engine.internal.ProcedureSeed;
import io.github.defiro.engine.internal.ProcedureSeed.Submitted;
import io.github.defiro.engine.internal.RequestData.Requester;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.assertj.core.api.SoftAssertions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * UC27: the task inbox, through the Engine API, as the web app calls it.
 *
 * <p>THE CONTRACT. {@code GET /api/engine/inbox} answers 200 with a list, one item per task waiting
 * for the person, the most urgent first. UC17 built a minimal inbox (task, reference, requester,
 * step, reviewer, mine), which UC17, UC18 and UC19 still read: UC27 adds fields and renames none.
 *
 * <pre>
 * {
 *   "task":              "uuid" | null,   // null for a request to correct: a return opens no task
 *   "reference":         "AC-2026-0147",
 *   "requester":         "Ana Ferreira",       // as at the submission
 *   "requesterJobTitle": "Técnica Superior",   // NEW, as at the submission
 *   "workflow":          "Ajudas de custo",    // NEW, the workflow's name
 *   "step":              "Validação da chefia",// the originating step for a correction
 *   "dueOn":             "2026-04-09" | null,  // NEW, ISO 8601; null when the step has no deadline
 *   "overdue":           false,                // NEW, dueOn before today, by the app's clock (Lisbon)
 *   "kind":              "review" | "correct", // NEW
 *   "returnedBy":       "Rui Matos, Chefe de Divisão", // null for a review
 *   "reasons":           ["…"],                // NEW, the reasons of the return; [] for "review"
 *   "reviewer":          null,                 // as in UC17
 *   "mine":              false                 // as in UC17
 * }
 * </pre>
 *
 * <p>The due date is the step's legal deadline (UC06) counted in working days from the day the
 * request reaches the step, by the app's clock. Corrections come first, then dated reviews by
 * due date, then undated reviews in creation order.
 *
 * <p>Each scenario gets a new instance. The workflows here have deadlines, which {@link RequestSteps}
 * does not give its steps, so this class deploys and submits its own; the inbox is read with
 * {@link ReviewSteps}' «looks at the inbox».
 */
public class InboxSteps {

    private static final String INBOX = "/api/engine/inbox";
    private static final String TASKS = "/api/engine/tasks/";
    private static final String PLUGIN_VERSION = "0.1.0";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final People people = new People();
    private final Map<String, WorkflowSpecification> specifications = new HashMap<>();
    private final Map<String, UUID> drafts = new HashMap<>();
    private final Map<String, Integer> versions = new HashMap<>();
    // Each request of the scenario, by reference: as submitted, and the task it waits at now
    private final Map<String, Submitted> requests = new HashMap<>();
    private final Map<String, UUID> waitingTasks = new HashMap<>();
    private final Map<String, String> workflowOf = new HashMap<>();
    // The task each request was returned from, which undoing the return gives back
    private final Map<String, UUID> returnedFrom = new HashMap<>();
    // UC05 and UC06: the request submitted on the workflow the Designer created
    private String reached;

    @Autowired
    ReviewSteps review;

    @Autowired
    Deployment deployment;

    @Autowired
    ProcedureSeed seed;

    @Autowired
    Organization organization;

    @Autowired
    SettableClock clock;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    CreateWorkflowSteps designer;

    @Autowired
    AssignGroupsSteps groups;

    @Autowired
    LegalDeadlinesSteps deadlines;

    // Each scenario starts with no requests, so a reference of another scenario never gets in the way
    // (NewRequestSteps sets the clock back to the real time after every scenario)
    @Before("@UC27")
    public void noRequestsYet() {
        jdbc.sql("truncate engine.procedure, engine.file_content cascade").update();
    }

    /** Columns: step, handled by, deadline (working days, empty for none), reasons to return. */
    @Given("the workflow {string} has the path, with deadlines in working days")
    public void theWorkflowHasThePathWithDeadlines(String name, DataTable path) {
        List<Map<String, String>> rows = path.asMaps();
        List<StepSpecification> steps = new ArrayList<>();
        for (int k = 0; k < rows.size(); k++) {
            Map<String, String> row = rows.get(k);
            String deadline = row.get("deadline");
            steps.add(new StepSpecification(
                    UUID.randomUUID().toString(),
                    new PluginRef(plugin(k, rows.size()), PLUGIN_VERSION),
                    row.get("step"),
                    row.get("handled by"),
                    deadline == null || deadline.isBlank() ? null : Integer.valueOf(deadline.strip()),
                    RequestSteps.reasons(row.get("reasons to return")),
                    List.of(),
                    // The inbox shows no answers, so the requests here have none, and UC20 checks the
                    // answers of a resubmission against the form: it asks nothing
                    List.of()));
        }
        WorkflowSpecification specification = new WorkflowSpecification(
                WorkflowSpecification.SCHEMA_VERSION, name, steps, Flows.asTheDesigner(steps));
        UUID draft = UUID.randomUUID();
        int version = deployment.deploy(specification, new Publication(publisher(), draft, 1));
        specifications.put(name, specification);
        drafts.put(name, draft);
        versions.put(name, version);
    }

    @Given("today is {word}")
    public void todayIs(String day) {
        clock.setDay(LocalDate.parse(day, DAY));
    }

    // As UC13 will: the request reaches the first review step on that day
    @Given("{person} submitted the request {string} for {string} on {word}")
    public void submittedTheRequestOn(String person, String reference, String workflow, String day) {
        WorkflowSpecification specification = specifications.get(workflow);
        assertThat(specification).as("the workflow " + workflow).isNotNull();
        todayIs(day);
        Submitted submitted = seed.submit(
                reference,
                drafts.get(workflow),
                versions.get(workflow),
                firstReview(workflow),
                organization.id(person),
                requesterAsTheyAre(person),
                Map.of());
        requests.put(reference, submitted);
        waitingTasks.put(reference, submitted.task());
        workflowOf.put(reference, workflow);
    }

    // As the web app does: «Rever» takes the task, then «Aprovar»
    @Given("{person} approved the request {string} on {word}")
    public void approvedTheRequestOn(String person, String reference, String day) {
        todayIs(day);
        UUID task = waitingTask(reference);
        take(person, task);
        Response approved = people.of(person).request().post(TASKS + task + "/approve");
        assertThat(approved.statusCode()).as(person + " approves").isEqualTo(200);
        String next = approved.jsonPath().getString("nextTask");
        waitingTasks.put(reference, next == null ? null : UUID.fromString(next));
    }

    @Given("{person} returned the request {string} on {word} for {string} with the message {string}")
    public void returnedTheRequestOn(String person, String reference, String day, String reasons, String message) {
        todayIs(day);
        UUID task = waitingTask(reference);
        take(person, task);
        Response returned = people.of(person)
                .request()
                .contentType(ContentType.JSON)
                .body(Map.of("reasons", RequestSteps.reasons(reasons), "message", message))
                .post(TASKS + task + "/return");
        assertThat(returned.statusCode()).as(person + " returns").isEqualTo(200);
        waitingTasks.remove(reference);
        returnedFrom.put(reference, task);
    }

    // As UC18: the task goes back to who returned it, taken by him
    @Given("{person} undid the return of the request {string} on {word}")
    public void undidTheReturnOn(String person, String reference, String day) {
        UUID task = returnedFrom.get(reference);
        assertThat(task).as("the request " + reference + " was returned").isNotNull();
        todayIs(day);
        Response undone = people.of(person).request().post(TASKS + task + "/undo");
        assertThat(undone.statusCode()).as(person + " undoes the return").isEqualTo(200);
        waitingTasks.put(reference, task);
        returnedFrom.remove(reference);
    }

    // As UC20's screen sends it (Corrections): the request goes back to its first review step
    @Given("{person} resubmitted the request {string} on {word}")
    public void resubmittedTheRequestOn(String person, String reference, String day) {
        Submitted submitted = requests.get(reference);
        assertThat(submitted).as("the request " + reference).isNotNull();
        todayIs(day);
        Response resubmitted = people.of(person)
                .request()
                .contentType(ContentType.JSON)
                .body(Map.of("expectedVersion", seed.version(submitted), "answers", Map.of()))
                .post("/api/engine/procedures/" + reference + "/resubmission");
        assertThat(resubmitted.statusCode()).as(person + " resubmits").isEqualTo(200);
        waitingTasks.put(reference, seed.openTask(submitted).orElseThrow());
    }

    /**
     * The inbox the last «looks at the inbox» got, item by item and in its order. Only the table's
     * columns are checked: reference, requester, job title, workflow, step, due on (dd/MM/yyyy),
     * task («to review» or «to correct»), returned by and reasons («one; another»).
     */
    @Then("(s)he sees these tasks, in this order")
    public void seesTheseTasksInThisOrder(DataTable expected) {
        List<Map<String, Object>> items = inbox(review.lastResponse());
        List<Map<String, String>> rows = expected.asMaps();
        assertThat(items).as("the tasks in the inbox").hasSize(rows.size());
        // Every difference at once, so the implementer sees all that is missing
        SoftAssertions softly = new SoftAssertions();
        for (int k = 0; k < rows.size(); k++) {
            Map<String, String> row = rows.get(k);
            Map<String, Object> item = items.get(k);
            String which = "task " + (k + 1) + " of the inbox";
            softly.assertThat(item.get("reference")).as(which + ": reference").isEqualTo(row.get("reference"));
            checkIfGiven(softly, row, "requester", item, "requester", which);
            checkIfGiven(softly, row, "job title", item, "requesterJobTitle", which);
            checkIfGiven(softly, row, "workflow", item, "workflow", which);
            checkIfGiven(softly, row, "step", item, "step", which);
            checkIfGiven(softly, row, "returned by", item, "returnedBy", which);
            if (row.containsKey("due on")) {
                // An empty cell: the task has no due date
                String due = row.get("due on");
                softly.assertThat(item.get("dueOn"))
                        .as(which + ": dueOn")
                        .isEqualTo(
                                due == null || due.isBlank()
                                        ? null
                                        : LocalDate.parse(due.strip(), DAY).toString());
            }
            if (row.containsKey("task")) {
                softly.assertThat(item.get("kind")).as(which + ": kind").isEqualTo(kind(row.get("task")));
            }
            if (row.containsKey("reasons")) {
                softly.assertThat(item.get("reasons"))
                        .as(which + ": reasons")
                        .isEqualTo(RequestSteps.reasons(row.get("reasons")));
            }
        }
        softly.assertAll();
    }

    @Then("the task of {string} is {}")
    public void theTaskIs(String reference, String state) {
        Map<String, Object> item = itemOf(reference);
        assertThat(item).as("the task says whether it is overdue").containsKey("overdue");
        assertThat(item.get("deadlineState")).isEqualTo(state);
        assertThat(item.get("overdue"))
                .as("the task of " + reference + " is overdue")
                .isEqualTo("OVERDUE".equals(state));
    }

    // A return opens no task, and the request step has no deadline (UC06)
    @Then("the request {string} to correct has no task and no due date, and is not overdue")
    public void toCorrectHasNoTaskNorDueDate(String reference) {
        Map<String, Object> item = itemOf(reference);
        SoftAssertions softly = new SoftAssertions();
        softly.assertThat(item.get("kind")).as("kind").isEqualTo("correct");
        softly.assertThat(item).as("the item says which task it is").containsKey("task");
        softly.assertThat(item.get("task")).as("task").isNull();
        softly.assertThat(item).as("the item says its due date").containsKey("dueOn");
        softly.assertThat(item.get("dueOn")).as("dueOn").isNull();
        softly.assertThat(item.get("deadlineState")).isNull();
        softly.assertThat(item.get("overdue")).as("overdue").isEqualTo(false);
        softly.assertAll();
    }

    // ——— UC05 and UC06: the workflow Sofia designs in their Background, created through the
    // Designer, and a request submitted on it through UC13's API, as the web app does

    @Given("{string} was created with {string} handled by {string}")
    public void wasCreatedWithHandledBy(String workflow, String step, String handledBy) {
        groups.theStepIsHandledBy(step, handledBy);
        designer.wasCreated(workflow);
    }

    @Given("{string} was created with a deadline of {int} working days for {string}")
    public void wasCreatedWithADeadline(String workflow, int deadline, String step) {
        deadlines.theStepHasADeadlineOf(step, deadline);
        designer.wasCreated(workflow);
    }

    @When("a request reaches {string}")
    public void aRequestReaches(String step) {
        theMockupsPeople();
        String requester = "Ana Ferreira";
        Response started = people.of(requester)
                .request()
                .contentType(ContentType.JSON)
                .body(Map.of("workflow", designer.draftId()))
                .post("/api/engine/procedures");
        assertThat(started.statusCode()).as(requester + " starts a request").isEqualTo(201);
        reached = started.jsonPath().getString("reference");
        Response submitted = people.of(requester)
                .request()
                .contentType(ContentType.JSON)
                .body(Map.of("answers", Map.of(questionOfTheDraft("Material pedido"), "Resmas de papel")))
                .post("/api/engine/procedures/" + reached + "/submission");
        assertThat(submitted.statusCode())
                .as(requester + " submits the request")
                .isEqualTo(200);
        assertThat(submitted.jsonPath().getString("step")).isEqualTo(step);
    }

    @When("a request reaches {string} on {string}")
    public void aRequestReachesOn(String step, String day) {
        todayIs(day);
        aRequestReaches(step);
    }

    @Then("the task appears in the inbox of the people in {string}")
    public void theTaskAppearsInTheInboxOfThePeopleIn(String group) {
        List<String> members =
                jdbc.sql("""
                        select u.name from identity.app_user u
                        join identity.group_member m on m.user_id = u.id
                        join identity.app_group g on g.id = m.group_id
                        where g.name = :group""").param("group", group).query(String.class).list();
        assertThat(members).as("the people in " + group).isNotEmpty();
        for (String member : members) {
            assertThat(references(inbox(people.of(member).request().get(INBOX))))
                    .as("the inbox of " + member)
                    .contains(reached);
        }
        assertThat(references(inbox(people.of("Ana Ferreira").request().get(INBOX))))
                .as("the inbox of the requester")
                .doesNotContain(reached);
    }

    // «Validação da chefia» is handled by the Chefias of the requester's unit: Rui Matos
    @Then("the task appears in the inbox with the due date {string}")
    public void theTaskAppearsInTheInboxWithTheDueDate(String due) {
        List<Map<String, Object>> items = inbox(people.of("Rui Matos").request().get(INBOX));
        Map<String, Object> item = items.stream()
                .filter(each -> reached.equals(each.get("reference")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("The inbox of Rui Matos has no task of " + reached));
        assertThat(item.get("dueOn"))
                .as("the due date of " + reached)
                .isEqualTo(LocalDate.parse(due, DAY).toString());
    }

    @Then("(s)he has no tasks")
    public void hasNoTasks() {
        assertThat(inbox(review.lastResponse())).as("the tasks in the inbox").isEmpty();
    }

    @Then("{person} has no tasks")
    public void personHasNoTasks(String person) {
        assertThat(inbox(people.of(person).request().get(INBOX)))
                .as("the inbox of " + person)
                .isEmpty();
    }

    @Then("{person} has {int} task(s)")
    public void personHasTasks(String person, int count) {
        assertThat(inbox(people.of(person).request().get(INBOX)))
                .as("the inbox of " + person)
                .hasSize(count);
    }

    private Map<String, Object> itemOf(String reference) {
        return inbox(review.lastResponse()).stream()
                .filter(each -> reference.equals(each.get("reference")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("The inbox has no task of " + reference));
    }

    private static List<Object> references(List<Map<String, Object>> items) {
        return items.stream().map(item -> item.get("reference")).toList();
    }

    // The mockup's people UC05's and UC06's Background leaves out: who requests, the head of her unit
    // (a «Chefias» of «Divisão de Obras Municipais») and someone in «Divisão Financeira»
    private void theMockupsPeople() {
        employ(
                "Ana Ferreira",
                "Divisão de Obras Municipais",
                "Técnica Superior",
                "Rui Matos",
                "Divisão de Obras Municipais");
        employ(
                "Rui Matos",
                "Divisão de Obras Municipais",
                "Chefe de Divisão",
                "Helena Costa",
                "Chefias",
                "Divisão de Obras Municipais");
        employ("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira", "Rui Matos", "Divisão Financeira");
    }

    // Someone the Background registered only by name (Rui Matos, Sofia's manager) gets the rest here
    private void employ(String name, String unit, String jobTitle, String manager, String... groupNames) {
        boolean known = jdbc.sql("select exists (select 1 from identity.app_user where lower(email) = :email)")
                .param("email", Organization.email(name))
                .query(Boolean.class)
                .single();
        UUID person;
        if (known) {
            person = organization.id(name);
            jdbc.sql("update identity.app_user set department = :unit, job_title = :jobTitle where id = :id")
                    .param("unit", unit)
                    .param("jobTitle", jobTitle)
                    .param("id", person)
                    .update();
            organization.account(name, true);
        } else {
            person = organization.employ(name, unit, jobTitle, manager, null);
        }
        organization.people().join(person, organization.people().group("Todos os trabalhadores"));
        for (String group : groupNames) {
            organization.people().join(person, organization.people().group(group));
        }
    }

    // The id of a question of the request form, as the Designer keeps the draft
    private String questionOfTheDraft(String label) {
        Response draft = people.of("Sofia Almeida").request().get("/api/designer/drafts/" + designer.draftId());
        assertThat(draft.statusCode()).as("Sofia opens the draft").isEqualTo(200);
        String id = draft.jsonPath().getString("steps[0].fields.find { it.label == '%s' }.id".formatted(label));
        assertThat(id).as("the question " + label + " of the request form").isNotNull();
        return id;
    }

    private static List<Map<String, Object>> inbox(Response response) {
        assertThat(response).as("someone looked at the inbox").isNotNull();
        assertThat(response.statusCode()).as("the inbox answers").isEqualTo(200);
        JsonPath json = response.jsonPath();
        return json.getList("$");
    }

    private static void checkIfGiven(
            SoftAssertions softly,
            Map<String, String> row,
            String column,
            Map<String, Object> item,
            String field,
            String which) {
        if (row.containsKey(column)) {
            softly.assertThat(item.get(field)).as(which + ": " + field).isEqualTo(row.get(column));
        }
    }

    private static String kind(String task) {
        return switch (task) {
            case "to review" -> "review";
            case "to correct" -> "correct";
            default -> throw new IllegalArgumentException("«to review» or «to correct», not «" + task + "»");
        };
    }

    private void take(String person, UUID task) {
        Response taken = people.of(person).request().post(TASKS + task + "/take");
        assertThat(taken.statusCode()).as(person + " takes the task").isEqualTo(200);
    }

    private UUID waitingTask(String reference) {
        UUID task = waitingTasks.get(reference);
        assertThat(task).as("the task " + reference + " waits at").isNotNull();
        return task;
    }

    private StepSpecification firstReview(String workflow) {
        return specifications.get(workflow).steps().get(1);
    }

    // The Workflow Manager of the mockup publishes the workflows, as in RequestSteps
    private UUID publisher() {
        String name = "Sofia Almeida";
        return jdbc.sql("select id from identity.app_user where name = :name")
                .param("name", name)
                .query(UUID.class)
                .optional()
                .orElseGet(() -> organization.people().register(name, Organization.email(name)));
    }

    // The requester as defiro knows them when they submit, as in RequestSteps
    private Requester requesterAsTheyAre(String person) {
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

    // A path the Designer accepts: it starts with the request and ends with the final validation
    private static String plugin(int step, int steps) {
        if (step == 0) {
            return "submission";
        }
        return step == steps - 1 ? "final-validation" : "review";
    }
}
