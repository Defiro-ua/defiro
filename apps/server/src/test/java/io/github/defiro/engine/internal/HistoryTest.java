package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

// The closing of AC-2026-0122, as its history tells it
class HistoryTest {

    static final String JOANA = "Joana Pires, Técnica de Recursos Humanos, validou e fechou o procedimento";

    @Test
    void aClosing() {
        assertThat(closed(0, false)).isEqualTo(JOANA);
    }

    @Test
    void aClosingWithAcceptedDates() {
        assertThat(closed(0, true)).isEqualTo(JOANA + ", aceitando as datas do certificado como estão");
    }

    @Test
    void aClosingWithNotes() {
        assertThat(closed(1, false)).isEqualTo(JOANA + " com 1 nota");
        assertThat(closed(3, false)).isEqualTo(JOANA + " com 3 notas");
    }

    @Test
    void aClosingWithNotesAndAcceptedDates() {
        assertThat(closed(1, true)).isEqualTo(JOANA + " com 1 nota, aceitando as datas do certificado como estão");
    }

    @Test
    void theGeneratedDocument() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("name", "Joana Pires");
        details.put("jobTitle", "Técnica de Recursos Humanos");
        details.put("document", "ordem_reembolso_AC-2026-0122.pdf");

        assertThat(History.of(entry("generated", details), Map.of()))
                .extracting(History.Line::text)
                .containsExactly("Documento gerado: ordem_reembolso_AC-2026-0122.pdf");
    }

    private static String closed(int notes, boolean datesAccepted) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("name", "Joana Pires");
        details.put("jobTitle", "Técnica de Recursos Humanos");
        details.put("step", "Validação final");
        details.put("notes", notes);
        details.put("datesAccepted", datesAccepted);
        details.put("document", "ordem_reembolso_AC-2026-0122.pdf");
        assertThat(History.of(entry("closed", details), Map.of())).hasSize(1);
        return History.of(entry("closed", details), Map.of()).getFirst().text();
    }

    private static AuditLog.Entry entry(String action, Map<String, Object> details) {
        return new AuditLog.Entry(UUID.randomUUID(), action, UUID.randomUUID(), details, OffsetDateTime.now());
    }
}
