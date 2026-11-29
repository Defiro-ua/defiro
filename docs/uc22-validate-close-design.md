# UC22 · Validate and close a procedure: design

Specs: `apps/server/src/test/resources/features/engine/UC22-validate-close.feature` (Gherkin draft, `@wip`).
Decided with benny on 2026-11-29.

## Intent

The final validator (RH · Formação, for «Ajudas de custo») is the last person to look at a request before
it becomes a reimbursement order that Finance pays. UC22 makes sure they don't close one with conflicting
dates or missing evidence, and that closing leaves a final, archived document that UC23 serves.

## Goals

- The final validation screen lists automatic checks: the certificate dates against the trip, the
  receipts, and the earlier approvals (UC22 #1).
- A failed check is red and bold; the «Datas do certificado» field gets the solid red label
  «Não coincide com a deslocação» (#2).
- With conflicting dates, closing needs the confirmation «Verifiquei o certificado e aceito as datas como
  estão», which says why it is needed (#3). The server enforces it, not only the screen.
- The final validator can still return or reject (UC18) (#4).
- «Validar e fechar» generates the reimbursement order PDF on the CMA letterhead, stores it and closes the
  procedure (#5), shows «Procedimento fechado» with «Ver documento» (#6), and logs it (#7).

## Non-goals

- A letterhead or document template an administrator edits (post-MVP). MVP: CMA only, hardcoded.
- Checks a Workflow Manager configures. The three checks are the final-validation plugin's own.
- Regenerating or replacing a document. There is no path that does it.

## Anti-goals

- **A closing that can be undone.** Closing is final (benny, 2026-11-29). The archived order never goes stale.
- **A closed procedure without its document, or a document without a closed procedure.** Closing is atomic.
- **A document built on demand.** It would change if the letterhead, the logo or someone's job title changed
  later, and every view would pay the rendering cost.
- **Closing with conflicting dates by calling the API directly**, skipping the confirmation.

## Constraints

- **Load:** 1000+ concurrent users, uneven: most are submitting requests, fewer reviewing, fewest
  closing (benny). Closing is rare, so its cost is fine, but it must never hold a database connection or
  lock while doing CPU work, so it doesn't slow everyone else down.
- **The File store is a separate container** (architecture: «File store · attachments · generated PDFs»).
  One Postgres transaction cannot cover it. Today `TemporaryFileStore` keeps bytes in Postgres; UC15
  (Dinis) builds the real one.
- **Builds on unmerged branches:** UC17 (`feature/UC17-approve-document`: tasks, decisions, undo, first to
  act wins), UC23 (`claude/project-thread-xv41kx`: `engine.generated_document`, `GeneratedDocuments`, the
  closing notice and the document dialog; this branch starts from it) and the letterhead
  (`claude/project-thread-i8rfc3`: `Letterhead.CMA`, `LetterheadPdf`, Carlito).
- **The plugin contract** (`feature/UC13-step-contracts`, unmerged): `StepView.checks` (`CheckResult`) is
  where the final-validation plugin returns its checks, and `Entry.Done(outcome, documents)` is how
  document generation hands back a `GeneratedDocument`. UC22 uses these shapes so it moves onto the
  contract without changes when UC13 merges.
- Gherkin in Portuguese; MVP scope only.

## Approaches

| | Approach | Trade-off |
|---|---|---|
| **A (chosen)** | The server runs the checks and closes in one go: the final-validation plugin works out the checks, the server refuses a closing with conflicting dates and no confirmation, and generating, storing and closing happen as one atomic action. | One place for the rule; the API can't be used to skip it; a closed request always has its document. Closing takes as long as rendering one PDF. |
| B | The web works out the checks (reusing `certificateDates.ts`), the server just closes. | Fastest to build, but the rule lives in two places and the API can close without the confirmation. |
| C | Like A, but the PDF is generated after closing, in the background. | Closing returns faster, but «Ver documento» can find nothing for a while, and a failed generation needs its own retry and error state. |

benny chose **A**, and asked that closing be ACID.

**Generated at closing and stored, not built on demand** (benny, 2026-11-29): rendering HTML to PDF
(openhtmltopdf, fonts, logo) costs about a few hundred milliseconds of CPU (estimate, not measured);
reading a stored file is cheap. Stored, the cost is paid once per procedure; on demand, it's paid on every
view (UC23 previews and then downloads, so at least twice). A PDF is about 45 KB, so 10,000 procedures a
year is about 0.5 GB. And the archived order must stay exactly as issued.

## Decided

### «Validar e fechar» is its own action, not UC17's approval

On the UC17 branch, approving the last step closes the procedure, the button there reads «Aprovar», and
«Desfazer» can undo that closing. UC22 separates them:

- At a final-validation step the main button is «Validar e fechar», with «Fecha o procedimento e gera a
  ordem de reembolso.» under it. «Aprovar» is not offered there.
- The server action is its own: closing, with an optional `datesAccepted` flag. It is not the approve
  endpoint.
- **No «Desfazer» on closing.** The «Procedimento fechado» notice carries «Ver documento» only, and the
  server refuses to undo a closing. UC17's «Desfazer» stays as it is for every other decision.
- This settles UC23's open «undoing a closing» question: the document is written once and never replaced
  or deleted.

### The checks (final-validation plugin)

Run on the server against the newest version of the request, returned with the request when the final
validator opens it (`StepView.checks`), and run again inside the closing:

| Check | Passed | Failed |
|---|---|---|
| Certificate dates | «As datas do certificado coincidem com a deslocação.» | «As datas do certificado não coincidem com a deslocação.» + «O certificado indica D1 a D2 e a deslocação foi de D3 a D4.» |
| Receipts | «N comprovativos juntos.» / «1 comprovativo junto.» | «Não há comprovativos.» |
| Earlier steps | «Aprovado em todos os passos anteriores.» | — |

- Dates are compared by day: the certificate's start against the departure's day, its end against the
  return's day. With any of the four dates missing, the date check is not shown.
- The field ids are the prototype's (`partida`, `regresso`, `certIni`, `certFim`) until UC04 settles them,
  as `certificateDates.ts` does.
- **What counts as a receipt:** the receipts of the expense rows of the request's newest version. The
  certificate of attendance does not count. A request with no expenses fails the check, as in the
  prototype, but this doesn't block closing.
- **Field ids** (my call): the test glue maps «Datas do certificado» to one field today (`cert`); it is split
  into `certIni` and `certFim`, or the date check would never show.
- Only the date check asks for a confirmation (UC22 #3). A failed receipts check is shown red but does
  not block closing.
- Checks appear only at a final-validation step.
- The web keeps `certificateDates.ts` for the UC18 return message for now; the date rule itself is the
  server's.

### Closing is all-or-nothing

1. **Check, without locks.** Read the task and the procedure, run the checks. If the dates conflict and
   `datesAccepted` is not set, refuse: «Para fechar, confirme as datas ou devolva o pedido.» Nothing changes.
2. **Render, outside any transaction.** Build the order from the newest request version and the people as
   they are now, and render it on `Letterhead.CMA` through `LetterheadPdf`. No connection or lock is held
   while this runs.
3. **Store the bytes** in the File store under a new, unique key `generated/<uuid>`, with their SHA-256.
   First, in a short transaction of its own, the key goes into `engine.pending_document(storage_key,
   created_at)`. Nothing points at the bytes yet, so nobody can see them.
4. **One Postgres transaction** does the closing:
   - take the task with the existing conditional update (open, and this person a candidate): the first to
     act wins; anyone else gets «Este pedido já foi tratado por <nome>, <cargo>.»;
   - re-check that the request version is the one the PDF was rendered from, and run the date check again;
   - insert `engine.generated_document` (its primary key is the procedure, so a second one can't exist);
   - set the procedure to `closed` with `closed_at`;
   - delete the key's `pending_document` row;
   - append the history entries. The closing entry is its own action (`closed`), and UC23's
     `FinalDocuments.closedBy`, which looks for the newest `approved` entry today, is changed to find it.
   The commit is the moment the request is closed. Before it, nothing has changed.
5. **If the transaction fails or loses the race,** the stored bytes belong to no row. They are never
   served, because UC23 reads only through `generated_document`. A sweep takes the `pending_document`
   rows older than an hour, deletes their keys from the File store and then the rows. So the File store
   only needs one more operation, `delete(key)`, and the sweep never touches an attachment (my call; to
   agree with Dinis for UC15's store).
7. Today `GeneratedDocuments.store` writes the row and the bytes in one transaction, keyed by procedure id.
   It is split into the two steps above.
6. **If rendering or storing fails,** nothing was changed: the person sees «Não foi possível fechar o
   pedido. Tente outra vez daqui a pouco.», the task stays theirs, and the failure goes to the server log
   (the plugin contract's «records the failure in its history» is UC13's to wire up).

While the File store is `TemporaryFileStore` (Postgres), steps 3 and 4 could share one transaction; the
design above is kept anyway so nothing changes when UC15's store arrives.

### The reimbursement order

On the CMA letterhead (`docs/cma-letterhead.md`). Title «Ordem de reembolso», subtitle «Ajudas de custo ·
AC-2026-0147», file `ordem_reembolso_<reference>.pdf`. The lines, as in the prototype:

| Line | Value |
|---|---|
| Requerente | name (job title), as at the request's newest version |
| Unidade orgânica | the requester's unit |
| NIF, IBAN | from the answers, through the Engine (protected fields) |
| Deslocação | destino · motivo |
| Período | departure to return, dd/mm/aaaa hh:mm |
| Ajudas de custo · N dias | N × 47,65 € (the prototype's daily amount); N counts the trip's days, both ends included |
| Despesas com fatura | the sum of the expense amounts |
| Total a reembolsar | allowance + expenses |
| Validado por | closer's name (job title) a dd/mm/aaaa |

Note: «Documento gerado pela defiro quando o procedimento foi fechado. O pagamento é feito por
transferência para o IBAN indicado.»

**Days paid when the dates conflict** (my call, as in the prototype): the trip's dates, even when the
certificate's were accepted «como estão». A validator who doesn't accept them returns the request.

### What UC22 needs from UC15 (benny, 2026-11-29)

UC15 (Dinis) isn't started, so UC22 defines what it needs and UC15 builds to it. In the newest version's
`answers`, by field id:

| Field | Shape | Used for |
|---|---|---|
| `despesas` | list of `{ tipo, desc, data, valor, comprovativo }`: `data` an ISO date, `valor` a decimal in euros as a string (`"24.10"`, never a float), `comprovativo` the id of an `engine.file` of this version | the receipts check, «Despesas com fatura», the total |
| `certificado` | the id of an `engine.file`, apart from the expenses | not counted as a receipt |
| `certIni`, `certFim` | ISO dates | the date check |
| `partida`, `regresso` | ISO date and time | the date check, «Período», the days |

And from the File store: `delete(key)`, for the sweep of PDFs left by a failed closing. Until UC15, the
test seed writes these answers and `TemporaryFileStore` implements `delete`.

### The notice and the history

- Back in the inbox: «Procedimento fechado», «AC-2026-0147: foi gerado o documento final. Ana Ferreira
  (Técnica Superior) já o pode transferir.», with «Ver documento» and no «Desfazer».
- History, newest first: «Documento gerado: ordem_reembolso_AC-2026-0147.pdf» and «Joana Pires, Técnica de
  Recursos Humanos, validou e fechou o procedimento». When the dates were accepted as they are, the
  second entry ends «, aceitando as datas do certificado como estão» (my proposal, not in the prototype).

## Left to the builder

- The endpoint's path and payload names; the exception names; how the sweep is scheduled.
- Whether the checks live in `plugins/final-validation` now or in the Engine until UC13 merges, as long as
  they come back in `CheckResult`'s shape.
- How `LetterheadPdf` is brought onto this branch (merge or cherry-pick of `claude/project-thread-i8rfc3`).
- The IT that proves the race and the atomicity (`FinalValidationIT`): two closers at once give one
  closing and one document; a failing generator leaves the procedure untouched.
