package io.github.defiro.acceptance.designer;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.FilePayload;
import io.github.defiro.acceptance.WebBrowser;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * The web app as the Workflow Manager sees it in the browser: the side menu and the «Criar workflow»
 * designer. Everything is found by its role and accessible name, as a screen reader finds it.
 */
final class DesignerScreen implements AutoCloseable {

    private final WebBrowser browser;
    private final Page page;
    private boolean signedIn;

    DesignerScreen(int port) {
        browser = WebBrowser.open(port);
        page = browser.page();
    }

    void signInAs(String name) {
        if (!signedIn) {
            browser.signIn(name);
            signedIn = true;
        }
    }

    /** The links of the side menu, in order, without the skip link */
    Locator menu() {
        return page.getByRole(AriaRole.NAVIGATION, new Page.GetByRoleOptions().setName("Menu principal"))
                .locator("a:not(.skip-link)");
    }

    void openMenuItem(String item) {
        menu().getByText(item, new Locator.GetByTextOptions().setExact(true)).click();
    }

    /** Opens a draft in the designer, on a given screen (such as percurso), or on its first one */
    void openDraft(String id, String screen) {
        page.navigate("/workflows/criar/" + id + (screen == null ? "" : "?ecra=" + screen));
        question().waitFor();
    }

    /** The question of the screen that is open */
    Locator question() {
        return page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setLevel(2));
    }

    Locator kicker(String text) {
        return page.getByText(text, new Page.GetByTextOptions().setExact(true));
    }

    Locator workflowName() {
        return page.getByLabel(Pattern.compile("^Nome do workflow"));
    }

    void goOn() {
        page.locator("#btn-continuar").click();
    }

    void goBack() {
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Anterior"))
                .click();
    }

    void moveUp(String step) {
        button("Mover «" + step + "» para cima").click();
    }

    void remove(String step) {
        button("Remover o passo «" + step + "»").click();
    }

    /** Adds the final validation, if the path offers it: once there is one, it no longer does */
    void addFinalValidation() {
        Locator add = page.getByRole(
                AriaRole.BUTTON, new Page.GetByRoleOptions().setName(Pattern.compile("^Validação final")));
        if (add.count() > 0) {
            add.click();
        }
    }

    /** The steps of the path: on the path screen, or «O percurso até agora» beside a step's screen */
    Locator path() {
        return page.locator("ol[aria-label='Passos do percurso'] h3, aside li");
    }

    /** In «Workflows», «Carregar ficheiro» with this file: the designer opens it to review */
    void loadWorkflowFile(String json) {
        page.navigate("/workflows");
        page.getByLabel("Carregar ficheiro")
                .setInputFiles(
                        new FilePayload("workflow.json", "application/json", json.getBytes(StandardCharsets.UTF_8)));
        question().waitFor();
    }

    /** The entry of a workflow in «Workflows», once there */
    Locator workflow(String name) {
        page.waitForURL("**/workflows");
        return page.getByRole(AriaRole.LIST, new Page.GetByRoleOptions().setName("Workflows"))
                .getByRole(AriaRole.LISTITEM)
                .filter(new Locator.FilterOptions().setHasText(name));
    }

    // ——— who handles each step (UC05)

    /** «Revisão» under «Acrescentar um passo no fim»: the designer opens the new step's first screen */
    void addReview() {
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName(Pattern.compile("^Revisão")))
                .click();
        question().waitFor();
    }

    Locator stepName() {
        return page.getByLabel(Pattern.compile("^Nome do passo"));
    }

    /** The cards of «Quem trata este passo?» */
    Locator handlers() {
        return page.getByRole(
                        AriaRole.GROUP, new Page.GetByRoleOptions().setName(Pattern.compile("^Quem trata este passo")))
                .getByRole(AriaRole.RADIO);
    }

    /** A card of «Quem trata este passo?», by the group's name: it reads the name, then its note */
    Locator handler(String name) {
        return handlers()
                .and(page.getByRole(
                        AriaRole.RADIO, new Page.GetByRoleOptions().setName(Pattern.compile("^" + name + " [A-Z]"))));
    }

    /** «Vê o NIF e o IBAN por inteiro», on a step's screen (pending alterations §2.3) */
    Locator seesInFull() {
        return page.getByLabel(Pattern.compile("^Vê o NIF e o IBAN por inteiro"));
    }

    Locator fieldError(String message) {
        return page.locator(".error-line").filter(new Locator.FilterOptions().setHasText(message));
    }

    /** A step of the path screen, by its name */
    Locator pathStep(String name) {
        return page.getByRole(
                AriaRole.ARTICLE, new Page.GetByRoleOptions().setName(Pattern.compile(": " + name + "$")));
    }

    // ——— the legal deadline of each step (UC06)

    Locator deadline() {
        return page.getByLabel(Pattern.compile("^Prazo legal"));
    }

    Locator help(String text) {
        return page.getByText(text);
    }

    /** Everything on the screen that is open */
    Locator content() {
        return page.locator("body");
    }

    // ——— the request form (UC04)

    private Locator formList() {
        return page.getByRole(AriaRole.LIST, new Page.GetByRoleOptions().setName("Campos do formulário"));
    }

    private Locator formFields() {
        return formList().getByRole(AriaRole.LISTITEM);
    }

    /** Every row of the form, the profile's and the questions', in order */
    Locator formRows() {
        return formFields();
    }

    /** The titles of the form's screens, in order (#95) */
    Locator screenTitles() {
        return formList().getByRole(AriaRole.HEADING);
    }

    /** The questions on the screen with this title, in order */
    Locator questionsOn(String screen) {
        return formList()
                .locator("li[data-screen='" + screen + "']")
                .filter(new Locator.FilterOptions().setHasNotText("Do perfil"));
    }

    /** The row of the question with this label: the one that opens it, as another row can name it */
    Locator requesterRow(String label) {
        return requesterRows().filter(new Locator.FilterOptions().setHas(button("Alterar " + label)));
    }

    void moveScreenUp(String screen) {
        button("Mover o ecrã «" + screen + "» para cima").click();
    }

    void addPeriod() {
        button("Acrescentar período").click();
    }

    /** On a question's screen, the title of the screen it is on */
    Locator questionScreen() {
        return page.getByLabel(Pattern.compile("^Ecrã"));
    }

    /** On the name's screen, what is said of a code another workflow has */
    Locator codeNote() {
        return page.locator("#aviso-codigo");
    }

    /** On the name's screen, the workflow's code */
    Locator workflowCode() {
        return page.getByLabel(Pattern.compile("^Código"));
    }

    /** The rows of the form that come from the profile and cannot be changed */
    Locator profileRows() {
        return formFields().filter(new Locator.FilterOptions().setHasText("Do perfil"));
    }

    /** The questions for the requester, in order */
    Locator requesterRows() {
        return formFields().filter(new Locator.FilterOptions().setHasNotText("Do perfil"));
    }

    void addQuestion() {
        button("Acrescentar campo").click();
        question().waitFor();
    }

    void removeQuestion(String label) {
        button("Remover o campo «" + label + "»").click();
    }

    Locator questionLabel() {
        return page.getByLabel(Pattern.compile("^Rótulo"));
    }

    /** The cards of the answer types */
    Locator answerTypes() {
        return page.getByRole(AriaRole.GROUP, new Page.GetByRoleOptions().setName(Pattern.compile("^Tipo de resposta")))
                .getByRole(AriaRole.RADIO);
    }

    /**
     * The card of an answer type, by its name: the card reads its name, then its example, which
     * starts with a capital, so «Data» is not «Data e hora». Playwright reads the pattern as
     * JavaScript: no Pattern.quote, which no answer type needs
     */
    Locator answerType(String name) {
        return answerTypes()
                .and(page.getByRole(
                        AriaRole.RADIO,
                        new Page.GetByRoleOptions().setName(Pattern.compile("^" + name + " [A-ZÁÉÍÓÚ]"))));
    }

    Locator mandatory() {
        return page.getByRole(
                AriaRole.CHECKBOX, new Page.GetByRoleOptions().setName(Pattern.compile("^Resposta obrigatória")));
    }

    /** In «Rever e criar», the row of «Percurso» for this step: its handler, deadline, reasons and fields */
    Locator reviewOfStep(String step) {
        return page.locator("section[aria-labelledby='rv-percurso'] .contents")
                .filter(new Locator.FilterOptions().setHasText(step));
    }

    private Locator button(String name) {
        return page.getByRole(
                AriaRole.BUTTON, new Page.GetByRoleOptions().setName(name).setExact(true));
    }

    @Override
    public void close() {
        browser.close();
    }
}
