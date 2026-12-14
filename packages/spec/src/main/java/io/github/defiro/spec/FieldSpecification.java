package io.github.defiro.spec;

import java.util.List;
import java.util.Set;

/**
 * One question of the request form (UC04). Name, organizational unit and manager are not
 * questions: the Engine always fills them in from the requester's profile.
 *
 * @param type one of {@link #TYPES}
 * @param options the answers to choose from, for a {@link #SINGLE_CHOICE}; empty otherwise
 * @param screen the title of the form's screen the question is on (#95); the questions with the same
 *     title are shown together. Null for a question on a screen of its own, titled by its label
 * @param after for the end of a period (#95), the id of the date it cannot be before: an earlier
 *     question of the same type, on the same screen. Null otherwise
 */
public record FieldSpecification(
        String id, String label, String type, boolean required, List<String> options, String screen, String after) {

    public static final String SINGLE_CHOICE = "single-choice";

    /**
     * The answer types: those the designer shows as cards, then the NIF and the IBAN (UC13), which
     * the Engine checks, digits included, and which a workflow loaded from a file can ask for.
     */
    public static final Set<String> TYPES = Set.of(
            "short-text", "long-text", "number", "date", "date-time", "yes-no", SINGLE_CHOICE, "files", "nif", "iban");

    public FieldSpecification {
        options = options == null ? List.of() : List.copyOf(options);
        screen = screen == null || screen.isBlank() ? null : screen.strip();
        after = after == null || after.isBlank() ? null : after;
    }

    /** A question on a screen of its own, and no period */
    public FieldSpecification(String id, String label, String type, boolean required, List<String> options) {
        this(id, label, type, required, options, null, null);
    }
}
