package io.github.defiro.acceptance.engine;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.FilePayload;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.github.defiro.acceptance.WebBrowser;
import io.restassured.path.json.JsonPath;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/**
 * The {@code @browser} scenarios of UC20, in a real browser on the web app: the requester signs in as
 * in UC01 and corrects the request from their inbox. Everything is found by its role and accessible
 * name, as a screen reader finds it. The request and its return are the Background's, through the API.
 */
public class CorrectScreenSteps {

    private WebBrowser browser;
    private Page page;
    private String person;

    @Autowired
    RequestSteps requests;

    @Autowired
    NewRequestSteps newRequests;

    // The port of the server under test, which also serves the web app
    @Value("${local.server.port}")
    int port;

    @Before("@UC20 and @browser")
    public void openTheBrowser() {
        browser = WebBrowser.open(port);
        page = browser.page();
    }

    @After("@UC20 and @browser")
    public void closeTheBrowser() {
        browser.close();
    }

    @When("{person} opens her/his inbox")
    public void opensTheInbox(String person) {
        this.person = person;
        browser.signIn(person);
    }

    @Then("(s)he sees «{}», «{}», with «{}»")
    public void seesToCorrect(String title, String mark, String reasons) {
        Locator request = tasks().getByRole(AriaRole.LISTITEM).filter(new Locator.FilterOptions().setHasText(title));
        assertThat(request).containsText(mark);
        assertThat(request).containsText(reasons);
    }

    @When("{person} opens {string} from her/his inbox")
    public void opensFromTheInbox(String person, String reference) {
        opensTheInbox(person);
        tasks().getByRole(AriaRole.LINK, new Locator.GetByRoleOptions().setName("Corrigir o pedido " + reference))
                .click();
        page.waitForURL("**/pedidos/" + reference + "/corrigir");
    }

    @Then("(s)he sees the summary of the request, with «{}» marked to correct")
    public void seesTheSummaryWithMarked(String label) {
        assertThat(heading()).containsText("Corrija o que foi assinalado e reenvie");
        Locator part = partOf(label);
        assertThat(goToTheField(label)).isVisible();
        assertThat(part).containsText(noteOn(label));
        // Only the parts with a note are marked: the others are only to change
        assertThat(summary()
                        .getByRole(
                                AriaRole.BUTTON,
                                new Locator.GetByRoleOptions().setName(Pattern.compile("^Ir para o campo"))))
                .hasCount(1);
    }

    @When("{person} chooses «Ir para o campo» on the note on «{}»")
    public void choosesGoToTheField(String person, String label) {
        opensFromTheInbox(person, requests.reference());
        goToTheField(label).click();
    }

    @Then("(s)he is at the question «{}», with the note beside it")
    public void isAtTheQuestion(String label) {
        assertThat(heading()).containsText(label);
        assertThat(page.locator("form")).containsText(noteOn(label));
    }

    // The correction the return asks for: the return date the note points at, and the certificate
    @When("{person} sends the corrected request {string} again on her/his screen")
    public void sendsTheCorrectedRequestAgain(String person, String reference) {
        opensFromTheInbox(person, reference);
        goToTheField("Regresso").click();
        page.getByRole(AriaRole.TEXTBOX, new Page.GetByRoleOptions().setName(Pattern.compile("^Data")))
                .fill("09/11/2026");
        page.getByRole(AriaRole.TEXTBOX, new Page.GetByRoleOptions().setName(Pattern.compile("^Hora")))
                .fill("19:10");
        button("Guardar e voltar à revisão").click();
        partOf("Certificado de presença")
                .getByRole(
                        AriaRole.BUTTON,
                        new Locator.GetByRoleOptions().setName(Pattern.compile("Certificado de presença$")))
                .click();
        page.locator("input[type=file]")
                .setInputFiles(new FilePayload(
                        "certificado_presenca.pdf", "application/pdf", SampleFiles.named("certificado_presenca.pdf")));
        assertThat(page.getByRole(AriaRole.LIST, new Page.GetByRoleOptions().setName("Ficheiros juntos")))
                .containsText("certificado_presenca.pdf");
        button("Guardar e voltar à revisão").click();
        button("Reenviar pedido").click();
        page.waitForURL("**/caixa-de-tarefas");
    }

    // Only «she»: ReviewScreenSteps has «he sees the notice», in a browser of its own
    @Then("she sees the notice «{}»")
    public void seesTheNotice(String title) {
        // Its title, as ReviewScreenSteps finds it: the status itself has no box of its own, and the
        // title is followed by what screen readers also read. JavaScript has no \Q…\E quoting.
        String escaped = title.replaceAll("[.*+?^${}()|\\[\\]\\\\]", "\\\\$0");
        assertThat(page.getByRole(AriaRole.STATUS).getByText(Pattern.compile("^" + escaped)))
                .isVisible();
    }

    // The note the API gives for this field, as «Nota de <author>: <text>»
    private String noteOn(String label) {
        JsonPath correction = newRequests
                .as(person)
                .get("/api/engine/procedures/" + requests.reference() + "/correction")
                .jsonPath();
        String note = "notes.find { it.field == '%s' }".formatted(RequestSteps.field(label));
        return "Nota de " + correction.getString(note + ".author") + ": " + correction.getString(note + ".text");
    }

    private Locator tasks() {
        return page.getByRole(AriaRole.REGION, new Page.GetByRoleOptions().setName("Tarefas à sua espera"));
    }

    private Locator heading() {
        return page.locator("#passo-titulo");
    }

    private Locator summary() {
        return page.getByRole(AriaRole.LIST, new Page.GetByRoleOptions().setName("O pedido"));
    }

    private Locator partOf(String label) {
        return summary()
                .getByRole(AriaRole.LISTITEM)
                .filter(new Locator.FilterOptions()
                        .setHas(page.getByRole(
                                AriaRole.HEADING,
                                new Page.GetByRoleOptions().setName(label).setExact(true))));
    }

    private Locator goToTheField(String label) {
        return partOf(label)
                .getByRole(
                        AriaRole.BUTTON,
                        new Locator.GetByRoleOptions()
                                .setName("Ir para o campo " + label)
                                .setExact(true));
    }

    private Locator button(String name) {
        return page.getByRole(
                AriaRole.BUTTON, new Page.GetByRoleOptions().setName(name).setExact(true));
    }
}
