package io.github.defiro.engine.internal;

import io.github.defiro.engine.internal.LetterheadPdf.Document;
import io.github.defiro.engine.internal.LetterheadPdf.Row;
import io.github.defiro.engine.internal.LetterheadPdf.Section;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * The reimbursement order (UC22): the document a closed «Ajudas de custo» procedure leaves, as data for
 * {@link LetterheadPdf}. The allowance is paid per calendar day of the trip, both ends included.
 */
final class ReimbursementOrder {

    static final BigDecimal DAILY_ALLOWANCE = new BigDecimal("47.65");

    private static final ZoneId LISBON = ZoneId.of("Europe/Lisbon");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final String NOTE = "Documento gerado pela defiro quando o procedimento foi fechado. "
            + "O pagamento é feito por transferência para o IBAN indicado.";

    /** Who validated and closed the procedure, as they are when closing. */
    record Closer(String name, String jobTitle) {}

    private ReimbursementOrder() {}

    static String filename(String reference) {
        return "ordem_reembolso_" + reference + ".pdf";
    }

    /** @throws IllegalArgumentException if an expense's {@code valor} is missing or not a decimal */
    static Document of(String workflow, String reference, RequestData request, Closer closer, OffsetDateTime closedAt) {
        var answers = request.answers();
        var departure = LocalDateTime.parse((String) answers.get("partida"));
        var back = LocalDateTime.parse((String) answers.get("regresso"));
        long days = days(departure, back);
        var allowance = DAILY_ALLOWANCE.multiply(BigDecimal.valueOf(days));
        var expenses = expenses(answers.get("despesas"));
        var total = allowance.add(expenses);
        var requester = request.requester();

        return new Document(
                "Ordem de reembolso",
                workflow + " · " + reference,
                List.of(
                        new Section(
                                "Requerente",
                                List.of(
                                        new Row("Requerente", named(requester.name(), requester.jobTitle())),
                                        new Row("Unidade orgânica", requester.unit()),
                                        new Row("NIF", nif(answers.get("nif"))),
                                        new Row("IBAN", iban(answers.get("iban"))))),
                        new Section(
                                "Deslocação",
                                List.of(
                                        new Row(
                                                "Deslocação",
                                                text(answers.get("destino")) + " · " + text(answers.get("motivo"))),
                                        new Row(
                                                "Período",
                                                DATE_TIME.format(departure) + " a " + DATE_TIME.format(back)))),
                        new Section(
                                "Montantes",
                                List.of(
                                        new Row(
                                                "Ajudas de custo · " + days + (days == 1 ? " dia" : " dias"),
                                                euros(allowance)),
                                        new Row("Despesas com fatura", euros(expenses)),
                                        new Row("Total a reembolsar", euros(total)))),
                        new Section(
                                "Validação",
                                List.of(new Row(
                                        "Validado por",
                                        named(closer.name(), closer.jobTitle()) + " a "
                                                + DATE.format(closedAt.atZoneSameInstant(LISBON)))))),
                NOTE);
    }

    /** {@code 1 234,56 €}: rounded half up to the cent, a space between thousands and before the euro sign. */
    static String euros(BigDecimal amount) {
        var cents = amount.setScale(2, RoundingMode.HALF_UP);
        var plain = cents.abs().toPlainString();
        int point = plain.indexOf('.');
        var whole = new StringBuilder(plain.substring(0, point));
        for (int i = whole.length() - 3; i > 0; i -= 3) {
            whole.insert(i, ' ');
        }
        return (cents.signum() < 0 ? "-" : "") + whole + "," + plain.substring(point + 1) + " €";
    }

    /** The calendar days of the trip, the departure's and the return's included. */
    static long days(LocalDateTime departure, LocalDateTime back) {
        return ChronoUnit.DAYS.between(departure.toLocalDate(), back.toLocalDate()) + 1;
    }

    private static BigDecimal expenses(Object despesas) {
        var sum = BigDecimal.ZERO;
        if (despesas != null) {
            if (!(despesas instanceof List<?> list)) {
                throw new IllegalArgumentException("«despesas» is not a list: " + despesas);
            }
            for (var item : list) {
                var valor = item instanceof Map<?, ?> row ? row.get("valor") : null;
                if (valor == null) {
                    throw new IllegalArgumentException("An expense without «valor»");
                }
                try {
                    sum = sum.add(new BigDecimal(valor.toString().trim()));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("An expense with an invalid «valor»: " + valor, e);
                }
            }
        }
        return sum;
    }

    private static String named(String name, String jobTitle) {
        return jobTitle == null || jobTitle.isBlank() ? name : name + " (" + jobTitle + ")";
    }

    // The Engine keeps a NIF as 9 digits; the order shows it as people write it, 211 908 374
    private static String nif(Object value) {
        String digits = text(value);
        return digits.matches("\\d{9}") ? digits.replaceAll("(\\d{3})(?=\\d)", "$1 ") : digits;
    }

    // Kept without spaces too; shown in groups of four, PT50 0018 0003 ...
    private static String iban(Object value) {
        String compact = text(value);
        return compact.matches("[A-Z0-9]+") ? compact.replaceAll("(.{4})(?=.)", "$1 ") : compact;
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString();
    }
}
