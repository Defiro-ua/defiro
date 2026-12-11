package io.github.defiro.acceptance.engine;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.FilePayload;
import io.github.defiro.spec.FieldSpecification;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The form of a request in the browser (UC13), as the web app asks it while the workflow has no form
 * model: «Os seus dados», then one question per screen in the order of {@link RequestSteps#FORM}, then
 * the summary. Everything is found by its role and accessible name.
 */
final class RequestFormScreen {

    private final Page page;

    RequestFormScreen(Page page) {
        this.page = page;
    }

    /** As the requester starts it, once signed in: «Novo pedido», then «Iniciar pedido» on the workflow. */
    void start(String workflow) {
        page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Novo pedido"))
                .click();
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Iniciar pedido de " + workflow))
                .click();
        page.waitForURL("**/novo-pedido/*");
    }

    /** Answers every screen before the question with this label, and stops on it. */
    void answerUpTo(String label, Map<String, String> answers) {
        next();
        for (FieldSpecification field : RequestSteps.FORM) {
            on(field.label());
            if (field.label().equals(label)) {
                return;
            }
            answer(field, answers.get(field.label()));
            next();
        }
        throw new IllegalArgumentException("The form has no question «" + label + "»");
    }

    /** Answers every screen and stops on the summary. */
    void answerAll(Map<String, String> answers) {
        answerUpTo(RequestSteps.FORM.getLast().label(), answers);
        answer(
                RequestSteps.FORM.getLast(),
                answers.get(RequestSteps.FORM.getLast().label()));
        next();
        on("Confira o pedido antes de submeter");
    }

    /**
     * Waits for the screen with this title to settle: on each screen the web app moves the focus to
     * its title, a moment after it shows, so what is typed before then would not reach the field.
     */
    void on(String title) {
        assertThat(heading()).containsText(title);
        assertThat(heading()).isFocused();
    }

    /** Types the answer as a person does, key by key, on the screen of this field. */
    void answer(FieldSpecification field, String answer) {
        if (answer == null) {
            return;
        }
        switch (field.type()) {
            case FieldSpecification.SINGLE_CHOICE ->
                page.getByRole(
                                AriaRole.RADIO,
                                new Page.GetByRoleOptions().setName(answer).setExact(true))
                        .check();
            case "date" -> textbox("^Data").pressSequentially(answer);
            case "date-time" -> {
                String[] dateAndTime = answer.split(" ");
                textbox("^Data").pressSequentially(dateAndTime[0]);
                textbox("^Hora").pressSequentially(dateAndTime[1]);
            }
            case "files" -> attach(answer.split(", "));
            default -> form().getByRole(AriaRole.TEXTBOX).pressSequentially(answer);
        }
    }

    /** Chooses these files on the screen of a files question, and waits until each is attached (UC15). */
    void attach(String... filenames) {
        FilePayload[] files = new FilePayload[filenames.length];
        for (int i = 0; i < filenames.length; i++) {
            files[i] = new FilePayload(filenames[i], "application/octet-stream", SampleFiles.named(filenames[i]));
        }
        page.locator("input[type=file]").setInputFiles(files);
        for (String filename : filenames) {
            assertThat(attached()).containsText(filename);
        }
    }

    /** «Remover» on this file. */
    void remove(String filename) {
        page.getByRole(
                        AriaRole.BUTTON,
                        new Page.GetByRoleOptions()
                                .setName("Remover " + filename)
                                .setExact(true))
                .click();
    }

    /** The files attached to the question of this screen. */
    Locator attached() {
        return page.getByRole(AriaRole.LIST, new Page.GetByRoleOptions().setName("Ficheiros juntos"));
    }

    /** «Continuar», or «Rever o pedido» on the last question. */
    void next() {
        page.getByRole(
                        AriaRole.BUTTON,
                        new Page.GetByRoleOptions().setName(Pattern.compile("^(Continuar|Rever o pedido)$")))
                .click();
    }

    /** The only text box of the screen. */
    Locator textbox() {
        return form().getByRole(AriaRole.TEXTBOX);
    }

    Locator heading() {
        return page.locator("#passo-titulo");
    }

    private Locator textbox(String name) {
        return form().getByRole(AriaRole.TEXTBOX, new Locator.GetByRoleOptions().setName(Pattern.compile(name)));
    }

    private Locator form() {
        return page.locator("form");
    }
}
