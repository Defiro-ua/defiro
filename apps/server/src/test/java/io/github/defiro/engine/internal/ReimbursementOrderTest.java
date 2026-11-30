package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.defiro.engine.internal.LetterheadPdf.Row;
import io.github.defiro.engine.internal.ReimbursementOrder.Closer;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

class ReimbursementOrderTest {

    private static final String NOTE = "Documento gerado pela defiro quando o procedimento foi fechado. "
            + "O pagamento é feito por transferência para o IBAN indicado.";
    private static final Closer JOANA = new Closer("Joana Pires", "Técnica de Recursos Humanos");
    private static final OffsetDateTime CLOSED = OffsetDateTime.parse("2026-11-22T10:00:00+00:00");

    private static RequestData pedro(String partida, String regresso, List<String> expenses) {
        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("motivo", "Formação");
        answers.put("destino", "Coimbra");
        answers.put("partida", partida);
        answers.put("regresso", regresso);
        answers.put("nif", "211 908 374");
        answers.put("iban", "PT50 0018 0003 3456 1234 0987 1");
        if (expenses != null) {
            var list = new ArrayList<Map<String, Object>>();
            for (var v : expenses) {
                list.add(Map.of("tipo", "Transporte", "valor", v));
            }
            answers.put("despesas", list);
        }
        return new RequestData(
                1,
                new RequestData.Requester("Pedro Sousa", "Técnico Superior", "Divisão de Ambiente", "Chefe"),
                answers);
    }

    private static RequestData ac0122() {
        return pedro("2026-10-23T08:00", "2026-10-24T18:30", List.of("43.20", "62.00"));
    }

    private static String value(LetterheadPdf.Document d, String label) {
        return d.sections().stream()
                .flatMap(s -> s.rows().stream())
                .filter(r -> r.label().equals(label))
                .map(Row::value)
                .findFirst()
                .orElseThrow();
    }

    @Test
    void ordersAc20260122() {
        var d = ReimbursementOrder.of("Ajudas de custo", "AC-2026-0122", ac0122(), JOANA, CLOSED);

        assertThat(d.title()).isEqualTo("Ordem de reembolso");
        assertThat(d.reference()).isEqualTo("Ajudas de custo · AC-2026-0122");
        assertThat(d.note()).isEqualTo(NOTE);
        assertThat(d.sections())
                .extracting(LetterheadPdf.Section::heading)
                .containsExactly("Requerente", "Deslocação", "Montantes", "Validação");
        assertThat(d.sections().stream().flatMap(s -> s.rows().stream()).toList())
                .containsExactly(
                        new Row("Requerente", "Pedro Sousa (Técnico Superior)"),
                        new Row("Unidade orgânica", "Divisão de Ambiente"),
                        new Row("NIF", "211 908 374"),
                        new Row("IBAN", "PT50 0018 0003 3456 1234 0987 1"),
                        new Row("Deslocação", "Coimbra · Formação"),
                        new Row("Período", "23/10/2026 08:00 a 24/10/2026 18:30"),
                        new Row("Ajudas de custo · 2 dias", "95,30 €"),
                        new Row("Despesas com fatura", "105,20 €"),
                        new Row("Total a reembolsar", "200,50 €"),
                        new Row("Validado por", "Joana Pires (Técnica de Recursos Humanos) a 22/11/2026"));
        assertThat(ReimbursementOrder.filename("AC-2026-0122")).isEqualTo("ordem_reembolso_AC-2026-0122.pdf");
    }

    @Test
    void datesAcceptedAsTheyArePayTheTripsDays() {
        var request = pedro("2026-11-02T07:45", "2026-11-04T20:00", List.of("21.50", "118.00"));
        var d = ReimbursementOrder.of("Ajudas de custo", "AC-2026-0119", request, JOANA, CLOSED);

        assertThat(value(d, "Ajudas de custo · 3 dias")).isEqualTo("142,95 €");
        assertThat(value(d, "Despesas com fatura")).isEqualTo("139,50 €");
        assertThat(value(d, "Total a reembolsar")).isEqualTo("282,45 €");
    }

    @Test
    void eurosRoundsHalfUpAndGroupsThousands() {
        assertThat(ReimbursementOrder.euros(new BigDecimal("1234.565"))).isEqualTo("1 234,57 €");
        assertThat(ReimbursementOrder.euros(new BigDecimal("0.05"))).isEqualTo("0,05 €");
        var request = pedro("2026-10-23T08:00", "2026-10-23T18:30", List.of("24.1", "0.05"));
        var d = ReimbursementOrder.of("Ajudas de custo", "AC-1", request, JOANA, CLOSED);
        assertThat(value(d, "Despesas com fatura")).isEqualTo("24,15 €");
    }

    @Test
    void daysCountBothEnds() {
        assertThat(ReimbursementOrder.days(
                        LocalDateTime.parse("2026-10-23T23:00"), LocalDateTime.parse("2026-10-24T01:00")))
                .isEqualTo(2);
        assertThat(ReimbursementOrder.days(
                        LocalDateTime.parse("2026-10-23T08:00"), LocalDateTime.parse("2026-10-23T18:00")))
                .isEqualTo(1);
    }

    @Test
    void aMissingValorIsRefused() {
        var request = ac0122();
        var answers = new LinkedHashMap<>(request.answers());
        answers.put("despesas", List.of(Map.of("tipo", "Transporte")));
        var broken = new RequestData(1, request.requester(), answers);
        assertThatThrownBy(() -> ReimbursementOrder.of("Ajudas de custo", "AC-1", broken, JOANA, CLOSED))
                .isInstanceOf(IllegalArgumentException.class);

        answers.put("despesas", List.of(Map.of("valor", "abc")));
        var invalid = new RequestData(1, request.requester(), answers);
        assertThatThrownBy(() -> ReimbursementOrder.of("Ajudas de custo", "AC-1", invalid, JOANA, CLOSED))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void expensesThatAreNotAListAreRefused() {
        var request = ac0122();
        for (Object bad : new Object[] {"43.20", Map.of("valor", "1.00"), 12}) {
            var answers = new LinkedHashMap<>(request.answers());
            answers.put("despesas", bad);
            var broken = new RequestData(1, request.requester(), answers);
            assertThatThrownBy(() -> ReimbursementOrder.of("Ajudas de custo", "AC-1", broken, JOANA, CLOSED))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void noExpensesIsZero() {
        for (List<String> none : new List[] {null, List.of()}) {
            var d = ReimbursementOrder.of(
                    "Ajudas de custo", "AC-1", pedro("2026-10-23T08:00", "2026-10-24T18:30", none), JOANA, CLOSED);
            assertThat(value(d, "Despesas com fatura")).isEqualTo("0,00 €");
            assertThat(value(d, "Total a reembolsar")).isEqualTo("95,30 €");
        }
    }

    @Test
    void noJobTitleShowsTheNameOnly() {
        var d = ReimbursementOrder.of("Ajudas de custo", "AC-1", ac0122(), new Closer("Joana Pires", null), CLOSED);
        assertThat(value(d, "Validado por")).isEqualTo("Joana Pires a 22/11/2026");
    }

    @Test
    void closingDateIsInLisbon() {
        var d = ReimbursementOrder.of(
                "Ajudas de custo", "AC-1", ac0122(), JOANA, OffsetDateTime.parse("2026-07-21T23:30:00+00:00"));
        assertThat(value(d, "Validado por")).endsWith(" a 22/07/2026");
    }

    @Test
    void rendersAPdf() throws Exception {
        var d = ReimbursementOrder.of("Ajudas de custo", "AC-2026-0122", ac0122(), JOANA, CLOSED);
        byte[] pdf = new LetterheadPdf(Letterhead.CMA).render(d);
        assertThat(new String(pdf, 0, 4, java.nio.charset.StandardCharsets.ISO_8859_1))
                .isEqualTo("%PDF");
        try (var doc = Loader.loadPDF(pdf)) {
            var text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Total a reembolsar").contains("200,50 €");
        }
    }
}
