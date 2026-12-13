package io.github.defiro.acceptance.engine;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.github.defiro.acceptance.SettableClock;
import io.github.defiro.acceptance.WebBrowser;
import io.github.defiro.spec.FieldSpecification;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.assertj.core.api.Assertions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/**
 * The {@code @browser} scenarios of UC13, in a real browser on the web app: the requester signs in as
 * in UC01, starts the request from «Novo pedido» and answers it screen by screen. Everything is found
 * by its role and accessible name, as a screen reader finds it.
 */
public class NewRequestScreenSteps {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final String WORKFLOW = "Ajudas de custo";

    private WebBrowser browser;
    private Page page;
    private RequestFormScreen form;
    // What the NIF and IBAN read once typed
    private String nif;
    private String iban;
    // Who fills in the form, and the reference of the request they left
    private String person;
    private String started;

    @Autowired
    SettableClock clock;

    @Autowired
    NewRequestSteps newRequests;

    // The port of the server under test, which also serves the web app
    @Value("${local.server.port}")
    int port;

    @Before("@UC13 and @browser")
    public void openTheBrowser() {
        browser = WebBrowser.open(port);
        page = browser.page();
        form = new RequestFormScreen(page);
    }

    @After("@UC13 and @browser")
    public void closeTheBrowser() {
        browser.close();
    }

    @When("{person} types the NIF {string} and the IBAN {string}")
    public void typesTheNifAndTheIban(String person, String nif, String iban) {
        startsOnTheScreen(person, WORKFLOW);
        form.on("Os seus dados");
        form.answer(field("NIF"), nif);
        this.nif = form.textbox("NIF").inputValue();
        form.answer(field("IBAN"), iban);
        this.iban = form.textbox("IBAN").inputValue();
    }

    @Then("the NIF reads {string}")
    public void theNifReads(String expected) {
        Assertions.assertThat(nif).isEqualTo(expected);
    }

    @Then("the IBAN reads {string}")
    public void theIbanReads(String expected) {
        Assertions.assertThat(iban).isEqualTo(expected);
    }

    @When("{person} starts a request for {string} on {word} and submits it")
    public void startsARequestOnAndSubmitsIt(String person, String workflow, String day) {
        clock.setDay(LocalDate.parse(day, DAY));
        startsOnTheScreen(person, workflow);
        form.answerAll(answers());
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Submeter pedido"))
                .click();
        page.waitForURL("**/caixa-de-tarefas");
    }

    @Then("she sees the notice «{}» with {string}")
    public void seesTheNoticeWith(String title, String text) {
        // Its title, as ReviewScreenSteps finds it: the status itself has no box of its own, and the
        // title is followed by what screen readers also read
        Locator notice = page.getByRole(AriaRole.STATUS).getByText(Pattern.compile("^" + title));
        assertThat(notice).isVisible();
        assertThat(notice).containsText(text);
    }

    // ——— the screens of the form

    @Then("she sees «{}» and a progress bar")
    public void seesTheStepAndAProgressBar(String step) {
        opensTheRequestStarted();
        assertThat(form.heading()).containsText(step);
        // Decorative: screen readers read the step. One of eight is 13%
        assertThat(page.locator("header + div > div")).hasAttribute("style", Pattern.compile("width: 13%"));
    }

    @Then("the steps are {}")
    public void theStepsAre(String quoted) {
        List<String> steps = Pattern.compile("\"([^\"]+)\"")
                .matcher(quoted)
                .results()
                .map(step -> step.group(1))
                .toList();
        Assertions.assertThat(steps.subList(0, steps.size() - 1)).isEqualTo(RequestFormScreen.screens());
        form.answerAll(answers());
        assertThat(page.locator("form")).containsText("Passo " + steps.size() + " de " + steps.size());
        assertThat(page.locator("form")).containsText(steps.getLast());
    }

    @Then("{string} and {string} have an asterisk")
    public void haveAnAsterisk(String one, String other) {
        opensTheRequestStarted();
        assertThat(form.label(one)).containsText("*");
        assertThat(form.label(other)).containsText("*");
    }

    @Then("{string}, which {string} depends on, has an asterisk")
    public void whichDependsOnHasAnAsterisk(String start, String end) {
        form.answerUpTo("Datas", answers());
        assertThat(form.label(start)).containsText("*");
        assertThat(form.group(end)).isVisible();
    }

    @Then("the steps {string} and {string} say «\\(opcional)»")
    public void theStepsSayOptional(String one, String other) {
        for (String title : RequestFormScreen.screens()
                .subList(2, RequestFormScreen.screens().size())) {
            form.on(title);
            boolean optional = title.equals(one) || title.equals(other);
            assertThat(form.heading()).containsText(optional ? title + " (opcional)" : title);
            if (!optional) {
                assertThat(form.heading()).not().containsText("(opcional)");
            }
            form.answerThis(title, answers());
            form.next();
        }
    }

    @Given("{person} is on the step «{}»")
    public void isOnTheStep(String person, String step) {
        startsOnTheScreen(person, WORKFLOW);
        form.answerUpTo(step, answers());
    }

    @Given("{person} is on the step «{}» without {string}")
    public void isOnTheStepWithout(String person, String step, String label) {
        isOnTheStep(person, step);
        Map<String, String> others = answers();
        others.remove(label);
        form.answerThis(step, others);
    }

    @Given("{person} answered the step «{}»")
    public void answeredTheStep(String person, String step) {
        isOnTheStep(person, step);
        form.answerThis(step, answers());
    }

    @Given("{person} answered {string} {string} on the step «{}» and moved on to «{}»")
    public void answeredAndMovedOn(String person, String label, String answer, String step, String next) {
        Map<String, String> answers = answers();
        answers.put(label, answer);
        startsOnTheScreen(person, WORKFLOW);
        form.answerUpTo(next, answers);
    }

    @Given("{person} answered every step and is on «Rever e submeter»")
    public void answeredEveryStep(String person) {
        startsOnTheScreen(person, WORKFLOW);
        form.answerAll(answers());
    }

    @When("^she chooses «(Continuar|Anterior)»$")
    public void chooses(String name) {
        form.button(name).click();
    }

    @When("^she chooses «Sair»$")
    public void leaves() {
        started = page.url().substring(page.url().lastIndexOf('/') + 1);
        page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName(Pattern.compile("^Sair")))
                .click();
    }

    @When("she presses Enter")
    public void pressesEnter() {
        page.keyboard().press("Enter");
    }

    @When("she chooses «Alterar» on {string}")
    public void choosesToChange(String part) {
        form.button("Alterar " + part).click();
    }

    @Then("she stays on «{}» and reads {string}")
    public void staysOnAndReads(String step, String message) {
        assertThat(page.getByRole(AriaRole.ALERT)).containsText(message);
        assertThat(form.heading()).containsText(step);
    }

    @Then("next to {string} she reads {string}")
    public void nextToSheReads(String label, String message) {
        assertThat(form.date(label)).hasAccessibleDescription(message);
        assertThat(page.getByText(message, new Page.GetByTextOptions().setExact(true)))
                .isVisible();
    }

    @Then("the focus is on {string}")
    public void theFocusIsOn(String label) {
        assertThat(form.date(label)).isFocused();
    }

    @Then("^she is on the step «([^»]+)»$")
    public void isOn(String step) {
        form.on(step);
    }

    @Then("she is on «{}» and {string} still reads {string}")
    public void isOnAndStillReads(String step, String label, String answer) {
        form.on(step);
        assertThat(form.textbox(label)).hasValue(answer);
    }

    @Then("she is on «{}», with the button «{}»")
    public void isOnWithTheButton(String step, String button) {
        form.on(step);
        assertThat(form.button(button)).isVisible();
    }

    @Then("she is back on «Novo pedido» and nothing was submitted")
    public void isBackAndNothingWasSubmitted() {
        page.waitForURL("**/novo-pedido");
        // A request is only shown once it is submitted
        Assertions.assertThat(newRequests
                        .as(person)
                        .get("/api/engine/procedures/" + started)
                        .statusCode())
                .isEqualTo(404);
        Assertions.assertThat(newRequests
                        .as(person)
                        .get("/api/engine/procedures/" + started + "/form")
                        .statusCode())
                .as("the request left is still hers to submit")
                .isEqualTo(200);
    }

    @Then("{string} and {string} each take a date as dd\\/mm\\/aaaa, with a calendar button, and a time as hh:mm")
    public void eachTakeADateAndATime(String one, String other) {
        for (String label : List.of(one, other)) {
            assertThat(form.group(label)).containsText("dd/mm/aaaa");
            assertThat(form.group(label)).containsText("hh:mm");
            assertThat(form.group(label)
                            .getByRole(
                                    AriaRole.BUTTON,
                                    new Locator.GetByRoleOptions()
                                            .setName("Escolher a data de " + label.toLowerCase(Locale.ROOT)
                                                    + " no calendário")))
                    .isVisible();
        }
        // Typed as digits only, and read as a date and a time
        form.date(one).pressSequentially("10112026");
        form.time(one).pressSequentially("1940");
        assertThat(form.date(one)).hasValue("10/11/2026");
        assertThat(form.time(one)).hasValue("19:40");
    }

    @Then("a {string} before the {string} is flagged as soon as she leaves the field, before «Continuar»")
    public void isFlaggedAsSoonAsSheLeaves(String end, String start) {
        form.date(end).pressSequentially("08112026");
        form.time(end).pressSequentially("0730");
        String message = "«" + end + "» não pode ser antes de «" + start + "».";
        assertThat(page.getByText(message)).isHidden();
        form.time(end).blur();
        assertThat(page.getByText(message)).isVisible();
    }

    // The request a step started through the API, on her screen
    private void opensTheRequestStarted() {
        person = newRequests.requester();
        browser.signIn(person);
        page.navigate("/novo-pedido/" + newRequests.reference());
        form.on(RequestFormScreen.screens().getFirst());
    }

    private void startsOnTheScreen(String person, String workflow) {
        this.person = person;
        browser.signIn(person);
        form.start(workflow);
    }

    /** The example's answers, and on the screen the certificate it needs (UC15). */
    static Map<String, String> answers() {
        Map<String, String> answers = new HashMap<>(NewRequestSteps.example());
        answers.put("Certificado de presença", "certificado_presenca.pdf");
        return answers;
    }

    private static FieldSpecification field(String label) {
        return RequestSteps.FORM.stream()
                .filter(field -> field.label().equals(label))
                .findFirst()
                .orElseThrow();
    }
}
