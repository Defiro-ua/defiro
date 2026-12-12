package io.github.defiro.acceptance.engine;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.github.defiro.acceptance.WebBrowser;
import java.util.regex.Pattern;
import org.assertj.core.api.Assertions;
import org.springframework.beans.factory.annotation.Value;

/**
 * The {@code @browser} scenarios of UC27, in a real browser on the web app: the person signs in as in
 * UC01, lands on the inbox, and acts from there. Everything is found by its role and accessible
 * name, as a screen reader finds it. The requests are the scenario's, through the API (InboxSteps).
 */
public class InboxScreenSteps {

    private WebBrowser browser;
    private Page page;
    private int clicks;

    // The port of the server under test, which also serves the web app
    @Value("${local.server.port}")
    int port;

    @Before("@UC27 and @browser")
    public void openTheBrowser() {
        browser = WebBrowser.open(port);
        page = browser.page();
    }

    @After("@UC27 and @browser")
    public void closeTheBrowser() {
        browser.close();
    }

    @When("{person} signs in with the browser")
    public void signsInWithTheBrowser(String person) {
        browser.signIn(person);
    }

    // Criterion 3: one click from the inbox

    @When("{person} chooses «Rever» on {string} in the inbox")
    public void choosesRever(String person, String reference) {
        browser.signIn(person);
        clicks = 0;
        click(taskOf(reference)
                .getByRole(
                        AriaRole.BUTTON,
                        new Locator.GetByRoleOptions().setName(Pattern.compile("^Rever\\s*o pedido "))));
    }

    @When("{person} chooses «Corrigir» on {string} in the inbox")
    public void choosesCorrigir(String person, String reference) {
        browser.signIn(person);
        clicks = 0;
        click(taskOf(reference)
                .getByRole(AriaRole.LINK, new Locator.GetByRoleOptions().setName("Corrigir o pedido " + reference)));
    }

    @Then("in one click (s)he is reviewing the request {string}")
    public void inOneClickReviewing(String reference) {
        assertThat(page).hasURL(Pattern.compile(".*/pedidos/" + reference + "$"));
        assertThat(page.getByRole(AriaRole.GROUP, new Page.GetByRoleOptions().setName("Decisão")))
                .isVisible();
        Assertions.assertThat(clicks).as("clicks from the inbox").isEqualTo(1);
    }

    @Then("in one click (s)he is correcting the request {string}")
    public void inOneClickCorrecting(String reference) {
        assertThat(page).hasURL(Pattern.compile(".*/pedidos/" + reference + "/corrigir$"));
        Assertions.assertThat(clicks).as("clicks from the inbox").isEqualTo(1);
    }

    // Criterion 6: back in the inbox after a decision, with its notice

    @When("{person} approves {string} in the browser")
    public void approvesInTheBrowser(String person, String reference) {
        choosesRever(person, reference);
        page.getByRole(
                        AriaRole.BUTTON,
                        new Page.GetByRoleOptions().setName("Aprovar").setExact(true))
                .click();
        page.waitForURL("**/caixa-de-tarefas");
    }

    @Then("(s)he is in the inbox again, with the notice «{}»")
    public void inTheInboxAgain(String text) {
        assertThat(page).hasURL(Pattern.compile(".*/caixa-de-tarefas$"));
        // Playwright runs the pattern in the browser, as JavaScript, which has no \Q…\E quoting
        String escaped = text.replaceAll("[.*+?^${}()|\\[\\]\\\\]", "\\\\$0");
        assertThat(page.getByRole(AriaRole.STATUS).getByText(Pattern.compile("^" + escaped)))
                .isVisible();
    }

    @Then("{string} is no longer in the inbox")
    public void noLongerInTheInbox(String reference) {
        assertThat(taskOf(reference)).hasCount(0);
    }

    // Criterion 7: text and an icon, never colour alone

    @Then("{string} shows «{}» with an icon")
    public void showsWithAnIcon(String reference, String text) {
        iconOf(reference, text);
    }

    @Then("the icon of «{}» on {string} differs from the icon of «{}» on {string}")
    public void iconsDiffer(String oneText, String one, String otherText, String other) {
        Assertions.assertThat(shapeOf(iconOf(one, oneText)))
                .as("an overdue task is told apart by the shape of its icon, not only its colour")
                .isNotEqualTo(shapeOf(iconOf(other, otherText)));
    }

    // The element that shows exactly the text (a chip), and the icon in it: an svg or something
    // hidden from screen readers
    private Locator iconOf(String reference, String text) {
        Locator holder = taskOf(reference).getByText(text, new Locator.GetByTextOptions().setExact(true));
        assertThat(holder).isVisible();
        Locator icon = holder.locator("svg, [aria-hidden=\"true\"]").first();
        assertThat(icon).isAttached();
        return icon;
    }

    private static String shapeOf(Locator icon) {
        return icon.evaluate("icon => icon.tagName.toLowerCase() === 'svg' ? icon.innerHTML : icon.textContent")
                .toString();
    }

    private Locator taskOf(String reference) {
        return page.getByRole(AriaRole.LISTITEM).filter(new Locator.FilterOptions().setHasText(reference));
    }

    private void click(Locator target) {
        target.click();
        clicks++;
    }
}
