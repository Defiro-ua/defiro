package io.github.defiro.acceptance.engine;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.pt.Dado;
import io.cucumber.java.pt.E;
import io.cucumber.java.pt.Então;
import io.cucumber.java.pt.Quando;
import io.github.defiro.acceptance.WebBrowser;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.assertj.core.api.Assertions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/**
 * The {@code @browser} scenarios of UC22, in a real browser on the web app: the reviewer signs in as in
 * UC01, opens the request from the inbox with «Rever», and closes it from there. Everything is found by its
 * role and accessible name, as a screen reader finds it; red and bold are read from the computed style,
 * the hidden «Atenção:» from the text only screen readers read, and the focus from the page's active element.
 * The requests are the Background's, through the API (ValidacaoFinalSteps).
 */
public class ValidacaoFinalScreenSteps {

    private static final String MISMATCH = "Não coincide com a deslocação";

    private WebBrowser browser;

    /** Whether a UC22 @browser scenario opened this browser. */
    boolean open() {
        return browser != null;
    }

    private Page page;
    private String reference;

    @Autowired
    ValidacaoFinalSteps api;

    // The port of the server under test, which also serves the web app
    @Value("${local.server.port}")
    int port;

    @Before("@UC22 and @browser")
    public void openTheBrowser() {
        browser = WebBrowser.open(port);
        page = browser.page();
    }

    @After("@UC22 and @browser")
    public void closeTheBrowser() {
        browser.close();
    }

    // The checks and the labels

    // «Rever» in the inbox: it takes the task if the person has not, and opens the request
    // «{person} revê o pedido {string}», shared with UC25: HistoricoEcraSteps hands it UC22's scenarios
    public void reve(String person, String reference) {
        this.reference = reference;
        api.focusOn(reference);
        browser.signIn(person);
        page.getByRole(
                        AriaRole.BUTTON,
                        new Page.GetByRoleOptions().setName(Pattern.compile("^Rever\\s*o pedido " + reference + " ")))
                .click();
        decision().waitFor();
    }

    @Então("a verificação {string} aparece a vermelho e a negrito, com «Atenção:»")
    public void aVerificacaoAparecePerigosa(String message) {
        Locator item = check(message);
        assertThat(item).isVisible();
        Locator line = item.locator("> span").first();
        // Red is the page's error colour, whatever it is in the theme the page is in
        Map<?, ?> style = (Map<?, ?>) line.evaluate("el => {"
                + " const probe = document.createElement('span');"
                + " probe.style.color = 'var(--color-error)';"
                + " document.body.append(probe);"
                + " const error = getComputedStyle(probe).color;"
                + " probe.remove();"
                + " const style = getComputedStyle(el);"
                + " return { weight: Number(style.fontWeight), color: style.color, error: error }; }");
        Assertions.assertThat(((Number) style.get("weight")).intValue())
                .as("the font weight of «%s»", message)
                .isGreaterThanOrEqualTo(700);
        Assertions.assertThat(style.get("color"))
                .as("the colour of «%s»", message)
                .isEqualTo(style.get("error"));
        // For screen readers, and so that the colour is not all that says it
        assertThat(item.locator(".sr-only")).hasText(Pattern.compile("^Atenção:\\s*$"));
    }

    @E("o campo {string} tem a etiqueta vermelha «Não coincide com a deslocação»")
    public void oCampoTemAEtiqueta(String label) {
        Locator tag = row(label).getByText(MISMATCH);
        assertThat(tag).isVisible();
        Map<?, ?> style = (Map<?, ?>) tag.evaluate("el => {"
                + " const probe = document.createElement('span');"
                + " probe.style.backgroundColor = 'var(--color-error)';"
                + " document.body.append(probe);"
                + " const error = getComputedStyle(probe).backgroundColor;"
                + " probe.remove();"
                + " return { background: getComputedStyle(el).backgroundColor, error: error }; }");
        Assertions.assertThat(style.get("background")).as("the label's colour").isEqualTo(style.get("error"));
    }

    @E("o campo {string} não tem a etiqueta")
    public void oCampoNaoTemAEtiqueta(String label) {
        // The row is there, so that nothing is missing only because the page has not loaded
        assertThat(row(label)).isVisible();
        assertThat(row(label).getByText(MISMATCH)).hasCount(0);
    }

    @Então("nenhum campo tem a etiqueta «Não coincide com a deslocação»")
    public void nenhumCampoTemAEtiqueta() {
        assertThat(page.getByRole(AriaRole.REGION, new Page.GetByRoleOptions().setName("Dados do pedido")))
                .isVisible();
        assertThat(page.getByText(MISMATCH)).hasCount(0);
    }

    // The confirmation of the dates

    @Então("vê «Verifiquei o certificado e aceito as datas como estão», obrigatório")
    public void veAConfirmacaoObrigatoria() {
        Locator box = page.getByRole(
                AriaRole.CHECKBOX,
                new Page.GetByRoleOptions()
                        .setName(Pattern.compile("^Verifiquei o certificado e aceito as datas como estão")));
        assertThat(box).isVisible();
        assertThat(box).hasJSProperty("required", true);
    }

    @E("vê {string}")
    public void ve(String text) {
        assertThat(page.getByText(text, new Page.GetByTextOptions().setExact(true)))
                .isVisible();
    }

    @Quando("{person} escolhe «Validar e fechar» no pedido {string} sem confirmar as datas")
    public void escolheSemConfirmar(String person, String reference) {
        escolhe(person, reference);
    }

    @Quando("{person} escolhe «Validar e fechar» no pedido {string}")
    public void escolhe(String person, String reference) {
        reve(person, reference);
        page.locator("#btn-fechar").click();
    }

    @Então("vê o erro «{}» junto à confirmação")
    public void veOErroJuntoAConfirmacao(String text) {
        assertThat(page.locator("#conf-erro")).hasText(text);
    }

    @Então("vê o erro «{}» junto à caixa das datas")
    public void veOErroJuntoACaixaDasDatas(String text) {
        veOErroJuntoAConfirmacao(text);
    }

    @E("a confirmação fica em foco")
    public void aConfirmacaoFicaEmFoco() {
        assertThat(page.locator("#conf-datas")).isFocused();
    }

    // The dialog

    @Então("vê a confirmação «Validar e fechar o procedimento?»")
    public void veAConfirmacao() {
        assertThat(dialog()).isVisible();
        assertThat(dialog()).hasAccessibleName("Validar e fechar o procedimento?");
    }

    @Então("não vê a confirmação «Validar e fechar o procedimento?»")
    public void naoVeAConfirmacao() {
        assertThat(dialog()).hasCount(0);
    }

    @E("lê {string}")
    public void le(String text) {
        assertThat(dialog()).containsText(text);
    }

    @E("tem «Cancelar» e «Validar e fechar», com o foco em «Cancelar»")
    public void temOsBotoes() {
        assertThat(dialog().getByRole(AriaRole.BUTTON)).hasText(new String[] {"Cancelar", "Validar e fechar"});
        assertThat(dialogButton("Cancelar")).isFocused();
    }

    @Dado("que {person} escolheu «Validar e fechar» no pedido {string}")
    public void escolheu(String person, String reference) {
        escolhe(person, reference);
        assertThat(dialog()).isVisible();
    }

    @Quando("escolhe «Cancelar»")
    public void escolheCancelar() {
        dialogButton("Cancelar").click();
    }

    @Então("volta ao pedido {string}, em «Validar e fechar»")
    public void voltaAoPedido(String reference) {
        assertThat(dialog()).hasCount(0);
        assertThat(page).hasURL(Pattern.compile(".*/pedidos/" + reference + "$"));
        // The focus goes back to the button that opened the dialog
        assertThat(page.locator("#btn-fechar")).isFocused();
    }

    @Quando("confirma com «Validar e fechar»")
    public void confirma() {
        dialogButton("Validar e fechar").click();
    }

    @Quando("{person} escolhe «Validar e fechar» no pedido {string} e confirma")
    public void escolheEConfirma(String person, String reference) {
        escolhe(person, reference);
        confirma();
    }

    // The notice

    @Então("volta à caixa de tarefas com o aviso «Procedimento fechado»")
    public void voltaComOAviso() {
        assertThat(page).hasURL(Pattern.compile(".*/caixa-de-tarefas$"));
        assertThat(notice()).containsText("Procedimento fechado");
    }

    @E("o aviso diz {string}")
    public void oAvisoDiz(String text) {
        assertThat(notice()).containsText(text);
    }

    @E("o aviso oferece «Ver documento» e não oferece «Desfazer»")
    public void oAvisoOferece() {
        assertThat(notice().getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Ver documento")))
                .isVisible();
        assertThat(page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Desfazer")))
                .hasCount(0);
    }

    // The decision buttons

    @Então("^os botões de decisão são «([^»]+)», «([^»]+)» e «([^»]+)», com «([^»]+)» como principal$")
    public void osBotoesSao(String first, String second, String last, String main) {
        List<String> expected = List.of(first, second, last);
        Locator buttons = decision().getByRole(AriaRole.BUTTON);
        Assertions.assertThat(
                        buttons.allInnerTexts().stream().map(String::strip).toList())
                .containsExactlyElementsOf(expected);
        // The main button is the one in the brand's colour; the others are secondary
        for (int k = 0; k < buttons.count(); k++) {
            Assertions.assertThat(buttons.nth(k).getAttribute("class").contains("bg-brand"))
                    .as("«%s» is the main button", expected.get(k))
                    .isEqualTo(expected.get(k).equals(main));
        }
    }

    @E("por baixo de «Validar e fechar» lê {string}")
    public void porBaixoLe(String text) {
        Locator below = page.locator("#btn-fechar").locator("xpath=../following-sibling::p[1]");
        assertThat(below).hasText(text);
    }

    @E("não há «Aprovar»")
    public void naoHaAprovar() {
        assertThat(page.getByRole(
                        AriaRole.BUTTON,
                        new Page.GetByRoleOptions().setName("Aprovar").setExact(true)))
                .hasCount(0);
    }

    // What the page has

    private Locator decision() {
        return page.getByRole(AriaRole.GROUP, new Page.GetByRoleOptions().setName("Decisão"));
    }

    private Locator dialog() {
        return page.getByRole(AriaRole.DIALOG);
    }

    private Locator dialogButton(String name) {
        return dialog().getByRole(
                        AriaRole.BUTTON,
                        new Locator.GetByRoleOptions().setName(name).setExact(true));
    }

    private Locator notice() {
        // The page has more than one live region; the notice is the one with the title
        return page.getByRole(AriaRole.STATUS).filter(new Locator.FilterOptions().setHasText("Procedimento fechado"));
    }

    // The check with this message, in the list of the automatic checks
    private Locator check(String message) {
        return page.getByRole(AriaRole.LIST, new Page.GetByRoleOptions().setName("Verificações automáticas"))
                .getByRole(AriaRole.LISTITEM)
                .filter(new Locator.FilterOptions().setHasText(message));
    }

    // An answer of «Dados do pedido», with all that is next to it
    private Locator row(String label) {
        return page.getByRole(AriaRole.REGION, new Page.GetByRoleOptions().setName("Dados do pedido"))
                .locator("dl > div")
                .filter(new Locator.FilterOptions()
                        .setHas(page.locator("dt").getByText(label, new Locator.GetByTextOptions().setExact(true))));
    }
}
