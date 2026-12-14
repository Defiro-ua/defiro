package io.github.defiro.acceptance.engine;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.FilePayload;
import io.github.defiro.spec.FieldSpecification;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The form of a request in the browser (UC13): the screens of {@link RequestSteps#FORM}, the first
 * with the requester's profile, then the summary. Everything is found by its role and accessible name.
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

    /** The titles of the form's screens, in order, before the summary. */
    static List<String> screens() {
        return RequestSteps.FORM.stream()
                .map(FieldSpecification::screen)
                .distinct()
                .toList();
    }

    /** Answers every screen before the one with this title, and stops on it. */
    void answerUpTo(String screen, Map<String, String> answers) {
        for (String title : screens()) {
            on(title);
            if (title.equals(screen)) {
                return;
            }
            answerThis(title, answers);
            next();
        }
        throw new IllegalArgumentException("The form has no screen «" + screen + "»");
    }

    /** Answers the questions of the screen with this title, which is the one shown. */
    void answerThis(String screen, Map<String, String> answers) {
        RequestSteps.FORM.stream()
                .filter(field -> field.screen().equals(screen))
                .forEach(field -> answer(field, answers.get(field.label())));
    }

    /** Answers every screen and stops on the summary. */
    void answerAll(Map<String, String> answers) {
        answerUpTo(screens().getLast(), answers);
        answerThis(screens().getLast(), answers);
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

    /** Types the answer as a person does, key by key, next to the label of this field. */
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
            case "date" -> date(field.label()).pressSequentially(answer);
            case "date-time" -> {
                String[] dateAndTime = answer.split(" ");
                date(field.label()).pressSequentially(dateAndTime[0]);
                time(field.label()).pressSequentially(dateAndTime[1]);
            }
            case "files" -> attach(answer.split(", "));
            default -> textbox(field.label()).pressSequentially(answer);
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

    /** The text box with this label. */
    Locator textbox(String label) {
        return form().getByRole(AriaRole.TEXTBOX, new Locator.GetByRoleOptions().setName(startsWith(label)));
    }

    /** The label of a question, with its asterisk or «(opcional)». */
    Locator label(String label) {
        return form().locator("label, legend").filter(new Locator.FilterOptions().setHasText(startsWith(label)));
    }

    /** The question with this label that has more than one thing to fill in: a date, or a choice. */
    Locator group(String label) {
        return form().getByRole(AriaRole.GROUP, new Locator.GetByRoleOptions().setName(startsWith(label)));
    }

    Locator date(String label) {
        return group(label).getByRole(AriaRole.TEXTBOX, new Locator.GetByRoleOptions().setName(startsWith("Data")));
    }

    Locator time(String label) {
        return group(label).getByRole(AriaRole.TEXTBOX, new Locator.GetByRoleOptions().setName(startsWith("Hora")));
    }

    Locator button(String name) {
        return page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName(startsWith(name)));
    }

    Locator heading() {
        return page.locator("#passo-titulo");
    }

    private static Pattern startsWith(String name) {
        return Pattern.compile("^" + name);
    }

    private Locator form() {
        return page.locator("form");
    }
}
