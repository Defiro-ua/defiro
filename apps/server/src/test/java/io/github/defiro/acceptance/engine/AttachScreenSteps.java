package io.github.defiro.acceptance.engine;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.github.defiro.acceptance.WebBrowser;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;

/**
 * The {@code @browser} scenarios of UC15, in a real browser on the web app: the requester signs in as
 * in UC01, starts the request from «Novo pedido» and attaches on the screen of a files question.
 * Everything is found by its role and accessible name, as a screen reader finds it.
 */
public class AttachScreenSteps {

    private WebBrowser browser;
    private Page page;
    private RequestFormScreen form;

    // The port of the server under test, which also serves the web app
    @Value("${local.server.port}")
    int port;

    @Before("@UC15 and @browser")
    public void openTheBrowser() {
        browser = WebBrowser.open(port);
        page = browser.page();
        form = new RequestFormScreen(page);
    }

    @After("@UC15 and @browser")
    public void closeTheBrowser() {
        browser.close();
    }

    @Given("{person} is at «{}» in a request for {string}")
    public void isAtInARequestFor(String person, String question, String workflow) {
        browser.signIn(person);
        form.start(workflow);
        form.answerUpTo(question, NewRequestScreenSteps.answers());
    }

    @When("(s)he attaches {string}")
    public void attaches(String filename) {
        form.attach(filename);
    }

    // «on her screen»: the API steps have «removes the file», and the Designer's «she removes»
    @When("(s)he removes {string} on her/his screen")
    public void removes(String filename) {
        form.remove(filename);
    }

    // One «…» only: UC20's «(s)he sees «…», «…», with «…»» has more
    @Then("^(?:s)?he sees «([^»]+)»$")
    public void sees(String title) {
        // Its title, as ReviewScreenSteps finds it: the status itself has no box of its own
        String escaped = title.replaceAll("[.*+?^${}()|\\[\\]\\\\]", "\\\\$0");
        assertThat(page.getByRole(AriaRole.STATUS).getByText(Pattern.compile("^" + escaped)))
                .isVisible();
    }
}
