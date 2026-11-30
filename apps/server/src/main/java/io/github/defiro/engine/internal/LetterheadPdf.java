package io.github.defiro.engine.internal;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Base64;
import java.util.List;

/**
 * Lays out a generated document on a {@link Letterhead}, as an A4 PDF.
 *
 * <p>The document is data (title, sections of label and value), not layout, so UC22 only fills it in. The
 * layout is HTML built here plus {@code documents/letterhead.css}: margins, fonts and sizes are changed
 * there. The font is Carlito, which has the same letter widths as Calibri, the CMA's font: Calibri can't be
 * embedded by a server without a licence from Monotype. To use another font, replace the files in
 * {@code documents/fonts/} and the family name in {@link #FONT}.
 */
class LetterheadPdf {

    static final String FONT = "Carlito";

    private static final String CSS = "documents/letterhead.css";
    private static final String REGULAR = "documents/fonts/Carlito-Regular.ttf";
    private static final String BOLD = "documents/fonts/Carlito-Bold.ttf";

    /** A document to generate. {@code reference} goes under the title, and {@code note} after the sections. */
    record Document(String title, String reference, List<Section> sections, String note) {
        Document {
            sections = List.copyOf(sections);
        }
    }

    /** A numbered section: its heading, and its rows of label and value. */
    record Section(String heading, List<Row> rows) {
        Section {
            rows = List.copyOf(rows);
        }
    }

    record Row(String label, String value) {}

    private final Letterhead letterhead;

    LetterheadPdf(Letterhead letterhead) {
        this.letterhead = letterhead;
    }

    /** The PDF of the document, on this letterhead. */
    byte[] render(Document document) {
        var out = new ByteArrayOutputStream();
        try {
            var builder = new PdfRendererBuilder();
            builder.useFastMode();
            builder.useFont(() -> withoutLigatures(REGULAR), FONT, 400, FontStyle.NORMAL, true);
            builder.useFont(() -> withoutLigatures(BOLD), FONT, 700, FontStyle.NORMAL, true);
            builder.withHtmlContent(html(document), null);
            builder.toStream(out);
            builder.run();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    String html(Document document) {
        var h = new StringBuilder(4096);
        h.append("<!DOCTYPE html><html lang=\"pt-PT\"><head><meta charset=\"UTF-8\"/><meta name=\"author\" content=\"")
                .append(esc(letterhead.issuer()))
                .append("\"/><title>")
                .append(esc(document.title()))
                .append("</title><style>")
                .append(text(CSS))
                .append("</style></head><body>");

        // Running header and footer: repeated on every page through @page in the CSS.
        // The logo carries the issuer's name, as on the CMA's forms; the organic unit, if any, goes under it.
        h.append("<div class=\"header\"><img class=\"logo\" alt=\"")
                .append(esc(letterhead.issuer()))
                .append("\" src=\"data:image/png;base64,")
                .append(Base64.getEncoder().encodeToString(bytes(letterhead.logo())))
                .append("\"/>");
        if (letterhead.unit() != null && !letterhead.unit().isBlank()) {
            h.append("<div class=\"unit\">").append(esc(letterhead.unit())).append("</div>");
        }
        h.append("</div>");

        h.append("<table class=\"footer\"><tr><td class=\"left\">");
        letterhead.footerLeft().forEach(line -> h.append(esc(line)).append("<br/>"));
        h.append("</td><td class=\"right\">");
        letterhead.footerRight().forEach(line -> h.append(esc(line)).append("<br/>"));
        h.append("<b>Página <span class=\"page\"></span> de <span class=\"pages\"></span></b></td></tr></table>");

        h.append("<h1>").append(esc(document.title())).append("</h1>");
        if (document.reference() != null && !document.reference().isBlank()) {
            h.append("<p class=\"reference\">")
                    .append(esc(document.reference()))
                    .append("</p>");
        }
        int n = 0;
        for (Section section : document.sections()) {
            h.append("<div class=\"section\"><h2>")
                    .append(++n)
                    .append(". ")
                    .append(esc(section.heading()))
                    .append("</h2><table class=\"rows\">");
            for (Row row : section.rows()) {
                h.append("<tr><th>")
                        .append(esc(row.label()))
                        .append("</th><td>")
                        .append(esc(row.value()))
                        .append("</td></tr>");
            }
            h.append("</table></div>");
        }
        if (document.note() != null && !document.note().isBlank()) {
            h.append("<p class=\"note\">").append(esc(document.note())).append("</p>");
        }
        return h.append("</body></html>").toString();
    }

    private static String esc(String s) {
        if (s == null) {
            return "";
        }
        var e = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '&' -> e.append("&amp;");
                case '<' -> e.append("&lt;");
                case '>' -> e.append("&gt;");
                case '"' -> e.append("&quot;");
                default -> e.append(c);
            }
        }
        return e.toString();
    }

    /**
     * The font, with its glyph substitution table (GSUB) hidden from PDFBox. PDFBox 3 applies the font's
     * ligatures, and Carlito's «ti» ligature has no Unicode value: «Destino» would then be copied and
     * searched as «Des no». Renaming the table's tag in the font directory, in memory, makes PDFBox skip it
     * and the subset leave it out. The font file shipped stays untouched.
     */
    private static InputStream withoutLigatures(String name) {
        byte[] font = bytes(name);
        int tables = ((font[4] & 0xff) << 8) | (font[5] & 0xff);
        for (int i = 0, at = 12; i < tables; i++, at += 16) {
            if (font[at] == 'G' && font[at + 1] == 'S' && font[at + 2] == 'U' && font[at + 3] == 'B') {
                font[at] = 'x';
            }
        }
        return new java.io.ByteArrayInputStream(font);
    }

    private static InputStream resource(String name) {
        InputStream in = LetterheadPdf.class.getClassLoader().getResourceAsStream(name);
        if (in == null) {
            throw new IllegalStateException("Missing resource " + name);
        }
        return in;
    }

    private static byte[] bytes(String name) {
        try (InputStream in = resource(name)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String text(String name) {
        return new String(bytes(name), java.nio.charset.StandardCharsets.UTF_8);
    }
}
