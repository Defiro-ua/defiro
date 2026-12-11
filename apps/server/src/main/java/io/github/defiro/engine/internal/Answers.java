package io.github.defiro.engine.internal;

import io.github.defiro.spec.FieldSpecification;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The answers of a request, checked against its form, the fields of its request step (UC04), before
 * they are kept (UC13): by the field's id, with typed values, dates and times as ISO 8601, and null
 * for a field left empty. The messages are the ones the requester reads next to the field.
 *
 * <p>Files are not answers: they are attached to the request on their own (UC15), each in a files
 * field. The answer of a files field is the list of the ids of its files, or null if it has none.
 */
final class Answers {

    static final String FILES = "files";
    static final String NIF = "nif";
    static final String IBAN = "iban";
    static final String DEPARTURE = "partida";
    static final String RETURN = "regresso";
    static final String CERTIFICATE_START = "certIni";
    static final String CERTIFICATE_END = "certFim";
    static final String NOT_IN_THE_FORM = "Este campo não faz parte do pedido.";

    private Answers() {}

    /** The answers to keep, for a request with no files attached. */
    static Map<String, Object> checked(List<FieldSpecification> form, Map<String, Object> given) {
        return checked(form, given, Map.of());
    }

    /**
     * The answers to keep, one for every field of the form.
     *
     * @param attached the ids of the files attached in each files field, by the field's id
     * @throws InvalidAnswersException if a required field is empty, an answer is not of its field's
     *     type, or a field is not in the form
     */
    static Map<String, Object> checked(
            List<FieldSpecification> form, Map<String, Object> given, Map<String, List<UUID>> attached) {
        Map<String, Object> kept = new LinkedHashMap<>();
        Map<String, String> problems = new LinkedHashMap<>();
        for (FieldSpecification field : form) {
            if (FILES.equals(field.type())) {
                List<UUID> files = attached.getOrDefault(field.id(), List.of());
                kept.put(
                        field.id(),
                        files.isEmpty()
                                ? null
                                : files.stream().map(UUID::toString).toList());
                if (files.isEmpty() && field.required()) {
                    problems.put(field.id(), missing(field));
                }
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
        aReturnAfterTheDeparture(form, kept, problems);
        theCertificateEndsOnOrAfterItStarts(form, kept, problems);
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

    // TEMPORARY, for UC04 (Candeias): the rule of «Ajudas de custo», found by its fields' ids as
    // UC22 finds them, until a form can say that a date comes after another
    private static void aReturnAfterTheDeparture(
            List<FieldSpecification> form, Map<String, Object> kept, Map<String, String> problems) {
        boolean asked = form.stream()
                        .filter(field -> DEPARTURE.equals(field.id()) || RETURN.equals(field.id()))
                        .filter(field -> "date-time".equals(field.type()))
                        .count()
                == 2;
        if (asked
                && kept.get(DEPARTURE) instanceof String departure
                && kept.get(RETURN) instanceof String back
                && !problems.containsKey(DEPARTURE)
                && !problems.containsKey(RETURN)
                && !LocalDateTime.parse(back).isAfter(LocalDateTime.parse(departure))) {
            problems.put(RETURN, "O regresso tem de ser depois da partida.");
        }
    }

    // TEMPORARY, for UC04 (Candeias), as the rule above: the certificate of attendance of «Ajudas de
    // custo» cannot end before it starts (UC15)
    private static void theCertificateEndsOnOrAfterItStarts(
            List<FieldSpecification> form, Map<String, Object> kept, Map<String, String> problems) {
        boolean asked = form.stream()
                        .filter(field -> CERTIFICATE_START.equals(field.id()) || CERTIFICATE_END.equals(field.id()))
                        .filter(field -> "date".equals(field.type()))
                        .count()
                == 2;
        if (asked
                && kept.get(CERTIFICATE_START) instanceof String start
                && kept.get(CERTIFICATE_END) instanceof String end
                && !problems.containsKey(CERTIFICATE_START)
                && !problems.containsKey(CERTIFICATE_END)
                && LocalDate.parse(end).isBefore(LocalDate.parse(start))) {
            problems.put(CERTIFICATE_END, "O fim do certificado tem de ser igual ou depois do início.");
        }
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
            case NIF -> "Indique o NIF.";
            case IBAN -> "Indique o IBAN.";
            case FILES -> "Junte um ficheiro em «" + field.label() + "».";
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
            case NIF -> nif(text(field, answer));
            case IBAN -> iban(text(field, answer));
            default -> throw new IllegalStateException("A field of type " + field.type() + " in " + field.id());
        };
    }

    // A Portuguese NIF: 9 digits, the last of them a check digit (modulo 11). Kept without spaces.
    private static String nif(String answer) {
        String digits = answer.replaceAll("\\s", "");
        if (!digits.matches("\\d{9}")) {
            throw new IllegalArgumentException("O NIF tem 9 algarismos.");
        }
        int sum = 0;
        for (int k = 0; k < 8; k++) {
            sum += (digits.charAt(k) - '0') * (9 - k);
        }
        int check = 11 - sum % 11;
        // No NIF starts with 0, though 000 000 000's check digit works out
        if (digits.charAt(0) == '0' || (check >= 10 ? 0 : check) != digits.charAt(8) - '0') {
            throw new IllegalArgumentException("O NIF não é válido. Confirme os algarismos.");
        }
        return digits;
    }

    // A Portuguese IBAN: PT50 and the 21 digits of the NIB, checked as every IBAN is (ISO 13616,
    // modulo 97). Kept in capitals, without spaces.
    private static String iban(String answer) {
        String iban = answer.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
        if (!iban.matches("PT50\\d{21}")) {
            throw new IllegalArgumentException("O IBAN português começa por PT50 e tem 25 caracteres.");
        }
        String moved = iban.substring(4) + iban.substring(0, 4);
        StringBuilder digits = new StringBuilder();
        moved.chars().forEach(c -> digits.append(Character.getNumericValue(c)));
        if (new BigInteger(digits.toString()).mod(BigInteger.valueOf(97)).intValue() != 1) {
            throw new IllegalArgumentException("O IBAN não é válido. Confirme os algarismos.");
        }
        return iban;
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
