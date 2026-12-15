# UC22 · Validate and close a procedure: design

Specs: `apps/server/src/test/resources/features/engine/UC22-validate-close.feature` (Gherkin draft, `@wip`).
Decided with benny on 2026-11-29. UC18's draft names Bernardo for UC22's automatic checks.

## Intent

The final validator (RH · Formação, for «Ajudas de custo») is the last person to look at a request before
it becomes a reimbursement order that Finance pays. UC22 makes sure they don't close one with conflicting
dates or missing evidence, and that closing leaves a final, archived document that UC23 serves.

## Goals

- The final validation screen lists automatic checks: the certificate dates against the trip, the
  receipts, and the earlier approvals (UC22 #1).
- A failed check is red and bold; the certificate date that doesn't match gets the solid red label
  «Não coincide com a deslocação» (#2).
- With conflicting dates, closing needs the confirmation «Verifiquei o certificado e aceito as datas como
  estão», which says why it is needed (#3). The server enforces it, not only the screen.
- The final validator can still return or reject (UC18) (#4).
- «Validar e fechar» generates the reimbursement order PDF on the CMA letterhead, stores it and closes the
  procedure (#5), shows «Procedimento fechado» with «Ver documento» (#6), and logs it (#7).

## Non-goals

- A letterhead or document template an administrator edits (post-MVP). MVP: CMA only, hardcoded.
- Checks a Workflow Manager configures. The three checks are the final-validation step's own.
- Regenerating or replacing a document. There is no path that does it.
- The legal allowance table (pay levels, part days). MVP uses the prototype's flat daily amount (see
  [Open with the CMA](#open-with-the-cma)).

## Anti-goals

- **A closing that can be undone.** Closing is final (benny, 2026-11-29). The archived order never goes stale.
- **A closed procedure without its document, or a document without a closed procedure.** Closing is atomic.
- **A document built on demand.** It would change if the letterhead, the logo or someone's job title changed
  later, and every view would pay the rendering cost.
- **Closing with conflicting dates by calling the API directly**, skipping the confirmation.
- **Holding a database connection or lock while rendering.** With 1000+ people submitting, a slow closing
  must never slow anyone else.

## Constraints

- **Load:** 1000+ concurrent users, uneven: most are submitting requests, fewer reviewing, fewest
  closing (benny). Closing is rare, so a few hundred milliseconds for it is fine; what matters is that it
  doesn't hold shared resources while it works.
- **The File store is a separate container** (architecture: «File store · attachments · generated PDFs»).
  One Postgres transaction cannot cover it. Today `TemporaryFileStore` keeps bytes in Postgres
  (`engine.file_content`); UC15 (Dinis) builds the real one.
- **What UC22 builds on, and where it stands (2026-11-29):**
  - `feature/UC17-approve-document` is the current engine: UC13's tables (#65 merged into it), the plugin
    contract in `packages/plugin-sdk` (`StepView.checks` as `CheckResult`, `Entry.Done` with
    `GeneratedDocument`), answers by field id with typed values, `engine.participant`, taking a task,
    decisions, undo and `Waits`. No plugin in `plugins/` has code yet; only their descriptors are in
    `BuiltInPlugins`.
  - UC23 (`claude/project-thread-xv41kx`: `engine.generated_document`, `GeneratedDocuments`, the closing
    notice, the document dialog) was built on an **older** UC17, before the move to UC13's tables. This
    branch starts from it, so UC23 has to be brought onto the current UC17 before UC22 is built.
  - The letterhead (`claude/project-thread-i8rfc3`: `Letterhead.CMA`, `LetterheadPdf`, Carlito).
- Gherkin in Portuguese; MVP scope only; examples from the prototype.

## Approaches

| | Approach | Trade-off |
|---|---|---|
| **A (chosen)** | The server runs the checks and closes in one go: it works out the checks, refuses a closing with conflicting dates and no confirmation, and generating, storing and closing happen as one atomic action. | One place for the rule; the API can't be used to skip it; a closed request always has its document. Closing takes as long as rendering one PDF. |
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

On the UC17 branch, approving the last step closes the procedure (`Outcome.APPROVED` ends as `closed`), the
button reads «Aprovar», and «Desfazer» can undo that closing (`procedures.takeBack`). UC22 separates them:

- At a final-validation step the main button is «Validar e fechar», with «Fecha o procedimento e gera a
  ordem de reembolso.» under it. «Aprovar» is not offered there, and the approve endpoint refuses a
  final-validation task.
- The server action is its own: closing, with an optional `datesAccepted` flag. The task's outcome stays
  `approved`, the final-validation plugin's outcome in `BuiltInPlugins`, so the workflow's transitions
  don't change; the history entry is the action `closed` (already allowed by the audit table).
- **No «Desfazer» on closing.** The «Procedimento fechado» notice carries «Ver documento» only.
  `Decisions.undo` refuses a closing explicitly, with «Um procedimento fechado não pode ser reaberto.»
  (my wording), instead of relying on not finding an `approved` entry. UC17's «Desfazer» stays as it is
  for every other decision, including a reject at the final step.
- **A confirmation before closing** (benny, 2026-11-29), since closing can't be undone. «Validar e fechar»
  opens a small dialog: «Validar e fechar o procedimento?», «AC-2026-0122 fica fechado e é gerada a ordem
  de reembolso. Um procedimento fechado não pode ser reaberto.» (wording is my proposal), with «Cancelar»
  and «Validar e fechar». Focus starts on «Cancelar», the choice that changes nothing; Escape cancels;
  cancelling returns focus to «Validar e fechar». With conflicting dates, the dates checkbox comes first:
  unchecked, the error shows and the dialog doesn't open. The dialog is only the screen's: the server's
  rules don't change, and the button is disabled while the closing runs. This replaces the prototype's
  closing in one click; UC17's «2 clicks, no confirmation» stays for approving.
- Once closed, the decision before it can't be undone either: UC17 already refuses, because the task it
  opened is no longer open («Já não é possível desfazer: o pedido já foi tratado no passo «Validação final».»).
- This settles UC23's open «undoing a closing» question: the document is written once and never replaced
  or deleted.
- **Archived** means: the procedure is `closed`, no task is open on it, nothing on it can be decided,
  noted (UC19) or undone, and it shows as «Fechado a …» in «Os meus pedidos» (UC23).

### The checks

Run on the server against the newest version of the request, returned with the request when the final
validator opens it (`StepView.checks`), and run again when closing:

| Check | Passed | Failed |
|---|---|---|
| Certificate dates | «As datas do certificado coincidem com a deslocação.» | «As datas do certificado não coincidem com a deslocação.» + «O certificado indica D1 a D2 e a deslocação foi de D3 a D4.» |
| Receipts | «N comprovativos juntos.» / «1 comprovativo junto.» | «Não há comprovativos.» |
| Earlier steps | «Aprovado em todos os passos anteriores.» | — |

- Dates are compared by day, in Europe/Lisbon: `certIni` against the departure's day (`partida`),
  `certFim` against the return's day (`regresso`). With any of the four missing, the date check is not
  shown. These ids are already the form's on the UC17 branch («Início do certificado», «Fim do certificado»).
- The red label goes on the certificate date that doesn't match, not on both (my call: the prototype had
  one field for both dates).
- **What counts as a receipt** (my call): the receipt of each expense row of the newest version. The
  certificate of attendance does not count. The prototype counted every attachment, certificate included
  («3 comprovativos juntos.» for AC-2026-0122); here it is 2. A request with no expenses fails the check,
  as in the prototype, but this doesn't block closing.
- Only the date check asks for a confirmation (UC22 #3).
- Checks appear only at a final-validation step.
- The rule is the server's. The web keeps `certificateDates.ts` only to fill in UC18's return message,
  until it can take the text from the check.

### Closing is all-or-nothing

Decisions on the UC17 branch already run in one transaction, and the one row everyone contends for is the
final-validation task: deciding it (`Tasks.decide`: `completed_at is null and taken_by = me`) and
withdrawing it when the decision before is undone (`Tasks.withdraw`) are both conditional updates of that
row, so exactly one of them wins under Postgres's default READ COMMITTED. No stricter isolation and no
table locks are needed. UC22 keeps that, and moves the slow work out of the transaction:

1. **Check, without writing.** The person must be a candidate and have taken the task (UC17). Run the
   checks. If the dates conflict and `datesAccepted` is not set, refuse: «Para fechar, confirme as datas ou
   devolva o pedido.» Nothing changes.
2. **Render, outside any transaction.** Build the order from the newest request version, the requester as
   that version keeps them (`request_data.requester`), and the closer as they are now. Take one instant,
   "now", for the closing and use it for the PDF's date, `closed_at` and the history, in Europe/Lisbon.
   Render it on `Letterhead.CMA` through `LetterheadPdf`. No connection or lock is held meanwhile.
3. **Reserve, then store.** In a short transaction of its own, insert the key `generated/<uuid>` into
   `engine.pending_document (storage_key, created_at)`. Then put the bytes in the File store under that key,
   with their SHA-256. Nothing points at them yet, so nobody can see them.
4. **One transaction does the closing:**
   - decide the task with the conditional update: if it fails, the person is told who acted first, as
     UC17 does («Este pedido já foi tratado por …», or «Aguarde um momento, … está a alterar o passo
     anterior.» when the decision before was undone and the task withdrawn);
   - check that the newest version is the one the PDF was rendered from (belt and braces: while the task
     is open, nothing else can change the data);
   - insert `engine.generated_document` (its primary key is the procedure, so a second one can't exist);
   - set the procedure to `closed` with `closed_at`;
   - delete the key's `pending_document` row;
   - append the history entries (`closed`, then the generated document).
   The commit is the moment the request is closed. Before it, nothing has changed.
5. **Twice in a row** (a double click, a retry): if the task is already decided by this same person as a
   closing, answer as the first time did, with the same document. Nobody is told they were beaten by
   themselves. The web also disables «Validar e fechar» while it waits.
6. **If rendering or storing fails,** nothing was changed: the person sees «Não foi possível fechar o
   pedido. Tente outra vez daqui a pouco.», the task stays theirs, and the failure goes to the server log.
   Recording it in the history (the plugin contract's «records the failure») is UC13's to wire up.
7. **Leftovers.** If the transaction fails or loses, the stored bytes belong to no row. They are never
   served, because UC23 reads only through `generated_document`. A sweep takes the `pending_document` rows
   older than an hour whose key no `generated_document` has, deletes the key from the File store, then the
   row. So the File store needs one more operation, `delete(key)`, and the sweep can never touch an
   attachment (my call; to agree with Dinis for UC15's store).
8. Today UC23's `GeneratedDocuments.store` writes the row and the bytes in one transaction, keyed by the
   procedure's id. It is split into steps 3 and 4.

While the File store is `TemporaryFileStore`, steps 3 and 4 could share one transaction; the design above
is kept anyway, so nothing changes when UC15's store arrives.

### The reimbursement order

On the CMA letterhead (`docs/cma-letterhead.md`). Title «Ordem de reembolso», subtitle «Ajudas de custo ·
AC-2026-0122», file `ordem_reembolso_<reference>.pdf`. The lines, as in the prototype:

| Line | Value |
|---|---|
| Requerente | name (job title), as the newest version keeps them |
| Unidade orgânica | the requester's unit, likewise |
| NIF, IBAN | from the answers, through the Engine (protected fields) |
| Deslocação | destino · motivo |
| Período | departure to return, dd/mm/aaaa hh:mm |
| Ajudas de custo · N dias | N × 47,65 €; N counts the trip's days, both ends included |
| Despesas com fatura | the sum of the expense amounts |
| Total a reembolsar | allowance + expenses |
| Validado por | closer's name (job title) a dd/mm/aaaa |

Note: «Documento gerado pela defiro quando o procedimento foi fechado. O pagamento é feito por
transferência para o IBAN indicado.»

- **Money** is `BigDecimal` in euros, never `double`, rounded half-up to the cent, written «1 234,56 €».
  The daily amount 47,65 € is the prototype's, kept in one constant.
- **Days paid when the dates conflict** (my call, as in the prototype): the trip's dates, even when the
  certificate's were accepted «como estão». A validator who doesn't accept them returns the request.

### What UC22 needs from UC15 (benny, 2026-11-29)

UC15 (Dinis) isn't started, so UC22 defines what it needs and UC15 builds to it. In the newest version's
`answers`, by field id:

| Field | Shape | Used for |
|---|---|---|
| `despesas` | list of `{ tipo, desc, data, valor, comprovativo }`: `data` an ISO date, `valor` a decimal in euros as a string (`"24.10"`, never a float), `comprovativo` the id of an `engine.file` of this procedure (from any version, since a correction keeps the earlier files) | the receipts check, «Despesas com fatura», the total |
| `certificado` | the id of an `engine.file` of this procedure, apart from the expenses | not counted as a receipt |
| `certIni`, `certFim` | ISO dates (already on UC17) | the date check |
| `partida`, `regresso` | ISO date and time (already on UC17) | the date check, «Período», the days |

And from the File store: `delete(key)`. Until UC15, the test seed writes these answers and
`TemporaryFileStore` implements `delete`.

### The notice and the history

- Back in the inbox: «Procedimento fechado», «AC-2026-0122: foi gerado o documento final. Pedro Sousa
  (Técnico Superior) já o pode transferir.», with «Ver documento» and no «Desfazer».
- History, newest first: «Documento gerado: ordem_reembolso_AC-2026-0122.pdf» and «Joana Pires, Técnica de
  Recursos Humanos, validou e fechou o procedimento». With the dates accepted as they are, the second ends
  «, aceitando as datas do certificado como estão» (my proposal, not in the prototype). With notes from the
  validator (UC19), it ends « com 1 nota» / « com N notas», as the prototype does; the notes don't go to
  the requester, since nothing is returned.
- UC23's `FinalDocuments.closedBy` finds the closer from the newest `approved` entry today; it changes to
  the `closed` entry.

## Left to the builder

- The endpoint's path and payload names; the exception names; how the sweep is scheduled.
- Whether the checks live in `plugins/final-validation` now or in the Engine until plugins are loaded, as
  long as they come back in `CheckResult`'s shape.
- How UC23 and the letterhead are brought onto the current UC17 (rebase, merge or cherry-pick).
- `FinalValidationIT`: closing racing an undo of the step before gives exactly one of the two; a failing
  generator leaves the procedure untouched; a double closing gives one document; a leftover is swept.

## Open with the CMA

- **The allowance amounts.** By law (Decreto-Lei 106/98) the daily amount depends on the person's pay
  level, and part days count by the hours of departure and return. The prototype's flat 47,65 € × days is a
  stand-in. The CMA should confirm the rule before the order is used for real payments.
- As in `docs/cma-letterhead.md`: the official logo, and which unit and form code go on the order.

## Found along the way, outside UC22

- UC23's rule «only the requester and the closer open the document» was written before UC17 added
  `engine.participant` (the requester and every candidate of every task). When UC23 moves onto the current
  UC17, the team has to choose which one decides who opens the document.
