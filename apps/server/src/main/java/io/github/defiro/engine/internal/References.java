package io.github.defiro.engine.internal;

import io.github.defiro.spec.WorkflowSpecification;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The reference of a request (UC13): the workflow's code, the year it was started and its number
 * among the workflow's requests of that year, for example AC-2026-0147. It is given when the
 * request is started and never given again (engine.reference_counter).
 */
@Component
class References {

    // The small words of a name, without accents, which give no letter to its code: «Ajudas de
    // custo» is AC
    private static final Set<String> SMALL_WORDS = Set.of(
            "a", "o", "as", "os", "e", "de", "da", "do", "das", "dos", "em", "no", "na", "nos", "nas", "ao", "aos",
            "com", "para", "por");

    private final JdbcClient jdbc;

    References(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The next reference of the workflow with this code, in this year. */
    String next(String code, int year) {
        int number = jdbc.sql("""
                        insert into engine.reference_counter (code, year, last_number) values (:code, :year, 1)
                        on conflict (code, year) do update set last_number = engine.reference_counter.last_number + 1
                        returning last_number""")
                .param("code", code)
                .param("year", year)
                .query(Integer.class)
                .single();
        return "%s-%d-%04d".formatted(code, year, number);
    }

    /**
     * The workflow's code, which the Workflow Manager gives it in the Designer (#95). A workflow
     * published before it was asked for has none, and takes the initials of its name. Two workflows
     * with the same code share their numbering, so their references are never the same.
     */
    static String codeOf(WorkflowSpecification workflow) {
        String code = workflow.code();
        return code == null || code.isBlank() ? initialsOf(workflow.name()) : code;
    }

    // The first letters of the name without the small words: «Ajudas de custo» is AC
    private static String initialsOf(String workflow) {
        String plain = Normalizer.normalize(workflow, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        List<String> words = Arrays.stream(plain.split("[^\\p{Alnum}]+"))
                .filter(word -> !word.isEmpty())
                .toList();
        List<String> named = words.stream()
                .filter(word -> !SMALL_WORDS.contains(word.toLowerCase(Locale.ROOT)))
                .toList();
        String code = (named.isEmpty() ? words : named)
                .stream()
                        .map(word -> word.substring(0, 1))
                        .reduce("", String::concat)
                        .toUpperCase(Locale.ROOT);
        // A name with no letter or digit at all: «P», for «Pedido»
        return code.isEmpty() ? "P" : code;
    }
}
