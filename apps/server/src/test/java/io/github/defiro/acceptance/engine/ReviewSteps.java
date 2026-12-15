package io.github.defiro.acceptance.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.datatable.DataTable;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.github.defiro.acceptance.AccessSteps;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The review stories (UC17, UC18, UC19) through the Engine API, as the web app calls it. Each person
 * signs in through the identity provider, as in UC01, in their own browser. Each scenario gets a new instance.
 */
public class ReviewSteps {

    private static final String INBOX = "/api/engine/inbox";
    private static final String PROCEDURES = "/api/engine/procedures/";
    private static final String TASKS = "/api/engine/tasks/";
    private static final String FINAL_VALIDATION = "Validação final";

    private final People people = new People();
    // The task of each step, by the step's name, as the request reaches it.
    private final Map<String, UUID> tasks = new HashMap<>();
    private Response response;
    private String openedFile;
    private String reference;
    // Who took a task last, and which: whom «he releases» and «he sees» mean, and the task of the notes
    private String taker;
    private UUID taken;
    private Instant actedFrom;
    private Instant actedTo;
    // The scenario's first decision, which «his approval» and «his decision» mean.
    private String decider;
    private UUID decided;
    // Each person's last decision, which «undoes her approval» undoes, and who undid one last
    private final Map<String, UUID> lastDecided = new HashMap<>();
    private String undoer;

    @Autowired
    RequestSteps requests;

    @Autowired
    AccessSteps access;

    @When("{person} looks at the inbox")
    public void looksAtTheInbox(String person) {
        response = people.of(person).request().get(INBOX);
    }

    @When("{person} opens the request {string}")
    public void opensTheRequest(String person, String reference) {
        response = people.of(person).request().get(PROCEDURES + reference);
        access.answered(response);
    }

    @When("{person} opens the file {string} of the request {string}")
    public void opensTheFile(String person, String filename, String reference) {
        openedFile = filename;
        response = people.of(person).request().get(PROCEDURES + reference + "/files/" + requests.fileId(filename));
        access.answered(response);
    }

    @When("{person} approves the request {string}")
    public void approvesTheRequest(String person, String reference) {
        approve(person, reference, requests.waitingAt());
    }

    @Given("{person} approved the request {string}")
    public void approvedTheRequest(String person, String reference) {
        approve(person, reference, requests.waitingAt());
        assertThat(response.statusCode()).as(person + " approves").isEqualTo(200);
    }

    @When("{person} approves it at {string}")
    public void approvesItAt(String person, String step) {
        approve(person, reference, step);
    }

    @Given("{person} approved it at {string}")
    public void approvedItAt(String person, String step) {
        approve(person, reference, step);
        assertThat(response.statusCode()).as(person + " approves").isEqualTo(200);
    }

    @When("he undoes his approval/decision")
    public void heUndoesHisDecision() {
        undoesHisDecision(decider);
    }

    @When("{person} undoes his/her approval/decision")
    public void undoesHisDecision(String person) {
        UUID hers = lastDecided.getOrDefault(person, decided);
        assertThat(hers).as("a decision to undo").isNotNull();
        undoer = person;
        actedFrom = Instant.now();
        response = people.of(person).request().post(TASKS + hers + "/undo");
        actedTo = Instant.now();
        access.answered(response);
    }

    @Given("{person} undid his approval/decision")
    public void undidHisDecision(String person) {
        undoesHisDecision(person);
        assertThat(response.statusCode()).as(person + " undoes").isEqualTo(200);
    }

    // As for a reference that does not exist: nobody outside the request learns that it does
    @Then("for her there is no such request")
    public void forHerThereIsNoSuchRequest() {
        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Then("the request is back at {string}, in the inbox of {person}")
    public void theRequestIsBackAt(String step, String person) {
        assertThat(response.statusCode()).as("the decision is undone").isEqualTo(200);
        theRequestIsAt(step, person);
    }

    @Then("it is no longer in the inbox of {person}")
    public void itIsNoLongerInTheInboxOf(String person) {
        assertThat(inboxOf(person)).doesNotContain(reference);
    }

    @When("{person} takes the request {string} from his/her inbox")
    public void takesTheRequest(String person, String reference) {
        this.reference = reference;
        take(person, requests.waitingAt());
    }

    // The request reached that step with the scenario's approvals
    @When("{person} takes it at {string}")
    public void takesItAt(String person, String step) {
        take(person, step);
    }

    @Given("{person} took it at {string}")
    public void tookItAt(String person, String step) {
        take(person, step);
        assertThat(response.statusCode()).as(person + " takes the task").isEqualTo(200);
    }

    private void take(String person, String step) {
        taker = person;
        taken = taskOf(step);
        response = people.of(person).request().post(TASKS + taken + "/take");
        access.answered(response);
    }

    @Given("{person} took the request {string} from his/her inbox")
    public void tookTheRequest(String person, String reference) {
        takesTheRequest(person, reference);
        assertThat(response.statusCode()).as(person + " takes the task").isEqualTo(200);
    }

    @When("he/she releases the task")
    public void releasesTheTask() {
        actedFrom = Instant.now();
        response = people.of(taker).request().post(TASKS + taskOf(requests.waitingAt()) + "/release");
        actedTo = Instant.now();
        access.answered(response);
        assertThat(response.statusCode()).as(taker + " releases the task").isEqualTo(200);
    }

    @Then("the request is in the inbox of {person}, marked «{}»")
    public void theRequestIsInTheInboxMarked(String person, String marked) {
        Map<String, Object> item = inboxItemOf(person);
        assertThat(item.get("reviewer")).as("who has the task").isNotNull();
        assertThat("Em revisão por " + item.get("reviewer")).isEqualTo(marked);
        assertThat(item.get("mine")).isEqualTo(false);
    }

    @Then("the request is in the inbox of {person}, to review")
    public void theRequestIsInTheInboxToReview(String person) {
        assertThat(inboxItemOf(person).get("reviewer")).as("who has the task").isNull();
    }

    @Then("(s)he sees «{}», with no decision")
    public void seesWithNoDecision(String text) {
        JsonPath request = requestAs(taker);
        assertThat(request.getString("task")).as("a task to decide").isNull();
        assertThat("Em revisão por " + request.getString("reviewer") + ".").isEqualTo(text);
    }

    // Nothing is erased from the history
    @Then("its history still shows {string}")
    public void itsHistoryStillShows(String entry) {
        assertThat(history()).contains(entry);
    }

    @Then("the newest entry of its history is {string}, with the date and time of the undoing/attempt")
    public void theNewestEntryOfItsHistoryIs(String entry) {
        theNewestEntriesAre(List.of(entry));
    }

    @Then("the request is at {string}, in the inbox of {person}")
    public void theRequestIsAt(String step, String person) {
        assertThat(currentStep()).isEqualTo(step);
        assertThat(inboxOf(person)).contains(reference);
    }

    @Then("the request is (still )at {string}")
    public void theRequestIsStillAt(String step) {
        assertThat(currentStep()).isEqualTo(step);
    }

    @Then("it is no longer in the inbox of {person} or {person}")
    public void itIsNoLongerInTheInboxOf(String person, String otherPerson) {
        assertThat(inboxOf(person)).doesNotContain(reference);
        assertThat(inboxOf(otherPerson)).doesNotContain(reference);
    }

    @Then("^(?:s?he) is told «(.+)»$")
    public void isTold(String text) {
        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(response.jsonPath().getString("detail")).isEqualTo(text);
    }

    @Then("the request was approved only once")
    public void theRequestWasApprovedOnlyOnce() {
        String approval = "aprovou o passo «" + requests.waitingAt() + "»";
        assertThat(history().stream().filter(line -> line.endsWith(approval))).hasSize(1);
    }

    @Then("the newest entries of its history, with the date and time of the {word}, are")
    public void theNewestEntriesOfItsHistoryAre(String action, DataTable entries) {
        theNewestEntriesAre(
                entries.asMaps().stream().map(row -> row.get("entry")).toList());
    }

    // The newest first, each at the time of the scenario's When. The history is the reviewers' (UC25).
    private void theNewestEntriesAre(List<String> expected) {
        JsonPath request = requestAs(requests.reviewer());
        List<String> texts = request.getList("history.text", String.class);
        List<String> times = request.getList("history.at", String.class);
        int newest = texts.size() - 1;
        for (int k = 0; k < expected.size(); k++) {
            assertThat(texts.get(newest - k)).isEqualTo(expected.get(k));
            assertThat(OffsetDateTime.parse(times.get(newest - k)).toInstant())
                    .as("the date and time of " + expected.get(k))
                    .isBetween(actedFrom.minusSeconds(1), actedTo.plusSeconds(1));
        }
    }

    @Then("^the request \"([^\"]+)\" is (there|not there)$")
    public void theRequestIs(String reference, String shown) {
        assertThat(response.statusCode()).isEqualTo(200);
        List<String> references = response.jsonPath().getList("reference", String.class);
        if (shown.equals("there")) {
            assertThat(references).as("the requests in the inbox").contains(reference);
        } else {
            assertThat(references).as("the requests in the inbox").doesNotContain(reference);
        }
    }

    @Then("(s)he sees the answer {string} for {string} and {string} for {string}")
    public void seesTheAnswers(String answer, String field, String otherAnswer, String otherField) {
        JsonPath request = request();
        assertThat(RequestSteps.shown(field, request.getString(answer(field) + ".value")))
                .isEqualTo(answer);
        assertThat(RequestSteps.shown(otherField, request.getString(answer(otherField) + ".value")))
                .isEqualTo(otherAnswer);
    }

    // The whole answer of the server, as the browser's network tab shows it
    @Then("nothing the server sent him has {string} or {string}")
    public void nothingTheServerSentHas(String value, String otherValue) {
        assertThat(response.statusCode()).as("the request opens").isEqualTo(200);
        assertThat(response.asString()).doesNotContain(value).doesNotContain(otherValue);
    }

    @Then("(s)he sees the files {string} and {string}")
    public void seesTheFiles(String file, String otherFile) {
        assertThat(request().getList("files.filename", String.class)).contains(file, otherFile);
    }

    @Then("(s)he sees the path {string}, {string}, {string}, {string} at {string}")
    public void seesThePath(String first, String second, String third, String fourth, String current) {
        JsonPath request = request();
        assertThat(request.getList("path.name", String.class)).containsExactly(first, second, third, fourth);
        String currentStep = request.getString("currentStep");
        assertThat(request.getString("path.find { it.id == '%s' }.name".formatted(currentStep)))
                .isEqualTo(current);
    }

    @Then("{string} is marked as changed, with the answer of version {int}, {string}, before it")
    public void isMarkedAsChanged(String field, int version, String previous) {
        JsonPath request = request();
        assertThat(request.getInt("version")).isEqualTo(version + 1);
        assertThat(request.getBoolean(answer(field) + ".changed"))
                .as(field + " is changed")
                .isTrue();
        assertThat(RequestSteps.shown(field, request.getString(answer(field) + ".previous")))
                .isEqualTo(previous);
    }

    @Then("{string} is not marked as changed")
    public void isNotMarkedAsChanged(String field) {
        assertThat(request().getBoolean(answer(field) + ".changed"))
                .as(field + " is changed")
                .isFalse();
    }

    @Then("the file {string} is marked as new in version {int}")
    public void theFileIsMarkedAsNewIn(String filename, int version) {
        JsonPath request = request();
        assertThat(request.getInt("version")).isEqualTo(version);
        assertThat(request.getInt(file(filename) + ".version")).isEqualTo(version);
    }

    @Then("the file {string} is not")
    public void theFileIsNot(String filename) {
        JsonPath request = request();
        assertThat(request.getInt(file(filename) + ".version")).isLessThan(request.getInt("version"));
    }

    // As a reviewer reads it, whoever opened the request: its requester gets its state instead (UC25)
    @Then("its history shows {string}")
    public void itsHistoryShows(String entry) {
        request();
        assertThat(history()).contains(entry);
    }

    @Then("(s)he gets the content {person} attached")
    public void getsTheContentAttached(String person) {
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.asByteArray()).isEqualTo(requests.attached(openedFile));
    }

    // As the web app does: «Rever» takes the task, then «Aprovar». The answer is the approval's.
    private void approve(String person, String reference, String step) {
        approve(person, reference, step, null);
    }

    /**
     * As the web app does, with the answers to the step's questions (#102): «Rever» takes the task,
     * then «Aprovar» sends them. With none, it sends no body, as before #102.
     */
    void approve(String person, String reference, String step, Map<String, Object> answers) {
        this.reference = reference;
        actedFrom = Instant.now();
        UUID task = taskOf(step);
        people.of(person).request().post(TASKS + task + "/take");
        var approval = people.of(person).request();
        // The last step of these workflows is a final validation, which is closed, not approved (UC22)
        if (FINAL_VALIDATION.equals(step) && answers == null) {
            decided(
                    person,
                    task,
                    actedFrom,
                    approval.contentType(io.restassured.http.ContentType.JSON)
                            .body(Map.of("datesAccepted", true))
                            .post(TASKS + task + "/close"));
            return;
        }
        if (answers != null) {
            approval =
                    approval.contentType(io.restassured.http.ContentType.JSON).body(Map.of("answers", answers));
        }
        decided(person, task, actedFrom, approval.post(TASKS + task + "/approve"));
        if (response.statusCode() == 200 && response.jsonPath().getString("nextStep") != null) {
            tasks.put(
                    response.jsonPath().getString("nextStep"),
                    UUID.fromString(response.jsonPath().getString("nextTask")));
        }
    }

    // For the other step classes of the review stories (NoteSteps, RejectSteps)

    /** The answer to a person's decision on a task, taken at that time. */
    void decided(String person, UUID task, Instant from, Response answer) {
        response = answer;
        actedFrom = from;
        actedTo = Instant.now();
        access.answered(response);
        if (response.statusCode() == 200) {
            lastDecided.put(person, task);
        }
        if (response.statusCode() == 200 && decided == null) {
            decider = person;
            decided = task;
        }
    }

    /** A new request is the one these steps follow: the tasks of the earlier one are not its tasks. */
    void followsANewRequest() {
        tasks.clear();
    }

    /** The person's browser, signed in. */
    io.github.defiro.acceptance.Browser browserOf(String person) {
        return people.of(person);
    }

    /** The task the request waits at, as the Background left it. */
    UUID waitingTask() {
        return taskOf(requests.waitingAt());
    }

    /** The request was resubmitted: it waits at this step, at a new task. */
    void reopened(String step, UUID task) {
        tasks.put(step, task);
    }

    /** The task of a step, as the request reached it with the scenario's approvals. */
    UUID taskAt(String step) {
        return taskOf(step);
    }

    /** The task taken last, whose notes the scenario writes, or the one the request waits at. */
    UUID notesTask() {
        return taken != null ? taken : waitingTask();
    }

    /** Who undid a decision last, whom «she» means after it. */
    String undoer() {
        return undoer;
    }

    /** The name of the step the request is at now. */
    String currentStepName() {
        return currentStep();
    }

    /** Who took the task last. */
    String taker() {
        return taker;
    }

    /** The answer to the last request a When step made here. */
    Response lastResponse() {
        return response;
    }

    /** The request as this person sees it now. */
    JsonPath requestSeenBy(String person) {
        return requestAs(person);
    }

    /** The task of this step: the one open there now, or the last the scenario saw it have. */
    UUID taskOf(String step) {
        if (tasks.isEmpty()) {
            tasks.put(requests.waitingAt(), requests.task());
        }
        // A request sent again (UC20) reaches its steps with new tasks
        if (step.equals(currentStep())) {
            requests.openTask().ifPresent(open -> tasks.put(step, open));
        }
        UUID task = tasks.get(step);
        assertThat(task).as("the task of the step " + step).isNotNull();
        return task;
    }

    // The request as this person sees it: one who takes part in it, as its requester or a reviewer.
    private JsonPath requestAs(String person) {
        Response request = people.of(person).request().get(PROCEDURES + requests.reference());
        assertThat(request.statusCode()).isEqualTo(200);
        return request.jsonPath();
    }

    // The path and the history are the reviewers' (UC25): the requester gets the state instead
    private String currentStep() {
        JsonPath request = requestAs(requests.reviewer());
        String id = request.getString("currentStep");
        return request.getString("path.find { it.id == '%s' }.name".formatted(id));
    }

    private List<String> history() {
        return requestAs(requests.reviewer()).getList("history.text", String.class);
    }

    // The request's row in the person's inbox
    private Map<String, Object> inboxItemOf(String person) {
        Response inbox = people.of(person).request().get(INBOX);
        assertThat(inbox.statusCode()).isEqualTo(200);
        assertThat(inbox.jsonPath().getList("reference", String.class))
                .as("the requests in the inbox of " + person)
                .contains(reference);
        return inbox.jsonPath().getMap("find { it.reference == '%s' }".formatted(reference));
    }

    private List<String> inboxOf(String person) {
        Response inbox = people.of(person).request().get(INBOX);
        assertThat(inbox.statusCode()).isEqualTo(200);
        return inbox.jsonPath().getList("reference", String.class);
    }

    private static String answer(String label) {
        return "answers.find { it.label == '%s' }".formatted(label);
    }

    private static String file(String filename) {
        return "files.find { it.filename == '%s' }".formatted(filename);
    }

    private JsonPath request() {
        assertThat(response.statusCode()).as("the request opens").isEqualTo(200);
        return response.jsonPath();
    }
}
