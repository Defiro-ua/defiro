# UC25 · View a request's history: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make every scenario of `UC25-view-history.feature` and the two component rows green: reviewers get the full history (with closing, what changed, newest first, counted by entry), the requester gets the state and its changes, and first views are recorded for auditing.

**Architecture:** Everything lives in the `engine` module. `Requests.open` builds the request per person: reviewers get `History` lines (now marked when they continue an entry), the requester gets `state` and `stateChanges` instead of path and history. A new `Corrections` works out what each resubmission changed from all versions, and a new `Views` records first views in `AuditLog`. The web app's `RequestPage` groups lines into entries and draws «Estado do pedido» for the requester. Scenarios are driven through the REST API and, for `@browser`, Playwright; the step definitions are new Portuguese classes that reuse the English steps' helpers.

**Tech Stack:** Java 25 / Spring Boot, JdbcClient, Flyway, Postgres (Testcontainers), Cucumber-JVM + REST Assured + Playwright; React + TypeScript, Vitest + Testing Library.

**Spec:** `docs/uc25-view-history-design.md` (decisions 1–9, test map rows 1–18 and P1), with `apps/server/src/test/resources/features/engine/UC25-view-history.feature` and `GLOSSARY.md`.

## Global Constraints

- Docker Desktop must be running: the scenarios and ITs use Testcontainers.
- Server scenarios: `./mvnw -pl apps/server -am verify -DskipUTs -Dcucumber.filter.tags="<tags>"` from the repo root. Passing `cucumber.filter.tags` replaces the default `not @wip and not @browser`, so `@UC25` runs while the feature is still `@wip`.
- `@browser` scenarios need `npm --prefix apps/web run build` first.
- Web tests: `npm --prefix apps/web test -- src/pages/review.test.tsx`; also `npm --prefix apps/web run typecheck` and `npm --prefix apps/web run lint`.
- The feature file is approved (checkpoint 1): don't change its wording. A step that can't be written as it reads is a question for benny, not an edit.
- Texts, verbatim:
  - closing: `«<name>, <job title>, validou e fechou o procedimento»`
  - resubmission: `«<name>, <job title>, corrigiu e reenviou o pedido (versão <n>): <label>, <label>; juntou «<file>», «<file>»»`. Questions come first, in the form's order, then the files. If there are no changed questions, no `; ` comes before `juntou`. Values never appear.
  - count: `Histórico do pedido · 1 registo`, `Histórico do pedido · <n> registos`
  - requester's states: `Em análise`, `Devolvido para correção`, `Rejeitado`, `Fechado`. Requester's changes: `Submetido`, `Devolvido para correção`, `Rejeitado`, `Reenviado (versão <n>)`, `Fechado`. Section: `Estado do pedido`.
- Audit actions: `viewed`, with details `version`, `name`, `jobTitle`; and `viewed-file`, with details `file` (id), `filename`, `name`, `jobTitle`. The role is `reviewer`. The requester's own views are never recorded.
- The API keeps the oldest entry first for both `history` and `stateChanges`. Steps that read «do mais recente para o mais antigo» reverse what they get.
- No mocks of DEFIRO's own classes. Views are read in the steps with SQL on `engine.audit_entry` (ruling R-A).
- Stand-ins are marked in code for their owner, as the codebase does: `UC22 (Bernardo)`, `UC20 (Dinis)`.
- Portuguese step definitions go in new classes under `apps/server/src/test/java/io/github/defiro/acceptance/engine/`. They delegate to the English step classes (`@Autowired`) instead of copying them, and mapping a Portuguese table header to its English one is enough.
- Commits: Conventional Commits with the UC scope, e.g. `test(UC25): …`, `feat(UC25): …`. They get regrouped in step 8.

## Review Focus

These failure modes are not covered by any row. Line 1 became row 19 at checkpoint 3. The others are for the reviewer to check.

1. **A request closed by its final approval, before UC22 exists.** `Outcome.APPROVED` at «Validação final» closes the procedure today without writing `closed`, so Ana would see the state «Fechado» while her changes end at «Submetido». Expected: her changes end with «Fechado». **Approved at checkpoint 3 as row 19** (Task 6).
2. **Another open PR redefines `audit_entry_action_check`** (UC20 #85, protected fields #91). Whichever migration runs last drops the other's actions. Expected: the constraint lists every action from every branch. Check this when rebasing onto `develop` (Task 5). `ProcedureTablesIT.theHistoryOnlyRecordsKnownActions` still guards unknown actions.
3. **UC20's correction screen (PR #85) may read `path` or `currentStep` as the requester.** Expected: correcting still works once `path` is empty for the requester. Task 6 keeps `currentStep` and empties only `path` and `history`. Check against #85 before merging, and tell Dinis.
4. **No view for a 404.** A non-participant, a started (unsubmitted) request, or a file id from another procedure must record nothing. `Views` is called only after `Requests` has found the request or file for that person (Task 5).
5. **An undone rejection.** Row 14 covers an undone return only, but an undone rejection goes through the same removal. Expected: «Rejeitado» disappears and the state is «Em análise». The reviewer checks that `StateChanges` matches on `details.decision` rather than on «returned».

---

### Task 1: Portuguese steps for the Background and reading the history (rows 9, 11)

**Model:** Sonnet. The step definitions are mechanical, and these two scenarios should pass without any change to production code.

**Files:**
- Create: `apps/server/src/test/java/io/github/defiro/acceptance/engine/HistoricoSteps.java`
- Modify: `apps/server/src/test/java/io/github/defiro/acceptance/engine/ReviewSteps.java` (make `requestAs(String)` package-private), `RequestSteps.java` (add `resubmit`), `RejectSteps.java` (only if its return step isn't public)

**Interfaces:**
- Produces, in `HistoricoSteps`:
  - Background: `que estas pessoas trabalham na organização` (headers nome, unidade, cargo, chefia, grupos → name, unit, job title, manager, groups); `o workflow {string} tem o percurso` (passo, tratado por, motivos de devolução, motivos de rejeição); `{person} submeteu o pedido {string} de {string} com` (campo, resposta); `com os ficheiros {string} e {string}`.
  - Actions: `{person} aprovou o pedido {string}`, `{person} o aprovou no passo {string}`, `{person} devolveu o pedido {string} por {string}, com a mensagem {string}`, `{person} corrigiu {string} para {string}, reenviando o pedido como versão {int}`, `{person} abre o pedido {string}`.
  - Checks: `o histórico mostra {string}`, `o histórico ainda mostra {string}`, `o histórico ainda mostra {string}, com a mensagem {string}`, `o registo mais recente do histórico é {string}`. They read `history` as the person who opened the request last.
  - `JsonPath lastOpened()`: the request as the last «abre o pedido» got it, for later tasks.
- Produces, in `RequestSteps`: `public void resubmit(String person, Map<String, String> corrections, List<String> newFiles, int version)`. It goes through `ProcedureSeed.resubmit`, asserts the version, and keeps `answers`, `attached` and `fileIds` up to date the way `correctedAndResubmitted` does.

- [ ] **Step 1:** Write the steps above in `HistoricoSteps`. Run `-Dcucumber.filter.tags="@UC25 and not @browser"`. Expected: «Quem já decidiu o seu passo continua a ver o histórico» and «Uma correção não apaga a devolução» PASS. The others fail on undefined steps.
- [ ] **Step 2:** If either of the two fails on behaviour rather than on a missing step, stop and report it: the design says both already hold on `develop`.
- [ ] **Step 3:** Commit: `test(UC25): Portuguese steps for the Background and the reviewer's history`

### Task 2: Closing (row 5)

**Model:** Sonnet.

**Files:**
- Modify: `apps/server/src/main/java/io/github/defiro/engine/internal/History.java`
- Modify: `apps/server/src/test/java/io/github/defiro/engine/internal/ProcedureSeed.java`
- Modify: `HistoricoSteps.java`

**Interfaces:**
- Consumes: Task 1's steps.
- Produces: `ProcedureSeed.close(String reference, UUID actor, String name, String jobTitle)`. On the procedure's open task (its last step), it closes the task, ends the procedure as `Procedures.CLOSED`, and appends `closed` (role `reviewer`, that task) with details `name`, `jobTitle`, `step`. The javadoc says it stands in for UC22 (Bernardo). Also the step `{person} validou e fechou o pedido {string}` (Joana takes «Validação final» first), and `o registo mais recente do histórico é {string}, com a data e a hora do fecho`.

- [ ] **Step 1:** Add the two steps. Run `@UC25 and not @browser`. Expected: «O fecho do procedimento» FAILS with «Joana Pires, Técnica de Recursos Humanos, closed».
- [ ] **Step 2:** In `History.text`, add the `closed` case → `who + ", validou e fechou o procedimento"`.
- [ ] **Step 3:** Run again. Expected: the scenario PASSES.
- [ ] **Step 4:** Commit: `feat(UC25): the history says who validated and closed the procedure`

### Task 3: What each resubmission changed (rows 6, 7)

**Model:** Opus. This needs judgement over versions, files and the form's questions.

**Files:**
- Create: `apps/server/src/main/java/io/github/defiro/engine/internal/Corrections.java`
- Modify: `Procedures.java` (add `allVersions`), `History.java`, `Requests.java`, `HistoricoSteps.java`

**Interfaces:**
- Produces:
  - `List<RequestData> Procedures.allVersions(UUID procedure)`, newest first, using the existing private `versions`.
  - `final class Corrections` with `record Correction(List<String> questions, List<String> files)` and `static Map<Integer, Correction> of(WorkflowSpecification specification, List<RequestData> versions, List<Files.StoredFile> files)`. The result is keyed by version ≥ 2. Questions are the labels of the request form's fields whose stored value differs from the version before, in the form's order, excluding `files` fields. Files are the filenames attached in that version.
  - `History.of(AuditLog.Entry entry, Map<Integer, Correction> corrections)` replaces `of(entry)`. The `RESUBMITTED` text appends `": " + …` per the Global Constraints when the correction isn't empty.
  - Steps: `{person} juntou {string}, reenviando o pedido como versão {int}` and `{person} corrigiu {string} para {string} e juntou {string}, reenviando o pedido como versão {int}`.

- [ ] **Step 1:** Add the two steps. Run `@UC25 and not @browser`. Expected: the 4 examples of «Uma correção diz o que mudou, sem os valores» and «Cada correção é comparada com a versão anterior» FAIL, with «…(versão 2)» and no changes listed.
- [ ] **Step 2:** Implement `Procedures.allVersions`, `Corrections.of` and `History.of(entry, corrections)`. `Requests.open` calls `Corrections.of` once per open, with `allVersions` and `files.of`.
- [ ] **Step 3:** Run again. Expected: all 5 PASS. Then run `-Dcucumber.filter.tags="@UC17 or @UC18 or @UC19 or @UC13"` and `-Dit.test='FlowIT,NotesIT,NewRequestsIT'`. Expected: still green.
- [ ] **Step 4:** Commit: `feat(UC25): a resubmission says what changed against the version before, never the values`

### Task 4: History entries, newest first, counted (rows 1–4, 8)

**Model:** Opus. It spans the API, the screen and the browser steps.

**Files:**
- Modify: `History.java` (`Line`), `apps/web/src/api/engine.ts`, `apps/web/src/pages/RequestPage.tsx`, `apps/web/src/pages/review.test.tsx`
- Create: `apps/server/src/test/java/io/github/defiro/acceptance/engine/HistoricoEcraSteps.java`

**Interfaces:**
- Produces:
  - `History.Line(OffsetDateTime at, String text, String message, boolean continues)`, with `continues` true only on the «Passou ao passo …» line. Web: `HistoryLine = { at: string; text: string; message: string | null; continues: boolean }`.
  - `RequestPage` groups lines into entries: a line with `continues` belongs to the line before it. The heading counts entries, the entries are reversed, and the lines inside an entry keep their order.
  - Browser steps in `HistoricoEcraSteps`, delegating to `ReviewScreenSteps` for signing in and «Rever»: `{person} revê o pedido {string}`; `que {person} está a rever o pedido {string}` and its `, com o histórico aberto` form; `{person} escolhe «Ver histórico»` and `«Esconder histórico»`; `{person} vê a secção «{}», sem a lista`; `{person} vê a lista do histórico, e o botão passa a «{}»`; `a lista do histórico desaparece, e o botão volta a «{}»`; `a lista do histórico mostra, por esta ordem` (column `linha`).

- [ ] **Step 1: Failing component test (row 2)** in `review.test.tsx`: `it('counts one entry as «1 registo»')`. Its mock history is `[{ text: 'Ana Ferreira, Técnica Superior, submeteu o pedido', continues: false, … }, { text: 'Passou ao passo «Validação da chefia», com Chefias da unidade do requerente', continues: true, … }]`. Assert `getByRole('heading', { name: 'Histórico do pedido · 1 registo' })`.
- [ ] **Step 2:** Run the web tests. Expected: FAIL, because the heading reads «2 registos».
- [ ] **Step 3:** Add the browser steps. Build the web app, then run `-Dcucumber.filter.tags="@UC25 and @browser"`. Expected: «A secção começa fechada e conta os registos» FAILS with «3 registos», and «O histórico do mais recente para o mais antigo» FAILS on the order. «Abrir» and «Fechar o histórico» may already pass.
- [ ] **Step 4:** Implement `continues` on the server and the grouping, count and singular in `RequestPage`. Update the existing mocks in `review.test.tsx` with `continues: false`.
- [ ] **Step 5:** Run the web tests, typecheck and lint, then `@UC25 and @browser` again. Expected: all PASS. Then run `-Dcucumber.filter.tags="(@UC17 or @UC18) and @browser"`. Expected: still green.
- [ ] **Step 6:** Commit: `feat(UC25): the history counts and orders entries, a decision's next step under it`

### Task 5: First views, recorded for auditing (rows 15–18)

**Model:** Opus. A GET now writes, which touches transactions and access.

**Files:**
- Create: `apps/server/src/main/resources/db/migration/engine/V2026_12_12_1__engine_views.sql`
- Create: `apps/server/src/main/java/io/github/defiro/engine/internal/Views.java`
- Modify: `AuditLog.java` (constants), `History.java`, `Requests.java`, `HistoricoSteps.java`

**Interfaces:**
- Produces:
  - Migration: drop and re-add `audit_entry_action_check` with the current list plus `'viewed', 'viewed-file'`. Copy the current list from `V2026_11_28_1__engine_review.sql`, and from any later migration on `develop` at rebase time (Review Focus 2).
  - `AuditLog.VIEWED = "viewed"`, `AuditLog.VIEWED_FILE = "viewed-file"`.
  - `@Component class Views` with `void ofRequest(Procedure procedure, Person person, int version)` and `void ofFile(Procedure procedure, Person person, Files.StoredFile file)`. Both do nothing when `person` is the procedure's requester, or when an entry with the same action, actor and `version` (or `file`) exists already. No unique index: a rare duplicate is accepted (ruling P2).
  - `Requests.open` calls `views.ofRequest` after the participant check, with the current version. `Requests.file` calls `views.ofFile` once the file is found. Neither is called for an empty result.
  - `History.of` returns no lines for `VIEWED` and `VIEWED_FILE`.
  - Steps reading `engine.audit_entry` by SQL: `{person} abre {…} duas vezes` (the outline's two forms); `que {person} abriu o pedido {string}`, with an `e o ficheiro {string}` form; `{person} abre o pedido {string} e o ficheiro {string}`; `o registo de auditoria guarda uma consulta de {person} à versão {int} do pedido {string}, com a data e a hora da primeira`; `… uma consulta de {person} ao ficheiro {string}, com a data e a hora da primeira`; `… guarda as consultas de {person} às versões {int} e {int} do pedido {string}`; `… não guarda nenhuma consulta de {person}`; `o histórico tem um só registo, {string}` (counts lines with `continues` false).

- [ ] **Step 1:** Add the steps. Run `@UC25 and not @browser`. Expected: the 4 view scenarios (5 runs) FAIL, with no `viewed` rows.
- [ ] **Step 2:** Add the migration, `Views`, the calls in `Requests` and the `History` exclusion.
- [ ] **Step 3:** Run again. Expected: PASS. Then run `-Dit.test=ProcedureTablesIT` and `-Dcucumber.filter.tags="@UC17 or @UC18 or @UC19"`. Expected: still green.
- [ ] **Step 4:** Commit: `feat(UC25): the first time a reviewer opens a version or a file is kept in the audit log`

### Task 6: What the requester gets: state and state changes (rows 12–14, 19)

**Model:** Opus. It changes what every participant receives and moves Pedro's steps to a reviewer.

**Files:**
- Create: `apps/server/src/main/java/io/github/defiro/engine/internal/StateChanges.java`
- Modify: `Requests.java`, `HistoricoSteps.java`; `ReviewSteps.java` (`history()`, `theNewestEntriesAre`, `currentStep()`), `RejectSteps.java` (`asTheRequester`), `NewRequestSteps.java` (`asTheRequesterSeesIt`), `RequestSteps.java` (add `reviewer()`); `FlowIT.java`, `NotesIT.java` (`asAna().history()`)

**Interfaces:**
- Produces:
  - `final class StateChanges` with `record StateChange(OffsetDateTime at, String text)`, `static List<StateChange> of(List<AuditLog.Entry> entries)` (oldest first) and `static String state(String procedureState)`. The changes come from `submitted`, `returned`, `rejected`, `resubmitted` (with version) and `closed`, with the texts in the Global Constraints. An `approved` entry with no `nextStep` in its details (it ended the procedure) also counts as «Fechado» until UC22 writes `closed` (row 19; mark it for UC22 (Bernardo)). An `undone` entry removes the newest earlier entry whose action equals its `details.decision` and whose task equals its task.
  - `Requests.Request` gains `String state` and `List<StateChanges.StateChange> stateChanges`. When `mine`, `path` and `history` are empty lists and `state`/`stateChanges` are filled. Otherwise `state` is null and `stateChanges` is empty. `currentStep` is unchanged.
  - `String RequestSteps.reviewer()`: a candidate of the request's first review step, used wherever the English steps read the history or the path as the requester. Those steps keep their wording.
  - Steps: `{person} não vê o histórico nem os passos do pedido`; `{person} vê o estado «{}»`; `as mudanças de estado {string}, da mais recente para a mais antiga, cada uma com a data e a hora` (split on `; `, compare reversed, every `at` present); `o pedido {string} foi {}`, mapping the 6 situations of the outline to existing actions and the Task 2 stand-in; `{person} desfez a devolução`.

- [ ] **Step 1:** Add the steps. Run `@UC25 and not @browser`. Expected: «A requerente não vê o histórico nem os passos», the 6 examples and the undone-decision scenario FAIL.
- [ ] **Step 2:** Implement `StateChanges` and the `mine` branch in `Requests.open`.
- [ ] **Step 3:** Run the whole server suite: `./mvnw -pl apps/server -am verify`, then `-Dcucumber.filter.tags="@UC25 and not @browser"`. Expected: the UC13, UC17, UC18 and UC19 steps and `FlowIT`/`NotesIT` fail where they read the history or path as Ana.
- [ ] **Step 4:** Switch those readers to `requests.reviewer()` (or to Rui, in `FlowIT`/`NotesIT`).
- [ ] **Step 5:** Run both again. Expected: everything PASSES.
- [ ] **Step 6:** Commit: `feat(UC25): the requester sees the request's state and its changes, not the review's steps`

### Task 7: The requester's page, and the feature leaves @wip (P1)

**Model:** Sonnet. Three web files, with the shape fixed by Task 6.

**Files:**
- Modify: `apps/web/src/api/engine.ts`, `apps/web/src/pages/RequestPage.tsx`, `apps/web/src/pages/review.test.tsx`, `apps/server/src/test/resources/features/engine/UC25-view-history.feature` (tag line only)

**Interfaces:**
- Consumes: `state: string | null` and `stateChanges: { at: string; text: string }[]` on `ReviewRequest` (Task 6).
- Produces: when `mine`, `RequestPage` draws a section titled «Estado do pedido» (`aria-labelledby`, like the other sections), always open, with the state and the changes newest first (`dateTime(at)` and text). It draws neither `ProcedureProgress` nor «Histórico do pedido». `WhyItEnded` stays.

- [ ] **Step 1: Failing component test (P1):** `it('shows the requester the state and its changes, not the path or the history')`. Mock `mine: true`, `state: 'Devolvido para correção'`, and `stateChanges` with «Submetido» at `2026-11-18T16:02:00Z` and «Devolvido para correção» at `2026-11-22T18:32:00Z`. Assert: the region «Estado do pedido» contains «Devolvido para correção» and both changes, «Devolvido para correção» first. `queryByText(/^Passo \d de \d/)` is null. `queryByRole('heading', { name: /Histórico do pedido/ })` is null.
- [ ] **Step 2:** Run it. Expected: FAIL.
- [ ] **Step 3:** Implement. Update the requester mocks (`returned`, `mine: true`) in the existing tests with `state` and `stateChanges`.
- [ ] **Step 4:** Run web tests, typecheck and lint. Expected: PASS.
- [ ] **Step 5:** Remove `@wip` from the feature's tag line (keep `@UC25`). Build the web app and run `./mvnw -pl apps/server -am verify`, then `-Dcucumber.filter.tags="@browser"`. Expected: everything PASSES.
- [ ] **Step 6:** Commit: `feat(UC25): the requester's page shows «Estado do pedido»`

---

## Rows per task

| Task | Rows turned green | Model |
| --- | --- | --- |
| 1 | 9, 11 | Sonnet |
| 2 | 5 | Sonnet |
| 3 | 6, 7 | Opus |
| 4 | 1, 2, 3, 4, 8 | Opus |
| 5 | 15, 16, 17, 18 | Opus |
| 6 | 12, 13, 14, 19 | Opus |
| 7 | P1 | Sonnet |

Row 10 (`ProcedureTablesIT`) exists and is re-run in Task 5.
