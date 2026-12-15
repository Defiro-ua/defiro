package io.github.defiro.acceptance.engine;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import io.cucumber.datatable.DataTable;
import io.cucumber.java.pt.Dado;
import io.cucumber.java.pt.Então;
import io.cucumber.java.pt.Quando;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import org.assertj.core.api.Assertions;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The {@code @browser} scenarios of UC25, on the window ReviewScreenSteps opens: the section «Histórico
 * do pedido» of the request the reviewer took with «Rever». Signing in and «Rever» are ReviewScreenSteps'.
 */
public class HistoricoEcraSteps {

    private static final String SHOW = "Ver histórico";
    private static final String HIDE = "Esconder histórico";

    // The date and time an entry starts with, as the screen writes it (18/11/2026 16:02)
    private static final Pattern DATE_TIME = Pattern.compile("^\\d{2}/\\d{2}/\\d{4}.*");

    @Autowired
    ReviewScreenSteps screen;

    @Autowired
    ValidacaoFinalScreenSteps finalValidationScreen;

    @Quando("{person} revê o pedido {string}")
    public void reveOPedido(String person, String reference) {
        // The same words in UC22's screens, with their own browser
        if (finalValidationScreen.open()) {
            finalValidationScreen.reve(person, reference);
            return;
        }
        screen.reviewsTheRequest(person, reference);
    }

    @Dado("(que ){person} está a rever o pedido {string}")
    public void estaAReverOPedido(String person, String reference) {
        reveOPedido(person, reference);
    }

    @Dado("(que ){person} está a rever o pedido {string}, com o histórico aberto")
    public void estaAReverOPedidoComOHistoricoAberto(String person, String reference) {
        reveOPedido(person, reference);
        button(SHOW).click();
        assertThat(list()).isVisible();
    }

    @Quando("{person} escolhe «Ver histórico»")
    public void escolheVerHistorico(String person) {
        button(SHOW).click();
    }

    @Quando("{person} escolhe «Esconder histórico»")
    public void escolheEsconderHistorico(String person) {
        button(HIDE).click();
    }

    @Então("{person} vê a secção «{}», sem a lista")
    public void veASeccaoSemALista(String person, String heading) {
        assertThat(page().getByRole(
                                AriaRole.HEADING,
                                new Page.GetByRoleOptions().setName(heading).setExact(true)))
                .isVisible();
        assertThat(button(SHOW)).hasAttribute("aria-expanded", "false");
        assertThat(list()).hasCount(0);
    }

    @Então("{person} vê a lista do histórico, e o botão passa a «{}»")
    public void veAListaDoHistorico(String person, String name) {
        assertThat(list()).isVisible();
        assertThat(button(name)).hasAttribute("aria-expanded", "true");
    }

    @Então("a lista do histórico desaparece, e o botão volta a «{}»")
    public void aListaDoHistoricoDesaparece(String name) {
        assertThat(list()).hasCount(0);
        assertThat(button(name)).hasAttribute("aria-expanded", "false");
    }

    // Each entry reads its date and time, then its lines; a reviewer's message, «…», is not a line
    @Então("a lista do histórico mostra, por esta ordem")
    public void aListaDoHistoricoMostraPorEstaOrdem(DataTable lines) {
        assertThat(list()).isVisible();
        List<String> shown = list().getByRole(AriaRole.LISTITEM).allInnerTexts().stream()
                .flatMap(entry -> Arrays.stream(entry.split("\n")))
                .map(String::strip)
                .filter(line -> !line.isEmpty() && !line.startsWith("«"))
                .filter(line -> !DATE_TIME.matcher(line).matches())
                .toList();
        Assertions.assertThat(shown)
                .containsExactlyElementsOf(
                        lines.asMaps().stream().map(row -> row.get("linha")).toList());
    }

    private Page page() {
        return screen.page();
    }

    private Locator section() {
        return page().getByRole(
                        AriaRole.REGION, new Page.GetByRoleOptions().setName(Pattern.compile("^Histórico do pedido")));
    }

    private Locator list() {
        return section().getByRole(AriaRole.LIST);
    }

    private Locator button(String name) {
        return section()
                .getByRole(
                        AriaRole.BUTTON,
                        new Locator.GetByRoleOptions().setName(name).setExact(true));
    }
}
