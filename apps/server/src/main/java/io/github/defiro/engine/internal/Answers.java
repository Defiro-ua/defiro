package io.github.defiro.engine.internal;

import io.github.defiro.spec.FieldSpecification;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The answers of a request, checked against its form, the fields of its request step (UC04), before
 * they are kept (UC13): by the field's id, with typed values, dates and times as ISO 8601, and null
 * for a field left empty. The messages are the ones the requester reads next to the field.
 *
 * <p>Files are not answers: they are attached to the request on their own (UC15).
 */
final class Answers {

    static final String FILES = "files";
    static final String NOT_IN_THE_FORM = "Este campo não faz parte do pedido.";

    private Answers() {}

    /**
     * The answers to keep, one for every field of the form.
     *
     * @throws InvalidAnswersException if a required field is empty, an answer is not of its field's
     *     type, or a field is not in the form
     */
    static Map<String, Object> checked(List<FieldSpecification> form, Map<String, Object> given) {
        Map<String, Object> kept = new LinkedHashMap<>();
        Map<String, String> problems = new LinkedHashMap<>();
        for (FieldSpecification field : form) {
            if (FILES.equals(field.type())) {
                continue;
            }
            Object answer = given.get(field.id());
            if (isEmpty(answer)) {
                kept.put(field.id(), null);
                if (field.required()) {
                    problems.put(field.id(), missing(field));
                }
                continue;
            }
            try {
                kept.put(field.id(), typed(field, answer));
            } catch (IllegalArgumentException wrong) {
                problems.put(field.id(), wrong.getMessage());
            }
        }
        Set<String> answered = form.stream()
                .filter(field -> !FILES.equals(field.type()))
                .map(FieldSpecification::id)
                .collect(Collectors.toSet());
        given.keySet().stream().filter(id -> !answered.contains(id)).forEach(id -> problems.put(id, NOT_IN_THE_FORM));
        if (!problems.isEmpty()) {
            throw new InvalidAnswersException(problems);
        }
        return kept;
    }

    private static boolean isEmpty(Object answer) {
        return answer == null || answer instanceof String text && text.isBlank();
    }

    private static String missing(FieldSpecification field) {
        return switch (field.type()) {
            case "date-time" -> "Indique a data e a hora de " + inSentence(field.label()) + ".";
            case "date" -> "Indique a data de " + inSentence(field.label()) + ".";
            case FieldSpecification.SINGLE_CHOICE -> "Escolha uma opção em «" + field.label() + "».";
            case "yes-no" -> "Responda sim ou não a «" + field.label() + "».";
            default -> "Preencha «" + field.label() + "».";
        };
    }

    private static Object typed(FieldSpecification field, Object answer) {
        return switch (field.type()) {
            case "short-text", "long-text" -> text(field, answer).strip();
            case "number" -> {
                if (!(answer instanceof Number number)) {
                    throw new IllegalArgumentException("«" + field.label() + "» tem de ser um número.");
                }
                yield number;
            }
            case "date" -> {
                try {
                    yield LocalDate.parse(text(field, answer)).toString();
                } catch (DateTimeParseException impossible) {
                    throw new IllegalArgumentException(impossibleDate(field));
                }
            }
            case "date-time" -> {
                try {
                    yield LocalDateTime.parse(text(field, answer)).toString();
                } catch (DateTimeParseException impossible) {
                    throw new IllegalArgumentException(impossibleDate(field));
                }
            }
            case "yes-no" -> {
                if (!(answer instanceof Boolean yes)) {
                    throw new IllegalArgumentException("Responda sim ou não a «" + field.label() + "».");
                }
                yield yes;
            }
            case FieldSpecification.SINGLE_CHOICE -> {
                String chosen = text(field, answer);
                if (!field.options().contains(chosen)) {
                    throw new IllegalArgumentException("Escolha uma das opções de «" + field.label() + "».");
                }
                yield chosen;
            }
            default -> throw new IllegalStateException("A field of type " + field.type() + " in " + field.id());
        };
    }

    private static String text(FieldSpecification field, Object answer) {
        if (!(answer instanceof String text)) {
            throw new IllegalArgumentException("«" + field.label() + "» tem de ser texto.");
        }
        return text;
    }

    private static String impossibleDate(FieldSpecification field) {
        return "A data de " + inSentence(field.label()) + " não é possível.";
    }

    // «Partida» in the middle of a sentence: «partida». A label that starts with an acronym, such as
    // «IBAN», stays as it is.
    private static String inSentence(String label) {
        boolean word = label.length() > 1 && Character.isLowerCase(label.charAt(1));
        return word ? Character.toLowerCase(label.charAt(0)) + label.substring(1) : label;
    }
}
