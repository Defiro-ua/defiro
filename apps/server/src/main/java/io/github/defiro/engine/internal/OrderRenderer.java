package io.github.defiro.engine.internal;

/** Renders the reimbursement order a closing generates into the bytes of its PDF. */
interface OrderRenderer {

    byte[] render(LetterheadPdf.Document document);
}
