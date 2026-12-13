package io.github.defiro.acceptance.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;

/** UC15: a requester attaches files to the request they started, before submitting it. */
public class AttachFilesSteps {

    private static final String PROCEDURES = "/api/engine/procedures";

    @Autowired
    NewRequestSteps newRequests;

    private Response attached;
    // The ids of the files attached in this scenario, by their names
    private final Map<String, String> ids = new HashMap<>();
    // What someone tried on another person's request
    private final List<Response> tries = new ArrayList<>();
    // What a reviewer got for each file their request shows, by its name
    private final Map<String, Response> opened = new HashMap<>();

    @Given("{person} started a request for {string}")
    public void startedARequestFor(String person, String workflow) {
        newRequests.startsARequestFor(person, workflow);
        assertThat(newRequests.reference()).as(person + " starts a request").isNotNull();
    }

    @When("(s)he attaches {string} in «{}»")
    public void attaches(String filename, String field) {
        attaches(filename, field, SampleFiles.named(filename));
    }

    @Given("(s)he attached {string} in «{}»")
    public void attached(String filename, String field) {
        attaches(filename, field);
        theFileIsAttached();
    }

    @When("(s)he attaches the Word document {string} in «{}»")
    public void attachesTheWordDocument(String filename, String field) {
        attaches(filename, field, SampleFiles.word());
    }

    @When("(s)he attaches the empty file {string} in «{}»")
    public void attachesTheEmptyFile(String filename, String field) {
        attaches(filename, field, new byte[0]);
    }

    @When("(s)he attaches {string}, of {int} MB, in «{}»")
    public void attachesAFileOf(String filename, int megabytes, String field) {
        attaches(filename, field, SampleFiles.pdfOf(megabytes));
    }

    @When("(s)he removes the file {string}")
    public void removesTheFile(String filename) {
        assertThat(remove(newRequests.requester(), filename).statusCode())
                .as("the file is removed")
                .isEqualTo(204);
    }

    @When("(s)he submits it")
    public void submitsIt() {
        newRequests.submitsTheRequestStarted();
    }

    @When("{person} attaches {string} in «{}» of {person}'s request")
    public void attachesInSomeoneElsesRequest(String person, String filename, String field, String requester) {
        tries.add(newRequests.attach(person, newRequests.reference(), field, filename, SampleFiles.named(filename)));
    }

    @When("{person} removes the file {string} of {person}'s request")
    public void removesTheFileOfSomeoneElsesRequest(String person, String filename, String requester) {
        tries.add(remove(person, filename));
    }

    @Then("neither is done")
    public void neitherIsDone() {
        assertThat(tries).extracting(Response::statusCode).containsOnly(404);
    }

    // By the ids the request shows them, as the links of the web app do
    @When("{person} opens the files of her/his request")
    public void opensTheFilesOfTheRequest(String person) {
        String request = PROCEDURES + "/" + newRequests.reference();
        Response shown = newRequests.as(person).get(request);
        assertThat(shown.statusCode()).as(person + " opens the request").isEqualTo(200);
        List<Map<String, Object>> files = shown.jsonPath().getList("files");
        files.forEach(file -> opened.put(
                (String) file.get("filename"), newRequests.as(person).get(request + "/files/" + file.get("id"))));
    }

    @Then("(s)he gets {string} and {string} as (s)he attached them")
    public void getsTheFilesAsTheyWereAttached(String one, String other) {
        assertThat(opened).containsKeys(one, other);
        assertThat(List.of(one, other)).allSatisfy(filename -> {
            assertThat(opened.get(filename).statusCode()).as(filename).isEqualTo(200);
            assertThat(opened.get(filename).asByteArray()).as(filename).isEqualTo(SampleFiles.named(filename));
        });
    }

    @Then("{person}'s request still has {string}")
    public void theRequestStillHas(String requester, String filename) {
        Response form = newRequests.as(requester).get(PROCEDURES + "/" + newRequests.reference() + "/form");
        assertThat(form.jsonPath().getList("files.filename", String.class)).containsExactly(filename);
    }

    @Then("the file is attached")
    public void theFileIsAttached() {
        assertThat(attached.statusCode()).as("the file is attached").isEqualTo(201);
    }

    @Then("the file is not attached: {string}")
    public void theFileIsNotAttached(String reason) {
        assertThat(attached.statusCode()).isIn(413, 422);
        assertThat(attached.jsonPath().getString("detail")).isEqualTo(reason);
    }

    @Then("the request has only the file {string}")
    public void theRequestHasOnlyTheFile(String filename) {
        assertThat(filesOfTheRequest()).containsExactly(filename);
    }

    @Then("the request has the files {string}, {string} and {string}")
    public void theRequestHasTheFiles(String one, String two, String three) {
        assertThat(filesOfTheRequest()).containsExactlyInAnyOrder(one, two, three);
    }

    @Then("the request is submitted with {string} {string}")
    public void theRequestIsSubmittedWith(String label, String shown) {
        assertThat(newRequests.submitted().statusCode())
                .as("the request is submitted")
                .isEqualTo(200);
        String id = RequestSteps.field(label);
        assertThat(asTheRequesterSeesIt().jsonPath().getString("answers.find { it.field == '" + id + "' }.value"))
                .isEqualTo(RequestSteps.stored(label, shown));
    }

    private void attaches(String filename, String field, byte[] content) {
        attached = newRequests.attach(newRequests.requester(), newRequests.reference(), field, filename, content);
        if (attached.statusCode() == 201) {
            ids.put(filename, attached.jsonPath().getString("id"));
        }
    }

    private Response remove(String person, String filename) {
        return newRequests
                .as(person)
                .delete(PROCEDURES + "/" + newRequests.reference() + "/files/" + ids.get(filename));
    }

    private List<String> filesOfTheRequest() {
        assertThat(newRequests.submitted().statusCode())
                .as("the request is submitted")
                .isEqualTo(200);
        return asTheRequesterSeesIt().jsonPath().getList("files.filename", String.class);
    }

    private Response asTheRequesterSeesIt() {
        return newRequests.as(newRequests.requester()).get(PROCEDURES + "/" + newRequests.reference());
    }
}
