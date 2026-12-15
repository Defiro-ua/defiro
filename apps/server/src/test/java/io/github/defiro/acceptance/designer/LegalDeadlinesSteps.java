package io.github.defiro.acceptance.designer;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * UC06: the legal deadline of each step, in working days. The draft, Sofia's session and the browser
 * are the scenario's own, kept by {@link CreateWorkflowSteps}. "The step ... has no deadline" reads
 * the same as a Given and as a Then: it builds what it says before any When, and checks it after.
 */
public class LegalDeadlinesSteps {

    @Autowired
    CreateWorkflowSteps designer;

    @Given("the step {string} has no deadline")
    public void theStepHasNoDeadline(String step) {
        if (!designer.acted()) {
            setDeadline(step, null);
            return;
        }
        designer.loadDraft()
                .then()
                .body("steps.name", hasItem(step))
                .body("steps.find { it.name == '%s' }.deadline".formatted(step), nullValue());
    }

    @Given("the step {string} has a deadline of {int} working days")
    public void theStepHasADeadlineOf(String step, int deadline) {
        setDeadline(step, deadline);
    }

    @Given("she is setting the deadline of {string}")
    public void sheIsSettingTheDeadlineOf(String step) {
        setDeadline(step, null);
        openTheDeadlineOf(step);
    }

    @When("she opens the deadline of {string}")
    public void sheOpensTheDeadlineOf(String step) {
        designer.act();
        openTheDeadlineOf(step);
    }

    @Then("the deadline is empty, with the help {string}")
    public void theDeadlineIsEmptyWithTheHelp(String help) {
        assertThat(screen().deadline()).hasValue("");
        assertThat(screen().help(help)).isVisible();
    }

    @When("she types a deadline of {int} working days")
    public void sheTypesADeadlineOf(int deadline) {
        designer.act();
        screen().deadline().pressSequentially(String.valueOf(deadline));
    }

    @Then("she is told straight away {string}")
    public void sheIsToldStraightAway(String message) {
        assertThat(screen().fieldError(message)).isVisible();
        assertThat(screen().deadline()).isFocused();
    }

    @When("she opens the summary of the workflow")
    public void sheOpensTheSummaryOfTheWorkflow() {
        designer.act();
        screen().signInAs("Sofia Almeida");
        screen().openDraft(designer.draftId(), "rever");
    }

    @Then("the summary shows a total deadline of {int} working days")
    public void theSummaryShowsATotalDeadlineOf(int total) {
        assertThat(screen().question()).containsText("Confira o workflow antes de o criar");
        assertThat(screen().content()).containsText(Pattern.compile("Prazo total\\D*" + total + " dias úteis"));
    }

    /** The step with this deadline and every other answer, added to the path if it is not there yet */
    private void setDeadline(String name, Integer deadline) {
        designer.theWorkflowIsComplete();
        designer.completeStep(name);
        designer.stepNamed(name).put("deadline", deadline);
        designer.saveDraft();
    }

    private void openTheDeadlineOf(String step) {
        screen().signInAs("Sofia Almeida");
        screen().openDraft(designer.draftId(), "pp:" + designer.stepNamed(step).get("id"));
    }

    private DesignerScreen screen() {
        return designer.screen();
    }
}
