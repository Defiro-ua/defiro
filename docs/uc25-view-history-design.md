# UC25 · View a request's history: design note

Issue #38 · Owner: Bernardo · Branch `feature/UC25-view-history` (from `develop`)
Feature file: `apps/server/src/test/resources/features/engine/UC25-view-history.feature` (`@UC25 @wip`, in Portuguese)
Terms: `GLOSSARY.md` (Histórico, Registo, Registo de auditoria, Consulta, Estado do pedido, Ficheiro).

## Starting point

Most of the reviewer's side was built by UC13, UC17, UC18 and UC19 on `develop`:

- `AuditLog` writes `engine.audit_entry`, which the database keeps append-only (`ProcedureTablesIT`).
- `History` turns an entry into the prototype's sentences, as one line, or two when a decision moves
  the request («Passou ao passo …»). It has no text for `closed`.
- `Requests.open` gives every participant the same request: path, history (oldest first) and the rest.
  Anybody else gets a 404 (team decision, 2026-11-29).
- `RequestPage.tsx` shows «Histórico do pedido · N registos», closed by default, reversed to newest
  first. N counts lines, not entries.

## Decisions (grill, 2026-12-12)

| # | Decision | Why |
| --- | --- | --- |
| 1 | Only participants with a task of the request, now or in the past, see the history. A Workflow Manager sees it only as such a participant. | Managers have no way to reach a request they take no part in. Giving them one is a story of its own |
| 2 | The requester sees the request's **state** and its **state changes** with date and time, not the path or the history. On a return or rejection, the reasons, message and notes with who decided stay as UC18 and UC19 built them. | Team decision (b): the requester gets what they can use, without the review's internals. It changes UC25 AC1 and AC6 and the prototype, not UC17, UC18 or UC23 |
| 3 | A decision that was undone is not among the requester's state changes. | For the requester the state never changed. The audit log keeps both entries |
| 4 | A history entry is one thing that happened, even when it reads as two lines. «N registos» counts entries, and reads «1 registo» for one. | Glossary: Registo |
| 5 | The API keeps the oldest entry first, and the screen shows the newest first, with «Passou ao passo …» under its decision. | Steps and tests already read the API that way |
| 6 | UC25 owns the text «…, validou e fechou o procedimento». UC22 will write the `closed` entry; until then a test step does. | History texts are UC25's. Closing is UC22's |
| 7 | A resubmission entry names what changed against the version before: the changed questions by label, in the form's order, then «juntou «x»» for each new file. Values are never shown. | The values are kept in each version, and NIF and IBAN are protected |
| 8 | The first time each participant with a task opens each version of the request, and each file, is recorded as a **view** in the audit log. Views are not part of the history, and nobody sees them in the MVP. | Complaints, audits and the data protection officer need them. None of those people take part in the request. Recording can't be added later for the past; reading can |
| 9 | The requester's views, reloads and repeated opens, and starting a draft, are not recorded. | They answer no audit question |

## What changes

### Server (`engine`)

- **History entries.** A line says whether it continues the entry before it (the «Passou ao passo» line),
  so the screen can group and count entries without changing the lines that existing steps read.
- **`closed`.** A text in `History`; the details carry name and job title as for any decision.
- **Resubmissions.** `History` gets what changed for each `resubmitted` entry. `Requests` works it
  out when the history is read, comparing version *n* with version *n − 1* (all versions, not only
  the last two) and the files of version *n*. UC20's entry stays as it is.
- **Views.** Two new audit actions, `viewed` (details: version, name, job title) and `viewed-file`
  (details: file id, filename, name, job title). `Requests.open` and `Requests.file` record them for a
  participant who is not the requester, unless the same view is there already. So these GETs now write.
  `History` leaves views out.
- **What the requester gets.** For the requester (`mine`), `Request` carries no path and no history, but a
  `state` («Em análise», «Devolvido para correção», «Rejeitado», «Fechado») and `stateChanges`
  (text and time, newest last like the history). These come from `submitted`, `returned`, `rejected`,
  `resubmitted` and `closed`, without any decision that an `undone` entry reversed. The server writes the
  texts, as it does for the history, so the scenarios read what the screen shows.

### Database

- A migration widens `audit_entry_action_check` with `viewed` and `viewed-file`.
- To keep a view from being recorded twice when the same person opens the request in two tabs at once,
  the plan chooses between a unique index and a guarded insert.

### Web (`RequestPage.tsx`)

- Reviewer: the history groups lines into entries, counts entries, and reads «1 registo» for one.
- Requester: a section «Estado do pedido» with the state and its changes, always open, takes the
  place of the path and the history. `WhyItEnded` stays.

## Stand-ins

- UC22 (Bernardo): «Joana Pires validou e fechou o pedido» writes the `closed` entry and closes the procedure.
- UC20 (Dinis): correcting and resubmitting are test steps over the existing resubmit stand-in.

## Effect on other people's work

- **Pedro (UC17, UC18, UC19):** steps and tests that read the history as Ana switch to a reviewer, because
  Ana no longer gets it: `ReviewSteps.history()` and `theNewestEntriesAre`, `RejectSteps.asTheRequester`,
  `NewRequestSteps.asTheRequesterSeesIt`, and `FlowIT`/`NotesIT` (`asAna().history()`). Their scenarios
  keep their wording. He should hear about this before the build.
- **Dinis (UC20, PR #85):** nothing to change. If a correction can ever remove a file, the resubmission
  entry has no way to say so yet.
- **UC22:** must write `closed` with the person's name and job title in the details.
- **Prototype:** the requester's page differs from it (decision 2).
- **Portuguese steps:** this is the first feature file in Portuguese. Its step definitions are new and
  reuse the helpers behind the English steps.

## Not in UC25

- A way for auditors to read the views: a draft issue, «Auditor reads a procedure's audit log», opened
  after the plan is approved.
- Workflow Managers seeing requests they take no part in.
- The final document (UC23), and what closing does (UC22).

## Notes

- The time of an entry comes from the database's `now()`, not the application's clock, so scenarios
  check it against the time of the action, as UC17's steps do.
- A request can't be resubmitted with nothing changed (benny, checkpoint 1), so every resubmission
  entry names at least one change.

## Testes

Levels: **API** is a Cucumber scenario through the REST API. **Browser** is a `@browser` scenario
(Playwright). **Component** is a Vitest test of `RequestPage`. **Integration** is a JUnit IT against
Postgres. Rows 1–18 are the 16 approved scenarios, the singular agreed in Q7, and one existing test (row 10). Row **P1** was proposed and approved; **P2** was proposed and cut (checkpoint 2, 2026-12-12).

| # | Regra or risk | Level | Proves | Fails if | Why not a lower level |
| --- | --- | --- | --- | --- | --- |
| 1 | R1 · section closed, counts entries | Browser | «A secção começa fechada e conta os registos» | The list shows before «Ver histórico», or the heading reads «3 registos» (lines: submeteu, Passou ao passo, aceitou) instead of «2 registos» | The Regra's scenario must see the screen; no API response has a heading |
| 2 | R1 · one entry | Component | One entry reads «Histórico do pedido · 1 registo» | It reads «1 registos» | It is screen text; no request in the scenarios has a single entry on the reviewer's page |
| 3 | R2 · open | Browser | «Abrir o histórico» | The list stays hidden, or the button still reads «Ver histórico» | Screen-only behaviour; the Regra needs a scenario |
| 4 | R2 · close | Browser | «Fechar o histórico» | The list stays, or the button still reads «Esconder histórico» | As row 3 |
| 5 | R3 · closing | API | «O fecho do procedimento» | `closed` falls through to «Joana Pires, Técnica de Recursos Humanos, closed», or has no time of closing | The text is what the API sends; a unit test of `History` would repeat it |
| 6 | R3 · what changed | API | «Uma correção diz o que mudou, sem os valores» (4 examples) | A changed question is missing; an unchanged one (Destino) is listed; the new file is missing; the IBAN's value «PT50 0035 0000 9876 5432 1098 7» appears; files come before questions | The four cases are one outline; no domain logic beyond what it shows |
| 7 | R3 · against the version before | API | «Cada correção é comparada com a versão anterior» | Version 3 is compared with version 1 («…(versão 3): Regresso, Destino»), or version 2's entry is worked out against the last two versions («…(versão 2): Destino») | Needs three real versions through the API |
| 8 | R4 · newest first | Browser | «O histórico do mais recente para o mais antigo» | The oldest entry comes first, or «Passou ao passo «Validação da chefia», …» shows above «Ana Ferreira, Técnica Superior, submeteu o pedido» | The API is oldest-first by design (decision 5); only the screen reverses |
| 9 | R5 · a correction erases nothing | API | «Uma correção não apaga a devolução» | The reviewer's history loses or rewrites Rui's return, or its message, once version 2 exists (for example, the requester's undone-decision filter applied to the history) | Seen through what the reviewer gets |
| 10 | R5 · storage | Integration (exists) | `ProcedureTablesIT`: an entry can't be updated or deleted | (exists, unchanged) | A scenario can't try to change a row |
| 11 | R6 · past reviewers | API | «Quem já decidiu o seu passo continua a ver o histórico» | The history is given only to the current step's candidates, so Rui gets none after approving | Access rule, seen through the API |
| 12 | R6 · requester gets no history | API | «A requerente não vê o histórico nem os passos» | The API still sends `history` or `path` to Ana | As row 11 |
| 13 | R6 · requester's state | API | «A requerente vê o estado do pedido e as mudanças de estado» (5 examples) | An approval appears among the changes; the state reads anything but the agreed four labels; «Reenviado» has no version; the changes come oldest first; closing shows as an approval | One outline over the five states |
| 14 | R6 · undone decision | API | «Uma decisão desfeita não aparece nas mudanças de estado» | «Devolvido para correção» stays among Ana's changes, or her state stays «Devolvido para correção» | As row 13 |
| 15 | R7 · once per person and thing | API | «Abrir duas vezes guarda uma só consulta» (request, file) | Each open adds a view (2 views), or the view has the second open's time | Seen through the audit log (see ruling R-A) |
| 16 | R7 · a new version counts | API | «Uma nova versão conta como uma nova consulta» | Views are kept per person only, so version 2's view is missing | As row 15 |
| 17 | R7 · not the requester | API | «As consultas da requerente não ficam guardadas» | Ana's opening of her request or of «fatura_hotel.pdf» records a view | As row 15 |
| 18 | R7 · outside the history | API | «As consultas não aparecem no histórico» | `History` shows a view, for example through its default branch as «Rui Matos, Chefe de Divisão, viewed» | As row 15 |
| 19 | R6 · closed by the final approval, until UC22 | API | Example «aprovado em todos os passos» of the requester's state outline (added at checkpoint 3) | Ana's state is «Fechado» but her changes end at «Submetido», because the final approval wrote `approved`, not `closed` | Seen through what the requester gets |
| P1 | R6 · requester's page | Component | Ana's page shows «Estado do pedido» with the state and its changes, and neither «Passo 2 de 4: …» nor «Histórico do pedido» | The page still draws the path or an empty «Histórico do pedido · 0 registos» for a requester | No approved scenario sees Ana's screen; rows 12–14 prove only the data |

Rulings (approved at checkpoint 2):

- **R-A · How rows 15–18 see views.** No public interface reads views yet (that's the auditors'
  story). The steps read `engine.audit_entry` with SQL, as auditors would until then. This ties the
  steps to the table's columns. **Recommended.** The alternative is a test-only endpoint, which is
  worse: code that exists only for tests.
- **P1 · Keep.** Without it, nothing checks that the requester's page changed.
- **P2 (two concurrent opens record one view, integration) · Cut**, and no unique index: a rare second view a few milliseconds after the first
  costs an auditor nothing. A unique index would turn the same race into a failed page load (a 500)
  unless it is handled, and that would then need P2.
- **Rule 8.** R6 has 4 rows (5 with P1). It holds two rules: who sees the history, and what the
  requester sees. Both were approved as one Regra, matching criterion 6. Left as is.

Existing tests that change (no new rows):

- Reading the history as a reviewer instead of Ana: `ReviewSteps.history()` and `theNewestEntriesAre`,
  `RejectSteps` (`asTheRequester`), `NewRequestSteps.asTheRequesterSeesIt`, `FlowIT` and `NotesIT`
  (`asAna().history()`). Their scenarios keep their wording (Pedro).
- `review.test.tsx`: the requester's mocks (`returned`, `mine`) and the history mock's new field
  for a line that continues an entry.
