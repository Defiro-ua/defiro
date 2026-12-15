# CMA letterhead for generated documents

The documents DEFIRO generates (first, UC22's «Ordem de reembolso») look like the Câmara Municipal de
Aveiro's own documents. For the MVP this is one hardcoded letterhead; a letterhead an administrator
edits is post-MVP.

## The model

The CMA's request forms on cm-aveiro.pt (Serviços › Requerimentos, read on 2026-11-29) come in three
styles. We follow the newest, the «Apoio às Associações» forms, which carry the current brand:

- A4, about 25 mm side margins.
- Logo top left (the boxed «AVEIRO / CÂMARA MUNICIPAL» wordmark, about 18 mm), nothing beside it.
- Title in a full-width box, centred, bold capitals.
- Numbered sections «1. REQUERENTE», «2. …» in bordered bars, bold capitals; data in ruled label/value
  tables.
- Calibri.
- Footer in two columns: address, phone and NIPC on the left; e-mail and website on the right, then
  «Página X de Y» in bold.

Left out on purpose: the Centro 2020 / EU funding strip and the section pictograms of those forms.

## Where it lives

- `engine/internal/Letterhead.java`: who issues the document, the logo, the footer lines. `Letterhead.CMA`
  is the only one. `withUnit(...)` adds the issuing organic unit under the logo; it is optional because
  we don't know yet which unit the CMA wants on each document.
- `engine/internal/LetterheadPdf.java`: lays a document (title, reference, sections of rows, note) out on a
  letterhead as PDF, with openhtmltopdf. UC22 fills in the data; it writes no layout.
- `resources/documents/letterhead.css`: margins, sizes, borders.
- `resources/documents/cma/logo.png`: **a placeholder**. Replace the file with the official logo when the
  CMA sends it (PNG, square, high resolution).
- `resources/documents/fonts/`: Carlito, under the SIL Open Font Licence (`Carlito-OFL.txt`).

## Font

Calibri is licensed by Microsoft/Monotype with Windows and Office; a Linux server embedding it in the PDFs
it generates would need a server licence. Carlito has the same letter widths, so the layout is the same.
To switch, replace the font files and `LetterheadPdf.FONT`.

PDFBox 3 applies the font's ligatures, and Carlito's «ti» ligature has no Unicode value, so «Destino» was
copied and searched as «Des no». `LetterheadPdf` hides the font's GSUB table from PDFBox in memory; the
font file is unchanged.

## Open with the CMA

- The official logo file, and their internal document template (ofício/informação) if they have one.
- Which organic unit, and which form code, if any, go on each generated document.
