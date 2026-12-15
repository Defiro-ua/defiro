package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.defiro.engine.internal.LetterheadPdf.Document;
import io.github.defiro.engine.internal.LetterheadPdf.Row;
import io.github.defiro.engine.internal.LetterheadPdf.Section;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

class LetterheadPdfTest {

    /** An «Ordem de reembolso» as UC22 will fill it in, with the prototype's closed request AC-2026-0098. */
    static Document ordemDeReembolso(int extraSections) {
        var sections = new ArrayList<>(List.of(
                new Section(
                        "Requerente",
                        List.of(
                                new Row("Nome", "Ana Ferreira, Técnica Superior"),
                                new Row("Unidade orgânica", "Divisão de Recursos Humanos"),
                                new Row("NIF", "123 456 789"),
                                new Row("IBAN", "PT50 0035 0000 1234 5678 9015 4"))),
                new Section(
                        "Deslocação",
                        List.of(
                                new Row("Destino e motivo", "Lisboa · Formação em contratação pública"),
                                new Row("Período", "14/10/2026 08:00 a 15/10/2026 19:30"))),
                new Section(
                        "Valores a reembolsar",
                        List.of(
                                new Row("Ajudas de custo · 2 dias", "100,40 €"),
                                new Row("Despesas com fatura", "62,15 €"),
                                new Row("Total a reembolsar", "162,55 €"))),
                new Section(
                        "Validação",
                        List.of(new Row("Validado por", "Joana Pires, Técnica de Recursos Humanos, a 19/10/2026")))));
        for (int i = 0; i < extraSections; i++) {
            sections.add(new Section(
                    "Despesa " + (i + 1),
                    List.of(new Row("Descrição", "Bilhete de comboio Aveiro – Lisboa"), new Row("Valor", "31,10 €"))));
        }
        return new Document(
                "Ordem de reembolso",
                "Ajudas de custo · AC-2026-0098",
                sections,
                "Documento gerado pela defiro quando o procedimento foi fechado. "
                        + "O pagamento é feito por transferência para o IBAN indicado.");
    }

    @Test
    void lays_the_document_out_on_the_CMA_letterhead() throws Exception {
        byte[] pdf = new LetterheadPdf(Letterhead.CMA).render(ordemDeReembolso(0));
        keep(pdf, "letterhead-sample.pdf");

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            var page = doc.getPage(0).getMediaBox();
            assertThat(page.getWidth()).isCloseTo(595.3f, org.assertj.core.data.Offset.offset(1f));
            assertThat(page.getHeight()).isCloseTo(841.9f, org.assertj.core.data.Offset.offset(1f));

            var stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String text = stripper.getText(doc);
            assertThat(text)
                    .contains("ORDEM DE REEMBOLSO")
                    .contains("1. REQUERENTE")
                    .contains("4. VALIDAÇÃO")
                    .contains("Total a reembolsar")
                    .contains("Destino e motivo") // no ligature lost in the text
                    .contains("Cais da Fonte Nova, 3810-200 Aveiro")
                    .contains("geral@cm-aveiro.pt")
                    .contains("Página 1 de 1");

            List<String> fonts = new ArrayList<>();
            for (var name : doc.getPage(0).getResources().getFontNames()) {
                PDFont font = doc.getPage(0).getResources().getFont(name);
                fonts.add(font.getName());
                assertThat(font.isEmbedded()).as(font.getName()).isTrue();
            }
            assertThat(fonts).allMatch(f -> f.contains(LetterheadPdf.FONT));
        }
    }

    @Test
    void repeats_header_and_footer_and_counts_pages_on_a_long_document() throws Exception {
        byte[] pdf =
                new LetterheadPdf(Letterhead.CMA.withUnit("Divisão de Recursos Humanos")).render(ordemDeReembolso(14));
        keep(pdf, "letterhead-sample-long.pdf");

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            int pages = doc.getNumberOfPages();
            assertThat(pages).isGreaterThan(1);
            for (int p = 1; p <= pages; p++) {
                var stripper = new PDFTextStripper();
                stripper.setSortByPosition(true);
                stripper.setStartPage(p);
                stripper.setEndPage(p);
                assertThat(stripper.getText(doc))
                        .contains("Cais da Fonte Nova")
                        .contains("Divisão de Recursos Humanos")
                        .contains("Página " + p + " de " + pages);
            }
        }
    }

    @Test
    void escapes_what_the_requester_typed() {
        var document =
                new Document("Ordem <b>", null, List.of(new Section("A & B", List.of(new Row("x", "<script>")))), null);
        String html = new LetterheadPdf(Letterhead.CMA).html(document);
        assertThat(html).doesNotContain("<script>").contains("&lt;script&gt;").contains("A &amp; B");
    }

    // The samples land in target/ so a person can look at them.
    private static void keep(byte[] pdf, String name) throws Exception {
        Path dir = Path.of("target", "letterhead");
        Files.createDirectories(dir);
        Files.write(dir.resolve(name), pdf);
    }
}
