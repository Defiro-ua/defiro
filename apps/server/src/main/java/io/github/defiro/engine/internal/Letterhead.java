package io.github.defiro.engine.internal;

import java.util.List;

/**
 * The look of every document DEFIRO generates: who issues it, its logo, and its contact footer.
 *
 * <p>For the MVP there is one letterhead, the Câmara Municipal de Aveiro's, hardcoded in {@link #CMA}. It
 * follows the CMA's current request forms (the «Associações» forms on cm-aveiro.pt): logo top left, title
 * in a box, numbered sections, and a two-column contact footer with «Página X de Y». A letterhead that an
 * administrator edits is post-MVP; it would replace this constant, and {@link LetterheadPdf} stays as is.
 *
 * @param logo the classpath resource of the logo, a PNG printed about 18 mm square. Until the CMA sends its
 *     official logo file, {@code documents/cma/logo.png} is a placeholder: replace that file to swap it.
 * @param issuer who issues the document, under the logo
 * @param unit the issuing organic unit under the issuer, or {@code null} for none
 * @param footerLeft the left column of the footer, one line each
 * @param footerRight the right column of the footer, one line each, above «Página X de Y»
 */
record Letterhead(String logo, String issuer, String unit, List<String> footerLeft, List<String> footerRight) {

    static final Letterhead CMA = new Letterhead(
            "documents/cma/logo.png",
            "Câmara Municipal de Aveiro",
            null,
            List.of("Cais da Fonte Nova, 3810-200 Aveiro", "+(351) 234 406 300", "NIPC: 505 931 192"),
            List.of("geral@cm-aveiro.pt", "www.cm-aveiro.pt"));

    Letterhead {
        footerLeft = List.copyOf(footerLeft);
        footerRight = List.copyOf(footerRight);
    }

    /** The same letterhead, naming the organic unit that issues the document. */
    Letterhead withUnit(String unit) {
        return new Letterhead(logo, issuer, unit, footerLeft, footerRight);
    }
}
