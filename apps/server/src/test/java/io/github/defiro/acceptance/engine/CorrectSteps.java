package io.github.defiro.acceptance.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;

/** UC20: the requester corrects the request that came back to them, and sends it again. */
public class CorrectSteps {

    private static final String PROCEDURES = "/api/engine/procedures/";
    private static final String RETURNED = "/api/engine/returned";

    @Autowired
    NewRequestSteps newRequests;

    // Who looked at what they have to correct, and what they were given
    private String person;
    private Response toCorrect;
    // The request opened to correct it
    private Response correction;
    private Response resubmitted;

    @When("{person} looks at what (s)he has to correct")
    public void looksAtWhatSheHasToCorrect(String person) {
        this.person = person;
        toCorrect = newRequests.as(person).get(RETURNED);
        assertThat(toCorrect.statusCode()).isEqualTo(200);
    }

    @Then("(s)he has {string} to correct, returned by {string} for {string}")
    public void hasToCorrect(String reference, String by, String reasons) {
        JsonPath returned = toCorrect.jsonPath();
        String item = "find { it.reference == '%s' }".formatted(reference);
        assertThat(returned.getMap(item)).as(reference + " to correct").isNotNull();
        assertThat(returned.getString(item + ".by")).isEqualTo(by);
        assertThat(returned.getList(item + ".reasons", String.class)).isEqualTo(RequestSteps.reasons(reasons));
    }

    @Then("(s)he has nothing to correct")
    public void hasNothingToCorrect() {
        looksAtWhatSheHasToCorrect(person());
        assertThat(toCorrect.jsonPath().getList("reference")).isEmpty();
    }

    @Then("(s)he still has {string} to correct")
    public void stillHasToCorrect(String reference) {
        looksAtWhatSheHasToCorrect(person());
        assertThat(toCorrect.jsonPath().getList("reference")).contains(reference);
    }

    @When("{person} opens the request {string} to correct it")
    public void opensTheRequestToCorrectIt(String person, String reference) {
        this.person = person;
        correction = newRequests.as(person).get(PROCEDURES + reference + "/correction");
        assertThat(correction.statusCode()).as(person + " opens " + reference).isEqualTo(200);
    }

    @Then("it has the note {string} on {string}, from {string}")
    public void itHasTheNote(String text, String label, String author) {
        String note = "notes.find { it.field == '%s' }".formatted(RequestSteps.field(label));
        assertThat(correction.jsonPath().getString(note + ".text")).isEqualTo(text);
        assertThat(correction.jsonPath().getString(note + ".author")).isEqualTo(author);
    }

    @Then("it has {string} {string} and {string} {string}")
    public void itHas(String label, String answer, String otherLabel, String otherAnswer) {
        assertThat(answerOf(label)).isEqualTo(answer);
        assertThat(answerOf(otherLabel)).isEqualTo(otherAnswer);
    }

    @When("{person} corrects {string} to {string}, attaches {string} in «{}» and sends the request {string} again")
    public void correctsAndSendsAgain(
            String person, String label, String answer, String filename, String filesLabel, String reference) {
        Response attached = newRequests.attach(person, reference, filesLabel, filename, SampleFiles.named(filename));
        assertThat(attached.statusCode()).as(person + " attaches " + filename).isEqualTo(201);
        // As the screen does: the answers of the last version, with the one corrected
        opensTheRequestToCorrectIt(person, reference);
        Map<String, Object> answers = new HashMap<>(correction.jsonPath().getMap("answers"));
        answers.put(RequestSteps.field(label), RequestSteps.stored(label, answer));
        resubmitted = newRequests
                .as(person)
                .contentType(ContentType.JSON)
                .body(Map.of("expectedVersion", correction.jsonPath().getInt("version"), "answers", answers))
                .post(PROCEDURES + reference + "/resubmission");
    }

    @Given("{person} corrected {string} to {string}, attached {string} in «{}» and sent the request {string} again")
    public void correctedAndSentAgain(
            String person, String label, String answer, String filename, String filesLabel, String reference) {
        correctsAndSendsAgain(person, label, answer, filename, filesLabel, reference);
        assertThat(resubmitted.statusCode()).as(person + " sends it again").isEqualTo(200);
    }

    @Then("the correction is refused with {string}: {string}")
    public void theCorrectionIsRefusedWith(String label, String message) {
        assertThat(resubmitted.statusCode()).isEqualTo(422);
        assertThat(resubmitted.jsonPath().getMap("fields"))
                .containsExactly(Map.entry(RequestSteps.field(label), message));
    }

    @Then("the request is at version {int}")
    public void theRequestIsAtVersion(int version) {
        assertThat(resubmitted.statusCode()).isEqualTo(200);
        assertThat(resubmitted.jsonPath().getInt("version")).isEqualTo(version);
    }

    private String answerOf(String label) {
        return RequestSteps.shown(label, correction.jsonPath().getString("answers." + RequestSteps.field(label)));
    }

    private String person() {
        assertThat(person).as("who corrects the request").isNotNull();
        return person;
    }
}
