package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.defiro.engine.internal.FinalChecks.Check;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FinalChecksTest {

    static Map<String, Object> expense(String receipt) {
        Map<String, Object> row = new HashMap<>();
        row.put("tipo", "Alimentação");
        row.put("valor", "24.10");
        row.put("comprovativo", receipt);
        return row;
    }

    static Map<String, Object> answers(
            String partida, String regresso, String certIni, String certFim, List<Map<String, Object>> expenses) {
        Map<String, Object> answers = new HashMap<>();
        answers.put("partida", partida);
        answers.put("regresso", regresso);
        answers.put("certIni", certIni);
        answers.put("certFim", certFim);
        answers.put("despesas", expenses);
        return answers;
    }

    static Map<String, Object> matching() {
        return answers(
                "2026-10-23T08:00",
                "2026-10-24T18:30",
                "2026-10-23",
                "2026-10-24",
                List.of(expense("f1"), expense("f2")));
    }

    @Test
    void datesThatMatchPass() {
        assertThat(FinalChecks.of(matching()))
                .containsExactly(
                        new Check(
                                FinalChecks.DATES,
                                true,
                                "As datas do certificado coincidem com a deslocação.",
                                null,
                                List.of()),
                        new Check(FinalChecks.RECEIPTS, true, "2 comprovativos juntos.", null, List.of()),
                        new Check(
                                FinalChecks.EARLIER_STEPS,
                                true,
                                "Aprovado em todos os passos anteriores.",
                                null,
                                List.of()));
    }

    @Test
    void datesThatDoNotMatchFailAndSayWhy() {
        var checks = FinalChecks.of(
                answers("2026-11-02T07:45", "2026-11-04T20:00", "2026-11-02", "2026-11-03", List.of(expense("f1"))));

        assertThat(checks.get(0))
                .isEqualTo(new Check(
                        FinalChecks.DATES,
                        false,
                        "As datas do certificado não coincidem com a deslocação.",
                        "O certificado indica 02/11/2026 a 03/11/2026 e a deslocação foi de 02/11/2026 a 04/11/2026.",
                        List.of("certFim")));
        assertThat(FinalChecks.datesConflict(checks)).isTrue();
    }

    @Test
    void bothCertificateDatesWrongLabelsBoth() {
        var checks = FinalChecks.of(
                answers("2026-11-02T07:45", "2026-11-04T20:00", "2026-11-01", "2026-11-03", List.of(expense("f1"))));

        assertThat(checks.get(0).fields()).containsExactly("certIni", "certFim");
    }

    @Test
    void matchingDatesDoNotConflict() {
        assertThat(FinalChecks.datesConflict(FinalChecks.of(matching()))).isFalse();
    }

    @Test
    void oneReceipt() {
        var checks = FinalChecks.of(
                answers("2026-10-23T08:00", "2026-10-24T18:30", "2026-10-23", "2026-10-24", List.of(expense("f1"))));

        assertThat(checks.get(1).message()).isEqualTo("1 comprovativo junto.");
        assertThat(checks.get(1).passed()).isTrue();
    }

    @Test
    void noExpensesFails() {
        var none = new Check(FinalChecks.RECEIPTS, false, "Não há comprovativos.", null, List.of());
        var base = matching();

        base.remove("despesas");
        assertThat(FinalChecks.of(base).get(1)).isEqualTo(none);
        base.put("despesas", null);
        assertThat(FinalChecks.of(base).get(1)).isEqualTo(none);
        base.put("despesas", new ArrayList<>());
        assertThat(FinalChecks.of(base).get(1)).isEqualTo(none);
    }

    @Test
    void anExpenseWithoutReceiptIsNotCounted() {
        var base = matching();
        base.put("despesas", List.of(expense("f1"), expense(null), expense("  ")));

        assertThat(FinalChecks.of(base).get(1).message()).isEqualTo("1 comprovativo junto.");
    }

    @Test
    void aMissingDateLeavesTheDateCheckOut() {
        var base = matching();
        base.remove("certFim");

        var checks = FinalChecks.of(base);

        assertThat(checks).extracting(Check::name).containsExactly(FinalChecks.RECEIPTS, FinalChecks.EARLIER_STEPS);
        assertThat(FinalChecks.datesConflict(checks)).isFalse();
    }

    @Test
    void aDateThatIsNotIsoLeavesTheDateCheckOut() {
        var base = matching();
        base.put("partida", "23/10/2026 08:00");

        assertThat(FinalChecks.of(base)).extracting(Check::name).doesNotContain(FinalChecks.DATES);
    }
}
