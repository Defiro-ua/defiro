package io.github.defiro.acceptance.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.github.defiro.engine.internal.ProcedureSeed;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A review step's own questions (UC17, #102), through the Engine API as the web app calls it: the
 * reviewer answers them when approving, and the steps after see the answers. A number is written
 * as the screen shows it, «86,40», and compared as a number.
 */
public class StepQuestionsSteps {

    private static final String TASKS = "/api/engine/tasks/";

    // The answer types, as the scenarios say them
    private static final Map<String, String> TYPES = Map.of("a number", "number", "files", "files", "an IBAN", "iban");

    private final People people = new People();
    // The questions the scenario gave the steps, by their label
    private final Map<String, Question> questions = new HashMap<>();

    @Autowired
    RequestSteps requests;

    @Autowired
    ReviewSteps review;

    @Autowired
    ProcedureSeed seed;

    record Question(String id, String type) {}

    // The workflow is the request's: the question goes into the request's own copy of it
    @Given(
            "^\"([^\"]+)\" of \"([^\"]+)\" (?:also )?asks its reviewer \"([^\"]+)\", (a number|files|an IBAN) that (?:is|are) mandatory$")
    public void asksItsReviewer(String step, String workflow, String label, String kind) {
        requests.deployed(workflow);
        Question question = new Question(idOf(label), TYPES.get(kind));
        seed.ask(requests.submitted(), step, question.id(), label, question.type());
        questions.put(label, question);
    }

    @When("{person} approves it at {string}, answering {string} with {string}")
    public void approvesItAnswering(String person, String step, String label, String answer) {
        review.approve(
                person, requests.reference(), step, Map.of(question(label).id(), typed(label, answer)));
    }

    @Given("{person} approved it at {string}, answering {string} with {string}")
    public void approvedItAnswering(String person, String step, String label, String answer) {
        approvesItAnswering(person, step, label, answer);
        assertThat(review.lastResponse().statusCode()).as(person + " approves").isEqualTo(200);
    }

    @When("{person} approves it at {string} with no answers")
    public void approvesItWithNoAnswers(String person, String step) {
        review.approve(person, requests.reference(), step, Map.of());
    }

    // «Rever» takes the task; the file goes in the question's field; «Aprovar» sends the answers
    @When("{person} attaches {string} in «{}» and approves it at {string}, answering {string} with {string}")
    public void attachesAndApproves(
            String person, String filename, String filesLabel, String step, String label, String answer) {
        UUID task = review.taskOf(step);
        people.of(person).request().post(TASKS + task + "/take");
        Response attached = people.of(person)
                .request()
                .multiPart("file", filename, SampleFiles.named(filename))
                .multiPart("field", question(filesLabel).id())
                .post(TASKS + task + "/files");
        assertThat(attached.statusCode()).as(person + " attaches " + filename).isEqualTo(201);
        approvesItAnswering(person, step, label, answer);
    }

    @Given("{person} attached {string} in «{}» and approved it at {string}, answering {string} with {string}")
    public void attachedAndApproved(
            String person, String filename, String filesLabel, String step, String label, String answer) {
        attachesAndApproves(person, filename, filesLabel, step, label, answer);
        assertThat(review.lastResponse().statusCode()).as(person + " approves").isEqualTo(200);
    }

    @Then("^(?:s?he) is told «(.+)» next to \"([^\"]+)\"$")
    public void isToldNextTo(String text, String label) {
        Response refused = review.lastResponse();
        assertThat(refused.statusCode()).as("the approval is refused").isEqualTo(422);
        assertThat(refused.jsonPath().getMap("fields"))
                .containsEntry(question(label).id(), text);
    }

    @Then("the request is returned to {person}")
    public void theRequestIsReturnedTo(String person) {
        assertThat(review.lastResponse().statusCode()).as("the return").isEqualTo(200);
        assertThat(review.requestSeenBy(person).getString("status")).isEqualTo("returned");
    }

    @Then("the request is rejected")
    public void theRequestIsRejected() {
        assertThat(review.lastResponse().statusCode()).as("the rejection").isEqualTo(200);
        assertThat(review.requestSeenBy(requests.requester()).getString("status"))
                .isEqualTo("rejected");
    }

    // What the reviewer typed, kept as she types it, before she decides
    @Given("{person} typed {string} in {string}")
    public void typed(String person, String answer, String label) {
        Response kept = people.of(person)
                .request()
                .contentType(ContentType.JSON)
                .body(Map.of("answers", Map.of(question(label).id(), typed(label, answer))))
                .put(TASKS + review.taskOf(review.currentStepName()) + "/answers");
        assertThat(kept.statusCode()).as(person + "'s draft is kept").isEqualTo(204);
    }

    @Given("{person} released the request {string}")
    public void releasedTheRequest(String person, String reference) {
        Response released =
                people.of(person).request().post(TASKS + review.taskOf(review.currentStepName()) + "/release");
        assertThat(released.statusCode()).as(person + " releases the task").isEqualTo(200);
    }

    // «She» after «Carla Dias undoes her approval»
    @When("^(?:s?he) opens the request \"([^\"]+)\"$")
    public void opensTheRequest(String reference) {
        review.opensTheRequest(review.undoer(), reference);
    }

    @Then("^\"([^\"]+)\" has \"([^\"]+)\", (her draft|from her last approval)$")
    public void has(String label, String answer, String from) {
        JsonPath request = opened();
        assertThat(request.getMap("stepForm")).as("the step's questions").isNotNull();
        assertSame(label, request.get("stepForm.answers." + question(label).id()), answer);
        assertThat(request.getBoolean("stepForm.draft")).as("a draft").isEqualTo(from.equals("her draft"));
    }

    @Then("the request has no answers of {string}")
    public void theRequestHasNoAnswersOf(String step) {
        List<String> steps = review.requestSeenBy(review.undoer()).getList("stepAnswers.step", String.class);
        assertThat(steps).doesNotContain(step);
    }

    @Then("(s)he sees {string} {string} of «{}», answered by {}")
    public void seesTheAnswerOf(String label, String answer, String step, String by) {
        String of = stepAnswers(step);
        JsonPath request = opened();
        assertThat(request.getString(of + ".by")).isEqualTo(by);
        assertSame(label, request.get(of + ".answers.find { it.label == '%s' }.value".formatted(label)), answer);
    }

    // Neither in the request's details nor with the approvals in its history
    @Then("she does not see the answers of «{}»")
    public void doesNotSeeTheAnswersOf(String step) {
        JsonPath request = opened();
        assertThat(request.getList("stepAnswers.step", String.class)).doesNotContain(step);
        assertThat(request.getList("history.answers.flatten()"))
                .as("answers in the history")
                .isEmpty();
    }

    @Then("its history shows {string}, with {string}")
    public void itsHistoryShows(String entry, String answer) {
        String[] labelAndValue = answer.split(": ", 2);
        String line = "history.find { it.text == '%s' }".formatted(entry);
        JsonPath request = opened();
        assertThat(request.getMap(line)).as("the history has " + entry).isNotNull();
        assertSame(
                labelAndValue[0],
                request.get(line + ".answers.find { it.label == '%s' }.value".formatted(labelAndValue[0])),
                labelAndValue[1]);
    }

    @Then("{person} sees the file {string} of «{}»")
    public void seesTheFileOf(String person, String filename, String step) {
        JsonPath request = review.requestSeenBy(person);
        assertThat(request.getList(stepAnswers(step) + ".files.filename", String.class))
                .contains(filename);
    }

    @Then("^\"([^\"]+)\" is empty, for (?:him|her) to type again$")
    public void isEmpty(String label) {
        JsonPath request = opened();
        assertThat(request.getMap("stepForm")).as("the step's questions").isNotNull();
        assertThat(request.getMap("stepForm.answers"))
                .doesNotContainKey(question(label).id());
    }

    private JsonPath opened() {
        Response opened = review.lastResponse();
        assertThat(opened.statusCode()).as("the request opens").isEqualTo(200);
        return opened.jsonPath();
    }

    private Question question(String label) {
        Question question = questions.get(label);
        assertThat(question).as("the step asks " + label).isNotNull();
        return question;
    }

    // As the web app sends it: a number typed as the screen shows it is a number; anything else is
    // sent as it was typed, for the Engine to refuse
    private Object typed(String label, String answer) {
        if (question(label).type().equals("number")) {
            try {
                return number(answer);
            } catch (NumberFormatException notANumber) {
                return answer;
            }
        }
        return answer;
    }

    private void assertSame(String label, Object value, String answer) {
        assertThat(value).as(label).isNotNull();
        if (question(label).type().equals("number")) {
            assertThat(new BigDecimal(value.toString())).as(label).isEqualByComparingTo(number(answer));
        } else {
            assertThat(RequestSteps.shownAs(question(label).type(), value.toString()))
                    .as(label)
                    .isEqualTo(answer);
        }
    }

    private static String stepAnswers(String step) {
        return "stepAnswers.find { it.step == '%s' }".formatted(step);
    }

    // «86,40», as a person types it
    private static BigDecimal number(String text) {
        return new BigDecimal(text.replace(".", "").replace(',', '.'));
    }

    // «Valor a reembolsar» is «valor», as in UC04's example: the first word, without accents
    private static String idOf(String label) {
        String plain = Normalizer.normalize(label, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return plain.split(" ")[0].toLowerCase(Locale.ROOT);
    }
}
