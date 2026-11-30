package io.github.defiro.engine.internal;

import org.springframework.stereotype.Component;

/** The order on the Câmara Municipal de Aveiro's letterhead. */
@Component
class LetterheadOrderRenderer implements OrderRenderer {

    private final LetterheadPdf pdf = new LetterheadPdf(Letterhead.CMA);

    @Override
    public byte[] render(LetterheadPdf.Document document) {
        return pdf.render(document);
    }
}
