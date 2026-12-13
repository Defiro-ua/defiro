package io.github.defiro.acceptance.designer;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;

import com.microsoft.playwright.options.AriaRole;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * UC04: the questions of the request form. The draft, Sofia's session and the browser are the
 * scenario's own, kept by {@link CreateWorkflowSteps}, as UC04 happens inside the designer of UC03.
 * Steps that read the same as a Given and a Then build what they say before any When, and check it
 * after.
 */
public class FormFieldsSteps {

    /** The cards of the answer types: the eight of #28, then NIF and IBAN (#95) */
    private static final int ANSWER_TYPES = 10;

    @Autowired
    CreateWorkflowSteps designer;

    @When("she opens the request form of the workflow")
    public void sheOpensTheRequestFormOfTheWorkflow() {
        designer.act();
        openTheForm();
    }

    @Then("the form shows {string}, {string} and {string} from the profile, and she cannot change them")
    public void theFormShowsFromTheProfile(String name, String unit, String manager) {
        assertThat(screen().profileRows()).hasCount(3);
        assertThat(screen().profileRows()).containsText(new String[] {name, unit, manager});
        assertThat(screen().profileRows().first()).containsText("Do perfil");
        assertThat(screen().profileRows().getByRole(AriaRole.BUTTON)).hasCount(0);
    }

    @When("she adds the question {string}, a short text that is mandatory")
    public void sheAddsTheQuestion(String label) {
        designer.act();
        designer.requestFields().add(field(label, "short-text", true, List.of()));
        designer.saveDraft();
    }

    @Then("the request form asks {string}, a short text that is mandatory")
    public void theRequestFormAsksAMandatoryShortText(String label) {
        designer.loadDraft()
                .then()
                .body("steps[0].fields.label", contains(label))
                .body("steps[0].fields[0].type", equalTo("short-text"))
                .body("steps[0].fields[0].required", equalTo(true));
    }

    @When("she adds a question to the request form")
    public void sheAddsAQuestionToTheRequestForm() {
        designer.act();
        openTheForm();
        screen().addQuestion();
    }

    @Then("she sees the screen of the question, with its label, its answer type and whether it is mandatory")
    public void sheSeesTheScreenOfTheQuestion() {
        assertThat(screen().question()).containsText("Como é o novo campo?");
        assertThat(screen().questionLabel()).isVisible();
        assertThat(screen().answerTypes()).hasCount(ANSWER_TYPES);
        assertThat(screen().mandatory()).isVisible();
    }

    @Then(
            "she can choose {string}, {string}, {string}, {string}, {string}, {string}, {string}, {string}, {string} and {string}")
    public void sheCanChoose(
            String a, String b, String c, String d, String e, String f, String g, String h, String i, String j) {
        for (String type : List.of(a, b, c, d, e, f, g, h, i, j)) {
            assertThat(screen().answerType(type)).isVisible();
        }
        assertThat(screen().answerTypes()).hasCount(ANSWER_TYPES);
    }

    @Given("the request form asks {string}, a single choice of {string} only")
    public void theRequestFormAsksASingleChoiceOf(String label, String option) {
        designer.completeThePath();
        designer.requestFields().add(field(label, "single-choice", true, List.of(option)));
        designer.saveDraft();
    }

    @Given("the request form has a question with no label")
    public void theRequestFormHasAQuestionWithNoLabel() {
        designer.requestFields().add(field("", "short-text", false, List.of()));
        designer.saveDraft();
    }

    @Then("the question is flagged with «Falta o rótulo»")
    public void theQuestionIsFlaggedWithNoLabel() {
        assertThat(screen().requesterRows().first()).containsText("Falta o rótulo");
    }

    @Given("the request form asks {string} and then {string}")
    public void theRequestFormAsksAndThen(String first, String second) {
        if (!designer.acted()) {
            designer.requestFields().add(field(first, "short-text", true, List.of()));
            designer.requestFields().add(field(second, "single-choice", true, List.of("Carro próprio", "Comboio")));
            designer.saveDraft();
            openTheForm();
        }
        assertThat(screen().requesterRows()).hasCount(2);
        assertThat(screen().requesterRows()).containsText(new String[] {first, second});
    }

    @When("she moves the question {string} up")
    public void sheMovesTheQuestionUp(String label) {
        designer.act();
        screen().moveUp(label);
    }

    @When("she removes the question {string}")
    public void sheRemovesTheQuestion(String label) {
        designer.act();
        screen().removeQuestion(label);
    }

    @Then("the request form asks {string} only")
    public void theRequestFormAsksOnly(String label) {
        assertThat(screen().requesterRows()).hasCount(1);
        assertThat(screen().requesterRows()).containsText(new String[] {label});
    }

    @Given("the workflow is complete but its request form has no question")
    public void theWorkflowIsCompleteButItsRequestFormHasNoQuestion() {
        designer.completeThePath();
        designer.requestFields().clear();
        designer.saveDraft();
    }

    // ——— fields on review steps (#92)

    @When("she gives {string} the field {string}, a number that is mandatory")
    public void sheGivesTheStepAField(String step, String label) {
        designer.act();
        reviewerFields(step).add(field(label, "number", true, List.of()));
        designer.saveDraft();
    }

    @Given("{string} asks its reviewer {string}, a number that is mandatory")
    public void asksItsReviewer(String step, String label) {
        if (!designer.acted()) {
            reviewerFields(step).add(field(label, "number", true, List.of()));
            designer.saveDraft();
            return;
        }
        designer.loadDraft()
                .then()
                .body(stepPath(step) + ".fields.label", contains(label))
                .body(stepPath(step) + ".fields[0].type", equalTo("number"))
                .body(stepPath(step) + ".fields[0].required", equalTo(true));
    }

    @Given("the request form asks {string} with the id {string}")
    public void theRequestFormAsksWithTheId(String label, String id) {
        Map<String, Object> question = field(label, "number", true, List.of());
        question.put("id", id);
        designer.requestFields().add(question);
        designer.saveDraft();
    }

    @Given("{string} asks its reviewer {string} with the id {string}")
    public void asksItsReviewerWithTheId(String step, String label, String id) {
        Map<String, Object> question = field(label, "number", true, List.of());
        question.put("id", id);
        reviewerFields(step).add(question);
        designer.saveDraft();
    }

    @Given("{string} asks its reviewer a question with no label")
    public void asksItsReviewerAQuestionWithNoLabel(String step) {
        reviewerFields(step).add(field("", "short-text", false, List.of()));
        designer.saveDraft();
    }

    @Given("{string} asks its reviewer nothing")
    public void asksItsReviewerNothing(String step) {
        reviewerFields(step).clear();
        designer.saveDraft();
    }

    @Then("the workflow's file gives {string} the field {string}, a number that is mandatory")
    public void theWorkflowsFileGivesTheStepTheField(String step, String label) {
        designer.asSofia()
                .get("/api/designer/drafts/" + designer.draftId() + "/specification")
                .then()
                .statusCode(200)
                .body(stepPath(step) + ".fields.label", contains(label))
                .body(stepPath(step) + ".fields[0].type", equalTo("number"))
                .body(stepPath(step) + ".fields[0].required", equalTo(true));
    }

    @When("she goes on from the reasons of {string}")
    public void sheGoesOnFromTheReasonsOf(String step) {
        designer.act();
        designer.completeStep(step);
        screen().signInAs("Sofia Almeida");
        screen().openDraft(designer.draftId(), "pm:" + designer.stepNamed(step).get("id"));
        screen().goOn();
    }

    @Then("she sees the screen «{}»")
    public void sheSeesTheScreen(String question) {
        assertThat(screen().question()).containsText(question);
    }

    @Then("she can add a field there, with the same answer types as the request form")
    public void sheCanAddAFieldThere() {
        screen().addQuestion();
        assertThat(screen().questionLabel()).isVisible();
        assertThat(screen().answerTypes()).hasCount(ANSWER_TYPES);
        assertThat(screen().mandatory()).isVisible();
    }

    @When("she opens the review of the workflow")
    public void sheOpensTheReviewOfTheWorkflow() {
        designer.act();
        screen().signInAs("Sofia Almeida");
        screen().openDraft(designer.draftId(), "rever");
    }

    @Then("she sees {string} in the path, under {string}")
    public void sheSeesInThePathUnder(String label, String step) {
        assertThat(screen().reviewOfStep(step)).containsText(label);
    }

    // ——— screens, periods and the workflow's code (#95)

    @Given("the request form asks {string} and {string} on the screen {string}, then {string} on the screen {string}")
    public void theRequestFormAsksOnScreens(String first, String second, String screen, String third, String other) {
        designer.requestFields().add(on(screen, field(first, "short-text", true, List.of())));
        designer.requestFields().add(on(screen, field(second, "short-text", true, List.of())));
        designer.requestFields().add(on(other, field(third, "short-text", true, List.of())));
        designer.saveDraft();
    }

    @Then("she sees the screen {string} with {string} and {string}, then the screen {string} with {string}")
    public void sheSeesTwoThenOne(String screen, String first, String second, String other, String third) {
        assertThat(screen().screenTitles()).containsText(new String[] {screen, other});
        assertThat(screen().questionsOn(screen)).containsText(new String[] {first, second});
        assertThat(screen().questionsOn(other)).containsText(new String[] {third});
    }

    @Then("she sees the screen {string} with {string}, {string} and {string}, then the screen {string} with {string}")
    public void sheSeesThreeThenOne(
            String screen, String first, String second, String third, String other, String fourth) {
        assertThat(screen().screenTitles()).containsText(new String[] {screen, other});
        assertThat(screen().questionsOn(screen)).containsText(new String[] {first, second, third});
        assertThat(screen().questionsOn(other)).containsText(new String[] {fourth});
    }

    @Then("she sees the screen {string} with {string}, then the screen {string} with {string} and {string}")
    public void sheSeesOneThenTwo(String screen, String first, String other, String second, String third) {
        assertThat(screen().screenTitles()).containsText(new String[] {screen, other});
        assertThat(screen().questionsOn(screen)).containsText(new String[] {first});
        assertThat(screen().questionsOn(other)).containsText(new String[] {second, third});
    }

    @Then("the profile comes first, on the screen {string}")
    public void theProfileComesFirstOn(String screen) {
        assertThat(screen().profileRows()).hasCount(3);
        assertThat(screen().formRows().first()).containsText("Do perfil");
        assertThat(screen().profileRows().first()).hasAttribute("data-screen", screen);
    }

    @When("she adds the question {string} on the screen {string}")
    public void sheAddsTheQuestionOnTheScreen(String label, String screen) {
        designer.act();
        openTheForm();
        screen().addQuestion();
        screen().questionLabel().fill(label);
        screen().questionScreen().fill(screen);
        screen().goOn();
        screen().screenTitles().first().waitFor();
    }

    @When("she moves the screen {string} up")
    public void sheMovesTheScreenUp(String screen) {
        designer.act();
        openTheForm();
        screen().moveScreenUp(screen);
    }

    @When(
            "she saves the request form with {string} on the screen {string}, {string} on the screen {string} and {string} on the screen {string}")
    public void sheSavesTheRequestFormWith(
            String first, String screen, String second, String other, String third, String last) {
        designer.act();
        designer.requestFields().add(on(screen, field(first, "short-text", true, List.of())));
        designer.requestFields().add(on(other, field(second, "short-text", true, List.of())));
        designer.requestFields().add(on(last, field(third, "short-text", true, List.of())));
        designer.saveDraft();
    }

    @Then("the request form asks {string}, {string} and {string}, in this order")
    public void theRequestFormAsksInThisOrder(String first, String second, String third) {
        designer.loadDraft().then().body("steps[0].fields.label", contains(first, second, third));
    }

    @When("she adds a period to the request form")
    public void sheAddsAPeriodToTheRequestForm() {
        designer.act();
        openTheForm();
        screen().addPeriod();
    }

    @Then("the request form asks {string} and then {string}, two dates on the same screen")
    public void theRequestFormAsksTwoDatesOnTheSameScreen(String start, String end) {
        assertThat(screen().requesterRows()).hasCount(2);
        assertThat(screen().requesterRows()).containsText(new String[] {start, end});
        assertThat(screen().requesterRows()).containsText(new String[] {"Data", "Data"});
        String screenOfStart = screen().requesterRows().first().getAttribute("data-screen");
        assertThat(screen().requesterRows().last()).hasAttribute("data-screen", screenOfStart);
    }

    @Then("{string} cannot be before {string}")
    public void cannotBeBefore(String end, String start) {
        assertThat(screen().requesterRow(end)).containsText("Não pode ser antes de «" + start + "»");
    }

    @Given("the request form asks {string} and {string}, a period of dates and times on the screen {string}")
    public void theRequestFormAsksAPeriod(String start, String end, String screen) {
        Map<String, Object> first = on(screen, field(start, "date-time", true, List.of()));
        designer.requestFields().add(first);
        designer.requestFields().add(after(first, on(screen, field(end, "date-time", true, List.of()))));
        designer.saveDraft();
    }

    @Then("the workflow's file says {string} cannot be before {string}, both on the screen {string}")
    public void theWorkflowsFileSaysCannotBeBefore(String end, String start, String screen) {
        var file = designer.asSofia()
                .get("/api/designer/drafts/" + designer.draftId() + "/specification")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath();
        String form = "steps[0].fields.find { it.label == '%s' }";
        org.hamcrest.MatcherAssert.assertThat(
                file.getString(form.formatted(end) + ".after"), equalTo(file.getString(form.formatted(start) + ".id")));
        org.hamcrest.MatcherAssert.assertThat(file.getString(form.formatted(start) + ".screen"), equalTo(screen));
        org.hamcrest.MatcherAssert.assertThat(file.getString(form.formatted(end) + ".screen"), equalTo(screen));
    }

    @Given(
            "the request form asks {string} on the screen {string}, and {string} on the screen {string}, which cannot be before {string}")
    public void theRequestFormAsksAPeriodOnTwoScreens(
            String start, String screen, String end, String other, String startAgain) {
        Map<String, Object> first = on(screen, field(start, "date-time", true, List.of()));
        designer.requestFields().add(first);
        designer.requestFields().add(after(first, on(other, field(end, "date-time", true, List.of()))));
        designer.saveDraft();
    }

    @When("she opens the name of the workflow")
    public void sheOpensTheNameOfTheWorkflow() {
        designer.act();
        screen().signInAs("Sofia Almeida");
        screen().openDraft(designer.draftId(), "ident");
    }

    @Then("its code is {string}")
    public void itsCodeIs(String code) {
        assertThat(screen().workflowCode()).hasValue(code);
    }

    @Given("the workflow {string} was created")
    public void anotherWorkflowWasCreated(String name) {
        designer.createAnother(name);
    }

    @Then("she is told that {string} already has the code {string}")
    public void sheIsToldThatAlreadyHasTheCode(String name, String code) {
        assertThat(screen().codeNote()).containsText("O código " + code + " já é de");
        assertThat(screen().codeNote()).containsText("«" + name + "»");
    }

    @Given("she gives the workflow the code {string}")
    public void sheGivesTheWorkflowTheCode(String code) {
        designer.giveCode(code);
    }

    @Then("the workflow's file has the code {string}")
    public void theWorkflowsFileHasTheCode(String code) {
        designer.asSofia()
                .get("/api/designer/drafts/" + designer.draftId() + "/specification")
                .then()
                .statusCode(200)
                .body("code", equalTo(code));
    }

    /** The question, on the screen with this title */
    private static Map<String, Object> on(String screen, Map<String, Object> field) {
        field.put("screen", screen);
        return field;
    }

    /** The question, the end of a period that starts at this one: it cannot be before it */
    private static Map<String, Object> after(Map<String, Object> start, Map<String, Object> field) {
        field.put("after", start.get("id"));
        return field;
    }

    /** The fields of a review step, as the browser holds them, adding the step, complete, if the path does not have it */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> reviewerFields(String step) {
        designer.completeStep(step);
        Map<String, Object> held = designer.stepNamed(step);
        if (!(held.get("fields") instanceof ArrayList)) {
            Object fields = held.get("fields");
            held.put(
                    "fields", fields == null ? new ArrayList<>() : new ArrayList<>((List<Map<String, Object>>) fields));
        }
        return (List<Map<String, Object>>) held.get("fields");
    }

    private static String stepPath(String name) {
        return "steps.find { it.name == '%s' }".formatted(name);
    }

    private void openTheForm() {
        screen().signInAs("Sofia Almeida");
        screen().openDraft(designer.draftId(), "campos");
    }

    private DesignerScreen screen() {
        return designer.screen();
    }

    static Map<String, Object> field(String label, String type, boolean required, List<String> options) {
        Map<String, Object> field = new HashMap<>();
        field.put("id", UUID.randomUUID().toString());
        field.put("label", label);
        field.put("type", type);
        field.put("required", required);
        field.put("options", options);
        return field;
    }
}
