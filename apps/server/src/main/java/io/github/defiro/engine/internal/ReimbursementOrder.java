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
import java.util.List;

/**
 * The reimbursement order (UC22): the document a closed «Ajudas de custo» procedure leaves, as data for
 * {@link LetterheadPdf}. The allowance is paid per calendar day of the trip, both ends included.
 */
final class ReimbursementOrder {

    private static final ZoneId LISBON = ZoneId.of("Europe/Lisbon");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final String NOTE = "Documento gerado pela defiro quando o procedimento foi fechado. "
            + "O pagamento é feito por transferência para o IBAN indicado.";

    /** Who validated and closed the procedure, as they are when closing. */
    record Closer(String name, String jobTitle) {}

    private ReimbursementOrder() {}

    /** The request's files question with the expenses' receipts (#94). */
    static final String DESPESAS = "despesas";

    /** The label of Finance's question with the amount to pay (#93). */
    static final String VALOR_A_REEMBOLSAR = "Valor a reembolsar";

    static String filename(String reference) {
        return "ordem_reembolso_" + reference + ".pdf";
    }

    /**
     * @param toReimburse «Valor a reembolsar», as Finance answered it at its review step (benny,
     *     2026-12-15): the order's total; null when no step asked it
     */
    static Document of(
            String workflow,
            String reference,
            RequestData request,
            BigDecimal toReimburse,
            Closer closer,
            OffsetDateTime closedAt) {
        var answers = request.answers();
        var departure = LocalDateTime.parse((String) answers.get("partida"));
        var back = LocalDateTime.parse((String) answers.get("regresso"));
        long receipts = receipts(answers.get(DESPESAS));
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
                                                "Comprovativos de despesas",
                                                receipts == 1 ? "1 junto" : receipts + " juntos"),
                                        new Row(
                                                "Total a reembolsar",
                                                toReimburse == null ? "Não indicado" : euros(toReimburse)))),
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

    /** The receipts the requester attached in «Despesas», a files question: the files' ids. */
    static long receipts(Object despesas) {
        return despesas instanceof List<?> files
                ? files.stream()
                        .filter(file -> file instanceof String id && !id.isBlank())
                        .count()
                : 0;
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
