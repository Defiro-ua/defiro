# UC22 · Validate and close a procedure: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** At a final-validation step the server runs the automatic checks, and «Validar e fechar» closes the
procedure for good: it renders the reimbursement order on the CMA letterhead once, stores it, and closes, all
or nothing.

**Architecture:** A new `Closings` service does what the design's «Closing is all-or-nothing» lists: check
without writing, render outside any transaction, reserve and store the bytes, then one short transaction that
decides the task, records the document, closes the procedure and writes the history. The checks
(`FinalChecks`) and the order (`ReimbursementOrder`) are pure classes. The web shows the checks, the dates
confirmation, the closing dialog and the «Procedimento fechado» notice that UC23 already opens the document from.

**Tech Stack:** Java 21, Spring Boot (JdbcClient, `TransactionTemplate`), PostgreSQL + Flyway, openhtmltopdf
(via UC23's letterhead branch), Cucumber (Portuguese steps) + Playwright, React + Vitest.

**Spec:** `docs/uc22-validate-close-design.md` and
`apps/server/src/test/resources/features/engine/UC22-validate-close.feature`, from branch
`claude/project-thread-04xkaf` (brought in by Task 1). The design is the authority; the feature file is the
behaviour to make pass.

**Branch:** `claude/project-thread-jw8kaa`, started from `origin/feature/UC17-approve-document` (the current
engine). Push the branch; no pull request unless benny asks (AGENTS.md).

## Global Constraints

- Read `AGENTS.md` first. JDK 21; `./mvnw spotless:apply` before each commit; `npm run check` in `apps/web` for web tasks.
- Never edit an existing Flyway migration: add new ones. UC23's own migration is not on `develop` yet, so Task 1 may rename it.
- Docker is needed for ITs and Cucumber. If `docker ps` fails, start it: `dockerd > /tmp/dockerd.log 2>&1 &` and wait until `docker ps` works.
- Text people see is Portuguese, exactly as below; code, comments and commits are English, Conventional Commits with the story as scope: `feat(engine): ... (UC22)`.
- Never skip, disable or loosen a test to get green.
- Closing is final: no «Desfazer» on «Procedimento fechado», and no path regenerates, replaces or deletes a stored document.
- No database connection or lock is held while the PDF renders.
- Money is `BigDecimal` in euros, rounded `HALF_UP` to the cent, never `double`. Shown as `1 234,56 €` (space U+0020 between thousands and before `€`, comma for decimals). Daily allowance `47.65` in one constant.
- Dates compare by day; answers keep dates as `yyyy-MM-dd` and dates and times as `yyyy-MM-ddTHH:mm` (local, Europe/Lisbon). Shown as `dd/MM/yyyy` and `dd/MM/yyyy HH:mm`.
- One instant for a closing: the PDF's date, `closed_at` and both history entries, from a `java.time.Clock` bean, in Europe/Lisbon.
- Field ids (UC17's form and the design's UC15 contract): `motivo`, `destino`, `partida`, `regresso`, `certIni`, `certFim`, `nif`, `iban`, `despesas` (list of `{tipo, desc, data, valor, comprovativo}`, `valor` a decimal string such as `"24.10"`, `comprovativo` an `engine.file` id), `certificado` (an `engine.file` id).
- The final-validation step is the step whose `plugin().id()` is `final-validation`. Its approved transition ends the procedure; the task's outcome stays `approved`.
- Exact texts:
  - checks: `As datas do certificado coincidem com a deslocação.` / `As datas do certificado não coincidem com a deslocação.` + detail `O certificado indica D1 a D2 e a deslocação foi de D3 a D4.`; `1 comprovativo junto.` / `N comprovativos juntos.` / `Não há comprovativos.`; `Aprovado em todos os passos anteriores.`
  - field label: `Não coincide com a deslocação`
  - dates confirmation: `Verifiquei o certificado e aceito as datas como estão`; help `Obrigatório para validar e fechar. Se não aceita as datas, use «Devolver para correção», em baixo.`; error and server refusal `Para fechar, confirme as datas ou devolva o pedido.`
  - button `Validar e fechar`, under it `Fecha o procedimento e gera a ordem de reembolso.`
  - dialog: title `Validar e fechar o procedimento?`, text `<ref> fica fechado e é gerada a ordem de reembolso. Um procedimento fechado não pode ser reaberto.`, buttons `Cancelar` and `Validar e fechar`
  - notice: `Procedimento fechado`, `<ref>: foi gerado o documento final. <Nome> (<Cargo>) já o pode transferir.`, with «Ver documento»
  - failure: `Não foi possível fechar o pedido. Tente outra vez daqui a pouco.`
  - undo refused: `Um procedimento fechado não pode ser reaberto.`
  - history: `<Nome>, <Cargo>, validou e fechou o procedimento` (+ ` com 1 nota` / ` com N notas`) (+ `, aceitando as datas do certificado como estão`); `Documento gerado: ordem_reembolso_<ref>.pdf`
  - order: title `Ordem de reembolso`, subtitle `<workflow> · <ref>`, file `ordem_reembolso_<ref>.pdf`, note `Documento gerado pela defiro quando o procedimento foi fechado. O pagamento é feito por transferência para o IBAN indicado.`

## Rulings made while planning (and what each costs if wrong)

1. **Who may open the document** (design, «Found along the way»): UC23's rule stays, the requester and whoever closed it, since its reviewed feature says so. If the team picks `engine.participant`, it is one condition in `FinalDocuments.open`.
2. The checks travel in an Engine record `FinalChecks.Check(name, passed, message, detail, fields)`, not the plugin SDK's `CheckResult`, because the screen needs the failing detail and the fields to label, and the SDK is a shared contract. Cost: a mapping when plugins are loaded.
3. Checks are returned only to a candidate of the open final-validation task. Cost: one condition.
4. With both certificate dates wrong, both fields get the label (the design only covers one being wrong).
5. A receipt is an expense row with a non-blank `comprovativo`.
6. The order's four sections are `Requerente` (Requerente, Unidade orgânica, NIF, IBAN), `Deslocação` (Deslocação, Período), `Montantes` (the three amounts) and `Validação` (Validado por). `LetterheadPdf` numbers them.
7. A new audit action `generated` for «Documento gerado». Both entries carry the closing's task.
8. With notes and accepted dates: `… validou e fechou o procedimento com 1 nota, aceitando as datas do certificado como estão`.
9. Endpoint `POST /api/engine/tasks/{id}/close` with body `{"datesAccepted": true|false}` (missing body = false). 422 for refused dates or a non-final step, 409 for someone first / waiting / undo refused, 503 for a failed generation.
10. `approve` on a final-validation task is refused with `InvalidDecisionException` (422). Existing ITs that approve a two-step workflow's last step change that step's plugin to `review`, which keeps what they test.
11. Acceptance seeding: since `request_data` can't change, the Portuguese «submeteu … com» step holds the answers until the Background's «os dois pedidos foram aprovados…» step submits them with the expenses and certificate; «não tem despesas» adds a version 2 of the data without `despesas` (seed shortcut, UC15/UC20 are not under test).
12. The sweep runs every 15 minutes (`@Scheduled(fixedDelayString = "PT15M")`) and takes leftovers older than one hour.

## Review Focus

1. **Amounts that don't add up as decimals:** `valor` strings like `"24.1"`, `"0.05"`, `"1234.5"` must sum to exact cents and print `1 234,50 €`; a missing or malformed `valor` must fail the closing visibly (ClosingFailed), not print 0. Test in Task 4.
2. **A double click or a retry:** the second `close` by the same person returns the same document and writes nothing, also when both run at once. Test in Task 5.
3. **Closing racing an undo of the step before:** exactly one wins, and a closed procedure always has its document. Test in Task 5.
4. **Missing pieces of the request:** no `despesas` key, `despesas: null`, an expense without `comprovativo`, a missing `certFim`, a requester with no job title: the checks and the order must still come out (no date check; «Não há comprovativos.»; `Pedro Sousa` without parentheses). Tests in Tasks 3 and 4.
5. **A failure after the bytes were stored:** the transaction loses or fails after `put`; the bytes are never served and the sweep removes them, never touching an attachment's key. Test in Tasks 2 and 5.

---

### Task 1: Bring UC23, the letterhead and the UC22 spec onto the current UC17

**Model:** most capable (judgment across a big merge).

**Files:**
- Merge: `origin/claude/project-thread-i8rfc3` (letterhead, merges cleanly), then `origin/claude/project-thread-xv41kx` (UC23; conflicts in `Files.java`, `Procedures.java`, `WebBrowser.java`, `RequestSteps.java`, `ProcedureSeed.java`, `apps/web/src/api/engine.test.ts`, `apps/web/src/pages/RequestPage.tsx`, `apps/web/src/review/notices.ts`).
- Then take from `origin/claude/project-thread-04xkaf` only `docs/uc22-validate-close-design.md` and `apps/server/src/test/resources/features/engine/UC22-validate-close.feature` (`git checkout origin/claude/project-thread-04xkaf -- <paths>`).
- Rename `V2026_11_27_1__engine_generated_document.sql` to `V2026_11_29_1__engine_generated_document.sql` so it runs after UC17's `V2026_11_28_1`.
- Port UC23's server code to UC13's tables: `engine.procedure` has `state`, `current_step`, `requester uuid`, `started_at`; people are `PersonIds.of(person)` (UUID); files have `version`, not `document_id`; `Decisions.APPROVED` doesn't exist (use `Outcome.APPROVED.code()`). Affected: `Procedures.Mine`/`of(...)`, `FinalDocuments`, `MyRequestsController`, `RequestController.document`, `ProcedureSeed.closedAt/generated/forget`, `DocumentoSteps`, `DocumentoScreenSteps`, `TryUc23`, and the three UC23 ITs.

**Interfaces:**
- Produces: everything UC23 had (`GeneratedDocuments`, `FinalDocuments`, `Digests`, `/api/engine/my-requests`, `/api/engine/procedures/{ref}/document`, `DocumentDialog`, «Os meus pedidos», the closing notice's «Ver documento»), plus `Letterhead.CMA` and `LetterheadPdf`, all on the current engine.

- [ ] **Step 1:** Do the two merges, resolve every conflict keeping UC17's current behaviour and adding UC23's. Keep UC17's `Files.sha256` replaced by `Digests.sha256`.
- [ ] **Step 2:** Port UC23's server code and tests to the current schema and identity as listed above. Keep FinalDocuments' rule (requester or closer; ruling 1).
- [ ] **Step 3:** Run: `./mvnw verify -pl apps/server -am -DskipUTs -Dit.test='GeneratedDocumentsIT,FinalDocumentsIT,MyRequestsIT,LetterheadPdfTest' -Dfailsafe.failIfNoSpecifiedTests=false` (adjust to the project's IT selection flags) and `./mvnw verify -DskipUTs -Dcucumber.filter.tags="(@UC17 or @UC18 or @UC19 or @UC23) and not @wip and not @browser"`. Expected: all pass. Then the same tags with `@browser`. Expected: pass.
- [ ] **Step 4:** In `apps/web`: `npm run check` and `npm test`. Expected: clean, all pass.
- [ ] **Step 5:** Commit as merge commits plus one `refactor(engine): UC23 on UC13's tables (UC23)` commit, and one `docs(UC22): design and draft scenarios` commit.

---

### Task 2: Reserve, store, record and sweep generated documents

**Model:** most capable (transaction boundaries).

**Files:**
- Create: `apps/server/src/main/resources/db/migration/engine/V2026_11_29_2__engine_closing.sql`
- Modify: `FileStore.java`, `TemporaryFileStore.java`, `GeneratedDocuments.java`, `ProcedureSeed.java` (its `generated` helper)
- Create: `PendingDocumentSweep.java` (all in `apps/server/src/main/java/io/github/defiro/engine/internal/`)
- Test: `apps/server/src/test/java/io/github/defiro/engine/internal/GeneratedDocumentsIT.java`

**Interfaces:**
- Produces:
  - `FileStore.delete(String key)`: removes the bytes; no error if there are none.
  - `GeneratedDocuments.Document(UUID procedure, String filename, String mediaType, String storageKey, String sha256)`
  - `String GeneratedDocuments.reserve()`: own short transaction; inserts `engine.pending_document(storage_key)` with key `generated/<random uuid>`; returns the key.
  - `void GeneratedDocuments.put(String key, byte[] content)`: bytes into the File store, no transaction needed.
  - `Document GeneratedDocuments.record(UUID procedure, String filename, String mediaType, String key, String sha256)`: `@Transactional(propagation = MANDATORY)`; inserts `engine.generated_document` and deletes the key's `pending_document` row. A second one for the procedure is a `DuplicateKeyException`.
  - `int GeneratedDocuments.sweep(Duration olderThan)`: for each `pending_document` older than that whose key no `generated_document` has, `FileStore.delete(key)` then delete the row; returns how many.
  - `GeneratedDocuments.store(...)` is removed; `of(procedure)` and `content(document)` stay (content reads by `storageKey`).

Migration: `create table engine.pending_document (storage_key varchar(255) primary key, created_at timestamptz not null default now());` and the audit action constraint re-created with `'generated'` added to UC17's list.

- [ ] **Step 1: Write the failing tests** in `GeneratedDocumentsIT`: `aReservedKeyIsRecordedOnceAndNoLongerPending`, `aSecondDocumentForTheProcedureIsRefused`, `sweepRemovesLeftoversOlderThanTheLimit` (reserve + put, backdate `created_at` by 2 h, `sweep(Duration.ofHours(1)) == 1`, `FileStore.get(key)` empty, row gone), `sweepLeavesRecentLeftoversAndRecordedDocuments`, `sweepNeverTouchesAnAttachment` (an `engine.file`'s key is not in `pending_document`, its bytes stay).
- [ ] **Step 2:** Run `GeneratedDocumentsIT`. Expected: FAIL (no table, no methods).
- [ ] **Step 3:** Implement the migration and the interfaces above. `PendingDocumentSweep`: `@Component` with `@Scheduled(fixedDelayString = "PT15M")` calling `sweep(Duration.ofHours(1))` and logging the count when > 0; add `@EnableScheduling` on an engine `@Configuration` if the app has none (check first; tests must not depend on the timer). Update `ProcedureSeed.generated` to reserve, put and record in one `TransactionTemplate`.
- [ ] **Step 4:** Run `GeneratedDocumentsIT`, `FinalDocumentsIT`, and `@UC23 and not @wip and not @browser`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(engine): generated documents are reserved, stored, then recorded, and leftovers swept (UC22)`.

---

### Task 3: The final checks

**Model:** cheap-to-mid (one pure class with exact values).

**Files:**
- Create: `apps/server/src/main/java/io/github/defiro/engine/internal/FinalChecks.java`
- Test: `apps/server/src/test/java/io/github/defiro/engine/internal/FinalChecksTest.java`

**Interfaces:**
- Produces: `final class FinalChecks` with
  - `record Check(String name, boolean passed, String message, String detail, List<String> fields)`
  - constants `DATES = "certificate-dates"`, `RECEIPTS = "receipts"`, `EARLIER_STEPS = "earlier-steps"`
  - `static List<Check> of(Map<String, Object> answers)`: in the order dates, receipts, earlier steps
  - `static boolean datesConflict(List<Check> checks)`

Rules: the date check is left out if any of `certIni`, `certFim`, `partida`, `regresso` is missing or not ISO; it fails if `certIni` ≠ the day of `partida` or `certFim` ≠ the day of `regresso`, with `fields` naming each certificate field that differs (ruling 4) and `detail` as in Global Constraints with dates `dd/MM/yyyy`. Receipts per ruling 5. Earlier steps always passes. `detail` is null and `fields` empty for a passed check.

- [ ] **Step 1: Write the failing tests:**
  - `datesThatMatchPass`: AC-2026-0122's answers (`partida 2026-10-23T08:00`, `regresso 2026-10-24T18:30`, `certIni 2026-10-23`, `certFim 2026-10-24`, two expenses with receipts) → `[Check(DATES, true, "As datas do certificado coincidem com a deslocação.", null, []), Check(RECEIPTS, true, "2 comprovativos juntos.", null, []), Check(EARLIER_STEPS, true, "Aprovado em todos os passos anteriores.", null, [])]`
  - `datesThatDoNotMatchFailAndSayWhy`: AC-2026-0119 (`2026-11-02T07:45`, `2026-11-04T20:00`, `2026-11-02`, `2026-11-03`) → dates check `passed false`, message `As datas do certificado não coincidem com a deslocação.`, detail `O certificado indica 02/11/2026 a 03/11/2026 e a deslocação foi de 02/11/2026 a 04/11/2026.`, fields `["certFim"]`; `datesConflict` true
  - `bothCertificateDatesWrongLabelsBoth` → fields `["certIni", "certFim"]`
  - `oneReceipt` → `1 comprovativo junto.`; `noExpensesFails` (no key, `null`, empty list) → `Check(RECEIPTS, false, "Não há comprovativos.", null, [])`; `anExpenseWithoutReceiptIsNotCounted`
  - `aMissingDateLeavesTheDateCheckOut` (no `certFim`) → only receipts and earlier steps; `datesConflict` false
- [ ] **Step 2:** Run `./mvnw verify -pl apps/server -am -DskipITs -Dtest=FinalChecksTest -Dsurefire.failIfNoSpecifiedTests=false`. Expected: FAIL (no class).
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Same command. Expected: PASS.
- [ ] **Step 5:** Commit `feat(engine): the final validation's automatic checks (UC22)`.

---

### Task 4: The reimbursement order

**Model:** cheap-to-mid (pure class, exact values).

**Files:**
- Create: `apps/server/src/main/java/io/github/defiro/engine/internal/ReimbursementOrder.java`
- Test: `apps/server/src/test/java/io/github/defiro/engine/internal/ReimbursementOrderTest.java`

**Interfaces:**
- Consumes: `LetterheadPdf.Document/Section/Row` (Task 1), `RequestData` (UC17).
- Produces: `final class ReimbursementOrder` with
  - `static final BigDecimal DAILY_ALLOWANCE = new BigDecimal("47.65")`
  - `record Closer(String name, String jobTitle)`
  - `static String filename(String reference)` → `ordem_reembolso_<reference>.pdf`
  - `static LetterheadPdf.Document of(String workflow, String reference, RequestData request, Closer closer, OffsetDateTime closedAt)`
  - `static String euros(BigDecimal amount)` and `static long days(LocalDateTime departure, LocalDateTime back)` (calendar days, both ends included)
  - an invalid or missing `valor` throws `IllegalArgumentException`

Rows per the design's table and ruling 6. `Requerente` and `Validado por` show `Nome (Cargo)`, or just `Nome` with no job title. `Unidade orgânica` is the newest version's `requester().unit()`. `Deslocação` is `destino · motivo`. `Período` is `dd/MM/yyyy HH:mm a dd/MM/yyyy HH:mm`. `Validado por` ends ` a dd/MM/yyyy` of `closedAt` in Europe/Lisbon.

- [ ] **Step 1: Write the failing tests:**
  - `ordersAc20260122`: Pedro Sousa (Técnico Superior, Divisão de Ambiente), the Global Constraints' answers for AC-2026-0122 with `nif "211 908 374"`, `iban "PT50 0018 0003 3456 1234 0987 1"`, expenses `"43.20"` and `"62.00"`, closer Joana Pires (Técnica de Recursos Humanos), closed `2026-11-22T10:00+00:00` → title `Ordem de reembolso`, reference `Ajudas de custo · AC-2026-0122`, rows exactly the feature's «Fechar guarda a ordem de reembolso» table (`Ajudas de custo · 2 dias` → `95,30 €`, `Despesas com fatura` → `105,20 €`, `Total a reembolsar` → `200,50 €`, `Validado por` → `Joana Pires (Técnica de Recursos Humanos) a 22/11/2026`), and the note.
  - `datesAcceptedAsTheyArePayTheTripsDays`: AC-2026-0119 (`2026-11-02T07:45` to `2026-11-04T20:00`, expenses `"21.50"`, `"118.00"`) → `Ajudas de custo · 3 dias` `142,95 €`, `139,50 €`, `282,45 €`.
  - `eurosRoundsHalfUpAndGroupsThousands`: `euros(new BigDecimal("1234.565"))` → `1 234,57 €`; `"0.05"` → `0,05 €`; `"24.1"` + `"0.05"` summed by the order → `24,15 €`.
  - `aMissingValorIsRefused`; `noExpensesIsZero` → `Despesas com fatura` `0,00 €`; `noJobTitleShowsTheNameOnly`.
  - `rendersAPdf`: `new LetterheadPdf(Letterhead.CMA).render(of(...))` starts with `%PDF` and its text (PDFBox `PDFTextStripper`) contains `Total a reembolsar` and `200,50 €`.
- [ ] **Step 2:** Run `-Dtest=ReimbursementOrderTest`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(engine): the reimbursement order on the CMA letterhead (UC22)`.

---

### Task 5: Closing, all or nothing

**Model:** most capable, high effort (transactions and races).

**Files:**
- Create in `engine/internal/`: `Closings.java`, `OrderRenderer.java`, `LetterheadOrderRenderer.java`, `DatesNotAcceptedException.java`, `ClosingFailedException.java`, `EngineClock.java`
- Modify: `TaskController.java` (endpoint, handlers), `Decisions.java` (make `alreadyDecided(Task, Person)` and `at(...)` package-private for `Closings`), `Procedures.java` (`close`), `AuditLog.java` (`append` with an instant)
- Test: `apps/server/src/test/java/io/github/defiro/engine/internal/FinalValidationIT.java`

**Interfaces:**
- Consumes: Task 2 (`reserve`, `put`, `record`, `sweep`), Task 3 (`FinalChecks.of`, `datesConflict`), Task 4 (`ReimbursementOrder.of`, `filename`, `Closer`).
- Produces:
  - `interface OrderRenderer { byte[] render(LetterheadPdf.Document document); }`; `@Component LetterheadOrderRenderer` uses `new LetterheadPdf(Letterhead.CMA)`. Tests replace it with a failing one.
  - `EngineClock`: `@Bean Clock clock()` = `Clock.system(ZoneId.of("Europe/Lisbon"))`, unless a test provides one.
  - `record Closings.Closed(UUID task, String reference, String filename, String requesterName, String requesterJobTitle)`
  - `Optional<Closings.Closed> Closings.close(UUID task, boolean datesAccepted, Person person)`: empty for no such task. Not `@Transactional`: it uses `TransactionTemplate` for the last step.
  - `void Procedures.close(UUID procedure, OffsetDateTime at)`: `state = 'closed'`, `closed_at = :at`.
  - `void AuditLog.append(UUID actor, String role, UUID procedure, String action, UUID task, Map<String, Object> details, OffsetDateTime at)`
  - `POST /api/engine/tasks/{id}/close`, body `record Closing(boolean datesAccepted)`, `200` with `Closed`; `DatesNotAcceptedException` and a non-final step → 422; `ClosingFailedException` → 503 with its message; existing 409s as UC17.
  - History details on the `closed` entry: `name`, `jobTitle`, `step`, `notes` (count sent), `datesAccepted` (boolean), `document` (filename); on the `generated` entry: `name`, `jobTitle`, `document`.

Algorithm, in this order (the design's steps 1 to 7):
1. Find the task; the person must be a candidate (`NotAllowedException`), the step must be final-validation (`InvalidDecisionException`). If the task is already completed by this person and the procedure has a `closed` entry for it by them, return the earlier `Closed` from the stored document (no writes). If it isn't open, `decisions.alreadyDecided(task, person)`. If it is open and not taken by them, `NotAllowedException`. Run `FinalChecks`; with a conflict and `datesAccepted == false`, `DatesNotAcceptedException("Para fechar, confirme as datas ou devolva o pedido.")`.
2. `now = OffsetDateTime.now(clock)`. Build the order from the newest `RequestData` and the person as now (`person.name()`, `person.jobTitle()`), render with `OrderRenderer`. No transaction is open here.
3. `reserve()`, `put(key, bytes)`, sha256 by `Digests`.
4. One `TransactionTemplate` transaction: `tasks.decide(task, "approved", me)`; if false, roll back and go back to step 1's late-comer handling (same person → earlier `Closed`; otherwise `alreadyDecided`). Check the newest version is the one rendered (else `IllegalStateException`). `notes.send(task)`. `record(...)`. `procedures.close(procedure, now)`. `append(... "closed" ..., now)` then `append(... "generated" ..., now)`.
5. Any `RuntimeException` from steps 2 to 4 other than the refusals above: log it at error with the reference, throw `ClosingFailedException("Não foi possível fechar o pedido. Tente outra vez daqui a pouco.")`.

- [ ] **Step 1: Write the failing tests** in `FinalValidationIT` (seed with `ProcedureSeed`, a two-step workflow `Pedido` → `Validação final` (`final-validation`), answers as Task 4's AC-2026-0122, the final validator having taken the task):
  - `closingStoresTheOrderAndClosesTheProcedure`: state `closed`, `closed_at` = the test clock's instant, one `generated_document` with filename `ordem_reembolso_<ref>.pdf` and media type `application/pdf`, bytes start with `%PDF`, newest two audit entries are `closed` then `generated` with the same `at`, no `pending_document` rows, task outcome `approved`.
  - `conflictingDatesWithoutAcceptanceAreRefusedAndNothingChanges`; `conflictingDatesAcceptedClose` (the `closed` entry has `datesAccepted: true`).
  - `onlyWhoTookTheTaskCloses`: another candidate gets `NotAllowedException`; a non-candidate too.
  - `aFailingRendererLeavesTheProcedureUntouched`: `ClosingFailedException` with the message; task open and still taken; no document; no `closed` entry; no pending rows.
  - `aFailureAfterStoringLeavesOnlyALeftoverThatIsSwept` (e.g. a renderer that works and a version check that fails, or a spy that throws in `record`): procedure untouched; one pending row; after backdating, `sweep` removes it and its bytes.
  - `closingTwiceGivesOneDocument`: sequential second call returns an equal `Closed`; then two threads at once (`CountDownLatch`): both return equal `Closed`, one document, one `closed` entry.
  - `closingRacingAnUndoOfTheStepBeforeGivesExactlyOne`: three-step workflow (`Pedido`, `Verificação financeira` `review`, `Validação final`); repeat 20 times: the financial reviewer's `undo` and the validator's `close` start together; exactly one succeeds; if closed, it has its document and the undo got `NoLongerUndoableException`; if undone, the close got `WaitException` and there is no document and no pending row left unswept by the next sweep.
- [ ] **Step 2:** Run `FinalValidationIT`. Expected: FAIL.
- [ ] **Step 3:** Implement as above, and the endpoint.
- [ ] **Step 4:** Run `FinalValidationIT`, `DecisionsIT`, `GeneratedDocumentsIT`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(engine): «Validar e fechar» renders, stores and closes all or nothing (UC22)`.

---

### Task 6: The rules around a closing

**Model:** mid (several small changes with tests, known places).

**Files:**
- Modify: `Decisions.java`, `History.java`, `FinalDocuments.java`, `TaskController.java`
- Create: `ClosedForGoodException.java`
- Test: `DecisionsIT.java` (and any of `FlowIT`, `RequestsIT`, `ReturnAndRejectIT` that approve a final-validation step), `FinalValidationIT.java`, a `HistoryTest` if none exists

**Interfaces:**
- Consumes: Task 5's `closed` and `generated` entries and their details.
- Produces: `ClosedForGoodException` (409, `Um procedimento fechado não pode ser reaberto.`).

- [ ] **Step 1: Write the failing tests:**
  - `DecisionsIT.approvingAFinalValidationIsRefused` → `InvalidDecisionException`, task still open. Change the existing tests that approve a `final-validation` last step to use plugin `review` there (ruling 10).
  - `FinalValidationIT.aClosingCannotBeUndone` → `ClosedForGoodException`; still closed, same document.
  - `FinalValidationIT.theDecisionBeforeCannotBeUndoneOnceClosed` → `NoLongerUndoableException` with `Já não é possível desfazer: o pedido já foi tratado no passo «Validação final».`
  - `FinalValidationIT.whoComesLateIsToldWhoClosed`: a second candidate after the closing gets `AlreadyDecidedException` with `Este pedido já foi tratado por Joana Pires, Técnica de Recursos Humanos.`
  - History lines: `Joana Pires, Técnica de Recursos Humanos, validou e fechou o procedimento`; with `datesAccepted` `…, aceitando as datas do certificado como estão`; with 1 note `… com 1 nota`; with both, ruling 8; `generated` → `Documento gerado: ordem_reembolso_AC-2026-0122.pdf`.
  - `FinalDocumentsIT`: the closer is found from the `closed` entry (seed a real closing through `Closings`, or the seed writes a `closed` entry).
- [ ] **Step 2:** Run those tests. Expected: the new ones FAIL.
- [ ] **Step 3:** Implement: in `decide`, refuse `APPROVED` at a final-validation step; in `undo`, before anything else, refuse when the task has a `closed` entry; in `alreadyDecided`, when the outcome is `approved` and a `closed` entry exists for the task, name its actor; History cases `closed` and `generated`; `FinalDocuments.closedBy` reads `latest(procedure, "closed")`; map `ClosedForGoodException` to 409.
- [ ] **Step 4:** Run `DecisionsIT`, `FinalValidationIT`, `FinalDocumentsIT`, `FlowIT`, `RequestsIT`, `ReturnAndRejectIT`, and Cucumber `(@UC17 or @UC18 or @UC19 or @UC23) and not @wip and not @browser`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(engine): a closing is final, and the history says who closed (UC22)`.

---

### Task 7: The request shows its checks at the final validation

**Model:** cheap-to-mid.

**Files:**
- Modify: `Requests.java` (record `Request` and `open`)
- Test: `RequestsIT.java`

**Interfaces:**
- Consumes: `FinalChecks.of` (Task 3).
- Produces: `Requests.Request` gains, at the end, `boolean finalValidation` (the current step is final-validation and the state is `in-progress`) and `List<FinalChecks.Check> checks` (from the newest version, only when `finalValidation` and the person is a candidate of the open task; empty otherwise; ruling 3). JSON names `finalValidation`, `checks`.

- [ ] **Step 1: Write the failing tests:** `aCandidateOfTheFinalValidationSeesTheChecks` (the three checks of Task 3's AC-2026-0122 case, `finalValidation` true); `theRequesterSeesNoChecks` (`finalValidation` true, checks empty); `noChecksAtAnotherStep` (`finalValidation` false, checks empty).
- [ ] **Step 2:** Run `RequestsIT`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run `RequestsIT`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(engine): the final validator sees the automatic checks (UC22)`.

---

### Task 8: Web: the closing call and its notices

**Model:** cheap-to-mid.

**Files:**
- Modify: `apps/web/src/api/engine.ts`, `apps/web/src/api/engine.test.ts`, `apps/web/src/review/notices.ts`, `apps/web/src/review/notices.test.ts`

**Interfaces:**
- Consumes: Task 5's endpoint and `Closed`; Task 7's fields.
- Produces:
  - types `Check = { name: string; passed: boolean; message: string; detail: string | null; fields: string[] }`, `Closed = { task: string; reference: string; filename: string; requesterName: string; requesterJobTitle: string | null }`; `Request` gains `finalValidation: boolean; checks: Check[]`.
  - `close(task: string, datesAccepted: boolean)`, in the same result shape the existing decision calls use, telling apart: done (`Closed`), refused (409 text), invalid (422 text), failed (503 or no answer).
  - `closedNotice(closed: Closed): Notice`: `tom 'ok'`, `titulo 'Procedimento fechado'`, `texto '<ref>: foi gerado o documento final. <Nome> (<Cargo>) já o pode transferir.'` (no parentheses with no job title), carrying the reference the way UC23's closing notice offers «Ver documento». A state built with it never carries `undo`.
  - `closeFailed = failed('Não foi possível fechar o pedido')` (its `texto` is the shared `Tente outra vez daqui a pouco.`).

- [ ] **Step 1: Write the failing tests** for `close` (posts `{ datesAccepted }` to `/api/engine/tasks/t1/close`; each of the four results) and for `closedNotice` (exact text for Pedro Sousa (Técnico Superior); without job title).
- [ ] **Step 2:** `npm test -- engine notices`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** `npm test -- engine notices` and `npm run check`. Expected: PASS, clean.
- [ ] **Step 5:** Commit `feat(web): the closing call and «Procedimento fechado» (UC22)`.

---

### Task 9: Web: the checks, the field label and the dates confirmation

**Model:** mid.

**Files:**
- Create: `apps/web/src/review/FinalChecks.tsx`, `apps/web/src/review/FinalChecks.test.tsx`
- Modify: `apps/web/src/pages/RequestPage.tsx` (where answers are listed, and above the decision buttons)

Look at the prototype for the look: `git show origin/prototype/frontend:apps/web/src/pages/RequestPage.tsx`, around lines 260–420 (checks and the field label) and 600–620 (the confirmation).

**Interfaces:**
- Consumes: `Check` and `Request.checks` (Task 8).
- Produces: `<FinalChecks checks={Check[]} />`; `<DatesConfirmation checked onChange error inputRef />` exported from the same file; RequestPage state `datesAccepted: boolean` and `datesError: string | null` that Task 10 uses.

Behaviour: each check has an icon and visually hidden `Confirmado:` or `Atenção:` before its message; a failed one is red and bold, with its `detail` under it. Each field named in a failed check's `fields` gets the solid red label `Não coincide com a deslocação` next to it. When the dates check fails, the confirmation shows with its required marker and help, and the error (when set) is tied to it with `aria-describedby`.

- [ ] **Step 1: Write the failing tests** (`FinalChecks.test.tsx` and `review.test.tsx`): the three passed checks of AC-2026-0122 with `Confirmado:`; AC-2026-0119's failed check is bold and red with `Atenção:` and its detail; `Fim do certificado` has the label and `Início do certificado` doesn't; no label when all pass; the confirmation and its help show only with a failed dates check; no checks section at another step.
- [ ] **Step 2:** `npm test -- FinalChecks review`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Same, plus `npm run check`. Expected: PASS, clean.
- [ ] **Step 5:** Commit `feat(web): the final validation's checks and the dates confirmation (UC22)`.

---

### Task 10: Web: «Validar e fechar», its dialog, and back to the inbox

**Model:** mid.

**Files:**
- Create: `apps/web/src/review/CloseDialog.tsx`, `apps/web/src/review/CloseDialog.test.tsx`
- Modify: `apps/web/src/pages/RequestPage.tsx`, `apps/web/src/pages/review.test.tsx`

**Interfaces:**
- Consumes: Task 8's `close`, `closedNotice`, `closeFailed`, `refusedNotice`; Task 9's `datesAccepted`, `datesError`, the confirmation's ref; UC23's closing notice on the inbox.
- Produces: `<CloseDialog reference onCancel onConfirm busy />`.

Behaviour: at `finalValidation` the buttons are «Devolver para correção», «Rejeitar o pedido» and «Validar e fechar» (primary, last), with `Fecha o procedimento e gera a ordem de reembolso.` under it, and no «Aprovar». Choosing it with a failed dates check and the box unticked sets the error `Para fechar, confirme as datas ou devolva o pedido.` and focuses the box; no dialog. Otherwise the dialog opens (title, text, «Cancelar» focused first; Escape and «Cancelar» close it and return focus to «Validar e fechar»). Confirming disables both buttons and calls `close(task, datesAccepted)`: done → to the inbox with `closedNotice`; invalid → the error by the box; refused → to the inbox with `refusedNotice`, as other decisions; failed → `closeFailed` on the page, the task still theirs. If an existing dialog component (UC23's `DocumentDialog`, or the note delete confirmation) has the focus handling, reuse its pattern.

- [ ] **Step 1: Write the failing tests**: the buttons and the text under «Validar e fechar», no «Aprovar»; the dialog's title, text and initial focus; Escape and «Cancelar» return focus and don't call `close`; confirming calls `close('t1', false)` once even on a double click, and lands on the inbox with «Procedimento fechado» and «Ver documento» and no «Desfazer»; ticked dates → `close('t1', true)`; unticked conflict → error and focus, no dialog; 503 → `Não foi possível fechar o pedido`, still on the page.
- [ ] **Step 2:** `npm test -- CloseDialog review`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Same, plus `npm run check`. Expected: PASS, clean.
- [ ] **Step 5:** Commit `feat(web): «Validar e fechar» asks before closing, since it can't be undone (UC22)`.

---

### Task 11: The UC22 scenarios run (API)

**Model:** mid.

**Files:**
- Create: `apps/server/src/test/java/io/github/defiro/acceptance/engine/ValidacaoFinalSteps.java` (Portuguese steps, `io.cucumber.java.pt.*`, delegating to the English helpers the way UC23's `DocumentoSteps` does)
- Modify: `ProcedureSeed.java` (attach with a given file id; a data version without `despesas`), `CucumberSpringConfiguration.java` (a settable test `Clock` and a switchable `OrderRenderer`, both `@Primary`, reset after each scenario), `UC22-validate-close.feature` (remove the feature-level `@wip` only)

**Interfaces:**
- Consumes: everything above; ruling 11 for seeding.

- [ ] **Step 1:** Run `./mvnw verify -DskipUTs -Dcucumber.filter.tags="@UC22 and not @browser"` with `@wip` removed. Expected: FAIL with undefined steps.
- [ ] **Step 2:** Write the step definitions for every non-`@browser` scenario. «a 22/11/2026» sets the test clock; «a geração de documentos está a falhar» flips the renderer; «abre o pedido» reads `GET /api/engine/procedures/{ref}` as that person; «valida e fecha» posts to the close endpoint.
- [ ] **Step 3:** Run the same command. Expected: every non-browser UC22 scenario passes. Then `(@UC17 or @UC18 or @UC19 or @UC23) and not @wip and not @browser`. Expected: PASS.
- [ ] **Step 4:** Commit `test(UC22): the scenarios run (UC22)`.

---

### Task 12: The UC22 screen scenarios, and UC23's two waiting ones

**Model:** mid.

**Files:**
- Create: `apps/server/src/test/java/io/github/defiro/acceptance/engine/ValidacaoFinalScreenSteps.java`
- Modify: `UC23-download-document.feature` (remove `@wip` from the two «nome e cargo» scenarios) and its steps, so the document comes from a real closing

- [ ] **Step 1:** Run `./mvnw verify -DskipUTs -Dcucumber.filter.tags="@UC22 and @browser"` (build the web first as the browser scenarios need it; see `WebApp`). Expected: FAIL with undefined steps.
- [ ] **Step 2:** Write the screen steps (red and bold through computed style, `Atenção:` through the hidden text, focus through `document.activeElement`).
- [ ] **Step 3:** Run `@UC22 and @browser`, then `@UC23`. Expected: PASS.
- [ ] **Step 4:** Commit `test(UC22): the screen scenarios run; UC23's name and job title ones too (UC22, UC23)`.

---

## After the last task

The whole-branch review, then the full `./mvnw verify` and `npm run check` on benny's computer through Remote
Control (project rule for long runs). Then push the branch and share it. Write what was decided along the way to
`/mnt/project-files/uc22/uc22-build-notes.md`, as UC23 did.
