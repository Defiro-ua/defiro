package io.github.defiro.engine.internal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The automatic checks shown to whoever does the final validation of a procedure. They are read from
 * the request's answers alone; a passed check carries no detail and no fields.
 */
final class FinalChecks {

    static final String DATES = "certificate-dates";
    static final String RECEIPTS = "receipts";
    static final String EARLIER_STEPS = "earlier-steps";

    private static final DateTimeFormatter SHOWN = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** {@code fields} names the form fields to label; {@code detail} says why a check failed. */
    record Check(String name, boolean passed, String message, String detail, List<String> fields) {}

    private FinalChecks() {}

    static List<Check> of(Map<String, Object> answers) {
        var checks = new ArrayList<Check>();
        dates(answers).ifPresent(checks::add);
        checks.add(receipts(answers));
        checks.add(new Check(EARLIER_STEPS, true, "Aprovado em todos os passos anteriores.", null, List.of()));
        return List.copyOf(checks);
    }

    static boolean datesConflict(List<Check> checks) {
        return checks.stream().anyMatch(check -> DATES.equals(check.name()) && !check.passed());
    }

    private static Optional<Check> dates(Map<String, Object> answers) {
        var certIni = day(answers.get("certIni"));
        var certFim = day(answers.get("certFim"));
        var partida = day(answers.get("partida"));
        var regresso = day(answers.get("regresso"));
        if (certIni == null || certFim == null || partida == null || regresso == null) {
            return Optional.empty();
        }
        var fields = new ArrayList<String>();
        if (!certIni.equals(partida)) {
            fields.add("certIni");
        }
        if (!certFim.equals(regresso)) {
            fields.add("certFim");
        }
        if (fields.isEmpty()) {
            return Optional.of(
                    new Check(DATES, true, "As datas do certificado coincidem com a deslocação.", null, List.of()));
        }
        var detail = "O certificado indica %s a %s e a deslocação foi de %s a %s."
                .formatted(SHOWN.format(certIni), SHOWN.format(certFim), SHOWN.format(partida), SHOWN.format(regresso));
        return Optional.of(new Check(
                DATES, false, "As datas do certificado não coincidem com a deslocação.", detail, List.copyOf(fields)));
    }

    private static Check receipts(Map<String, Object> answers) {
        long count = answers.get("despesas") instanceof List<?> rows
                ? rows.stream().filter(FinalChecks::hasReceipt).count()
                : 0;
        if (count == 0) {
            return new Check(RECEIPTS, false, "Não há comprovativos.", null, List.of());
        }
        var message = count == 1 ? "1 comprovativo junto." : count + " comprovativos juntos.";
        return new Check(RECEIPTS, true, message, null, List.of());
    }

    private static boolean hasReceipt(Object row) {
        return row instanceof Map<?, ?> expense
                && expense.get("comprovativo") instanceof String receipt
                && !receipt.isBlank();
    }

    /** The day of an ISO date or date-time answer, or null when it is missing or not ISO. */
    private static LocalDate day(Object value) {
        if (!(value instanceof String text)) {
            return null;
        }
        try {
            return text.length() > 10 ? LocalDateTime.parse(text).toLocalDate() : LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
