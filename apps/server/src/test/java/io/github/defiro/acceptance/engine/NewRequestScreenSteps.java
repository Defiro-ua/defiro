package io.github.defiro.acceptance.engine;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.github.defiro.acceptance.SettableClock;
import io.github.defiro.acceptance.WebBrowser;
import io.github.defiro.spec.FieldSpecification;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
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

    private WebBrowser browser;
    private Page page;
    private RequestFormScreen form;
    // What the NIF and IBAN read once typed
    private String nif;
    private String iban;

    @Autowired
    SettableClock clock;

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
        startsOnTheScreen(person, "Ajudas de custo");
        form.answerUpTo("NIF", NewRequestSteps.example());
        form.answer(field("NIF"), nif);
        this.nif = form.textbox().inputValue();
        form.next();
        form.on("IBAN");
        form.answer(field("IBAN"), iban);
        this.iban = form.textbox().inputValue();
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
        form.answerAll(NewRequestSteps.example());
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

    // As the requester does: «Novo pedido», then «Iniciar pedido» on the workflow
    private void startsOnTheScreen(String person, String workflow) {
        browser.signIn(person);
        page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Novo pedido"))
                .click();
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Iniciar pedido de " + workflow))
                .click();
        page.waitForURL("**/novo-pedido/*");
    }

    private static FieldSpecification field(String label) {
        return RequestSteps.FORM.stream()
                .filter(field -> field.label().equals(label))
                .findFirst()
                .orElseThrow();
    }
}
