# Procedures, tasks and history: what UC13 and the review stories share

**For UC13, UC15, UC17–UC20 and UC25.** These are the Engine's tables and the plugin contract, which #65 took to `develop` on 2026-12-10, as the architecture design gives them (2026-10-19, §5 and §7.1), with the decisions below. Pedro confirmed decisions 1 to 8 on #65 (2026-11-29). Decision 9 came after his questions on #74 (2026-12-01).

**Where things are.** The review stories (UC17, UC18 and UC19, #74) moved onto these tables, and #65 took them to `develop` together with UC13's foundation. UC13's start, form and submit are in #83 (see [A request, from start to submission](#a-request-from-start-to-submission)), UC15's files in #84 and UC20's correction in #85. The review stories' tests still submit their requests through a test seed (`ProcedureSeed`), which now writes with UC13's own code.

`ProcedureTablesIT` shows UC13's table rules working against Postgres, and the review stories' tests show the rest.

## The decisions

### 1. The answers are versions that never change

**Decided.** Each submission of a request is a new row of `engine.request_data`: version 1 when it is submitted, version 2 when it is corrected and sent again (UC20), and so on. A version is never changed or deleted: the database refuses it.

**Why.** UC20 #5 says *"Resubmitting creates a new version of the request"*, and UC17 #2 needs *"what changed in the new version"*. With versions, the current answers are the highest version, and what changed is version N compared with N−1. A submitted request is also a record: no code, and no one with SQL access, can change it afterwards.

**What it changed for UC17–UC19** (done in #74):
- The answers are read from `request_data` (the highest version), not from an `engine.document` table.
- What changed on a resubmitted request is the comparison of the last two versions. `Resubmission.previousAnswers` and the `document` table are gone.
- The reviewers' notes have their own table, `engine.field_note` (see [What the review stories added](#what-the-review-stories-added)).

**For UC20.** Correcting a request adds the next version. Nothing is overwritten.

### 2. Answers by field id, with typed values; the requester as they were

**Decided.** `request_data.answers` is an object with one entry per field, by the field's id in the specification. The values keep their type: text, numbers, dates and times as ISO 8601, lists. Next to it, `request_data.requester` keeps the requester as they were at that submission. The database refuses anything that is not an object.

```json
"answers":   { "motivo": "Formação", "destino": "Lisboa", "partida": "2026-11-08T07:30",
               "regresso": "2026-11-10T19:40", "nif": "234567414", "iban": "PT50003500001234567890163" }
"requester": { "name": "Ana Ferreira", "jobTitle": "Técnica Superior",
               "unit": "Divisão de Obras Municipais", "manager": "Rui Matos" }
```

**Why.**
- **Labels** come from the procedure's own copy of the specification (`specification.steps[0].fields[].label`), which never changes, so they are not copied into every answer.
- **Typed values** let the checks work on the values themselves (the return after the departure, the certificate dates against the trip), and let files be lists. Writing a date as dd/mm/aaaa is the screen's job.
- **The plugin contract** already passes answers this way: `check(context, Map<String, Object> data)` and `StepContext.data`.
- **The requester as they were**: UC25 shows the requester's job title at that moment, and someone can change unit later. A new version takes a new copy, so a correction shows the requester as they are when they correct it.

**What it changed for UC17–UC19** (done in #74):
- `RequestData` is now `(version, requester, answers)`, with the answers as a map by field id.
- An answer's label comes from the specification's field with the same id.
- Dates arrive as `2026-11-08T07:30`: the web writes them as `08/11/2026 07:30`.

**Still to know.**
- Until the form fields of «Ajudas de custo» are in the specification (UC04, Candeias), the field ids are the prototype's keys: `motivo`, `destino`, `desc`, `partida`, `regresso`, `nif`, `iban`, and so on.
- NIF and IBAN are protected fields (legal requirements §7.2): later in UC13 their values are kept encrypted, so read them through the Engine, never straight from the JSON.

### 3. A task goes to specific people, chosen when it is created

**Decided.** When a request reaches a step that waits, the Engine turns the step's rule (a group, a unit, the managers of the requester's unit, or the requester) into specific people. They become the task's candidates (`engine.task_candidate`) and the procedure's participants (`engine.participant`). The requester is never a candidate of a review task (CPA art. 69).

**Why.** It is the architecture's decision 5: the inbox is "tasks where I'm a candidate". If someone changes group later, the task stays with the people it was given to. And the rule that nobody decides their own request is applied once, when the task is created, instead of in every query.

**What it changed for UC17–UC19** (done in #74):
- `Tasks.open` chooses the candidates (`Candidates.of`, never the requester) and stores them in `task_candidate`. The rule they were chosen by stays in `task.assignee_rule`, only to show it.
- The inbox lists the person’s own returned requests first, then the open tasks where they are a candidate.
- Who may open a request is a row in `engine.participant`. For anyone else the API answers 404, as for an unknown reference, so nobody learns that a request exists.

### 4. People are defiro's internal ids

**Decided.** Every column that names a person holds the `id` (uuid) of `identity.app_user`, which UC01 adds (#73, Daniel). It is never an Entra ID or another identity-provider account. There is no foreign key to it, because each module owns its own schema.

**What it changed for UC17–UC19** (done in #74): the requester, the actor and the task's people are uuids. A name and job title come from `app_user`, or, as they were at that moment, from the `requester` of the data version and the `details` of the history entry.

**Since #86**, the Engine knows who is signed in by the principal's name, their `app_user` id. It reads their name and job title, and the candidates of a step, from the `identity` schema in `OrganizationPeople`, and never writes there.

### 5. The reference is given when the request is started

**Decided.** `procedure.reference` is set when the procedure is created, and can never be empty. It is the workflow's code, the year and a counter per workflow that starts again every year: `AC-2026-0147`. UC13 gives it when the request is started, from `engine.reference_counter`. The year is Lisbon's.

**Proposed (2026-12-02), until the Designer asks for the code:** the code is the initials of the workflow's name, leaving out small words such as «de» and «e». So «Ajudas de custo» is `AC`. Two workflows with the same initials share one counter, so they never get the same reference.

**What it means.** A request that is started and never submitted keeps its number, so the numbering can have gaps: `AC-2026-0146`, then `AC-2026-0148`.

### 6. The states

**Decided.** `procedure.state` is one of `started` (not submitted yet) · `in-progress` · `returned` · `rejected` · `closed`, written with a hyphen. A procedure in `started` was never submitted: no reviewer sees it.

### 7. The history records undoing a decision, and the task an entry is about

**Decided.** `audit_entry.action` also takes `undone`, and `audit_entry.task` says which task an entry is about. The database refuses a task that does not exist. Entries are still only ever added.

**What it changed for UC17–UC19** (done in #74):
- A decision (`approved`, `returned`, `rejected`) and its undoing (`undone`) name their task in `audit_entry.task`.
- Undoing a decision never changes or removes its entry: it adds an `undone` entry (see [Common operations](#common-operations)).
- The `submitted` and `resubmitted` entries are about the request, not a task: they keep the version in `details`, for example `{"version": 2, "name": "Ana Ferreira", "jobTitle": "Técnica Superior"}`.

### 8. When a procedure ended; nothing stored about being overdue

**Decided.** `procedure.closed_at` is the moment the procedure was rejected or closed, and is empty while it goes on. The database keeps the two together: a `rejected` or `closed` procedure has a `closed_at`, and no other has. There is no `is_overdue` column.

**Why.** It is the date retention periods will count from. A stored «overdue» flag would need a job to keep it right: an open task is overdue when its `due_on` is before today.

### 9. A step handled by a unit goes to the unit

**Decided** (2026-12-01). The plugin contract has a rule for a unit: `AssigneeRule.Unit(unitId)`, kept in `task.assignee_rule` as `{"type": "unit", "unitId": "Divisão Financeira"}`. Until defiro keeps units with an id (#73 keeps a person's unit as text), the unit's id is its name. «Chefias da unidade do requerente» is `AssigneeRule.ManagersOfRequesterUnit`: the people in the «Chefias» group who work in the requester's unit, as `Candidates` already chose them.

**Why.** Before, a unit was given as `AssigneeRule.Group` with the unit's name where a group's id goes (Pedro's question on #74). A group's id and a unit's name are different things, so the rule says which one it holds.

**What it changed.** `Candidates.ruleOf` gives a `Unit` rule for a name that is not a group of the organization, and `Candidates.stored` keeps it as `{"type": "unit", …}`. Who the candidates are does not change.

**Since #86.** In UC01's model a unit is a group too (the dev data has the group «Divisão Financeira»), and the Designer only offers groups and «Chefias da unidade do requerente». So a step goes to a unit only when its name is not, or is no longer, a group. Whether the Designer will offer units is still open (see [Still open](#still-open)).

## What the review stories added

`V2026_11_28_1__engine_review.sql` (#74) adds to UC13's tables, which stay as they are:

- **Taking a task (UC17).** «Rever» gives the task to one of its candidates (`task.taken_by`), so the others see «Em revisão por …» and cannot decide it meanwhile. «Libertar a tarefa» gives it back. The history records both, as `taken` and `released`, with `actor_role = 'reviewer'`.
- **Field notes (UC19).** `engine.field_note`: the procedure, the data version the reviewer saw, the task, the field (an answer's id, or `file:` and a file's id), the text (1 to 1000 characters), the author with their name and job title at the time, and `sent`: whether it went with the decision. One note per field and task.
- **Files.** `engine.file`: each file with the data version it came with (`«Novo na versão 2»` in UC17), its `storage_key` in the File store and its `sha256`. **`engine.file_content` is temporary:** it keeps the bytes until UC15's File store replaces `TemporaryFileStore`, behind the `FileStore` interface.

**Values the review stories use, with no schema change:**
- A task's `outcome` can be `withdrawn`: the task a decision opened, taken away when that decision is undone or the request is resubmitted. It is kept, not deleted, because history entries may point at it.
- An `undone` entry keeps the withdrawn task's id in `details.withdrew`.
- «Passou ao passo X» is not an entry of its own: it goes in the `details` of the decision (`nextTask`, `nextStep`, `handledBy`), so `actor` is never empty.
- While an undone step is being changed, the candidates of the withdrawn task, and the requester of an undone return, get 409 «Aguarde um momento, …, está a alterar o passo anterior.» (`Waits`).

## The tables

### `engine.procedure`: one request, from the moment it is started

| Column | What it is |
|---|---|
| `id` | uuid |
| `draft`, `version` | The workflow version it started on |
| `specification` | **Its own copy** of that version. Read the steps, fields, reasons and transitions from here, not from `engine.specification_version`. |
| `reference` | Unique and never empty, for example `AC-2026-0147` (decision 5) |
| `state` | `started` · `in-progress` · `returned` · `rejected` · `closed` (decision 6) |
| `current_step` | A step id of the specification |
| `requester` | `app_user` id |
| `started_at`, `submitted_at` | |
| `closed_at` | Set exactly when `rejected` or `closed` (decision 8) |

### `engine.reference_counter`: the last number of each workflow's year

`(code, year)`, `last_number`. Starting a request takes the next number in the same statement (`insert … on conflict do update … returning`), so two requests started at the same moment never get the same number. A new year has no row yet, so it starts again at 1 (decision 5).

### `engine.participant`: who may open a procedure

`(procedure, person)`: the requester and every candidate of every task the procedure had (decision 3).

### `engine.request_data`: the answers, one version per submission

`(procedure, version)`, `answers` (an object, by field id), `requester` (an object: name, job title, unit, manager), `submitted_at`. Never changed or deleted (decisions 1 and 2).

### `engine.task` and `engine.task_candidate`: a step waiting for people

| Column | What it is |
|---|---|
| `id`, `procedure`, `step` | |
| `assignee_rule` | The rule the candidates were chosen by, only to show it (decisions 3 and 9) |
| `due_on` | UC27 sets this when the task opens, counting the step's working days from the next day in Lisbon. It stays empty for steps without a deadline. Undoing a decision preserves the original date. |
| `created_at` | |
| `taken_by` | The candidate reviewing it now, or empty (UC17) |
| `completed_at`, `outcome`, `completed_by` | **All empty while the task is open, all set once someone acts.** The database refuses anything in between. `outcome` is a decision (`approved`, `returned`, `rejected`, …) or `withdrawn`. |

`engine.task_candidate (task, person)`: the people who may act, chosen when the task is created (decision 3). The first of them to act completes the task for everyone.

### `engine.audit_entry`: the history (UC25)

| Column | What it is |
|---|---|
| `id` | Increasing; gives the order |
| `procedure`, `at` | |
| `actor`, `actor_role` | `requester` · `reviewer` (a final validator counts as a reviewer) |
| `action` | `submitted` · `approved` · `returned` · `rejected` · `resubmitted` · `closed` · `failed` · `undone` · `taken` · `released` |
| `task` | The task the entry is about, if any (decision 7) |
| `details` | jsonb: the actor's name and job title at the time, reasons, message, version, … **Never the value of a protected field** (NIF, IBAN). |

**Entries are only ever added**: the database refuses updates and deletes.

### `engine.field_note`, `engine.file` and `engine.file_content`

See [What the review stories added](#what-the-review-stories-added).

### `engine.pending_file`: a file attached before the request is submitted (UC15)

`engine.file` only has the files of a submitted version, so a file the requester attaches while filling in the request waits here: the procedure, the files field it is in (`field`, the field's id), its name, `storage_key`, `sha256`, `size` and `attached_at`. Its bytes go to the File store under its id, as every file's do. When the request is submitted, its pending files move to `engine.file` with the version (`PendingFiles.submitted`), keeping their ids, and the answer of each files field becomes the list of its files' ids. A file removed before then is deleted, bytes included (`FileStore.delete`).

## Common operations

**Inbox: the open tasks I may act on**
```sql
select t.* from engine.task t
join engine.task_candidate c on c.task = t.id
where c.person = :me and t.completed_at is null
order by t.created_at;
```

**May I open this request?**
```sql
select exists (select 1 from engine.participant where procedure = :procedure and person = :me);
```

**Act on a task: the first candidate wins**
```sql
update engine.task set completed_at = now(), outcome = :outcome, completed_by = :me
where id = :task and completed_at is null
  and exists (select 1 from engine.task_candidate where task = :task and person = :me);
```
If it changes 0 rows, someone else already acted or this person is not a candidate.

**The current answers, and the ones before**
```sql
select version, answers, requester from engine.request_data
where procedure = :procedure order by version desc limit 2;
```

**After the decision**, in the same transaction (`Decisions`):
- **Approve:** an `approved` entry with the task, and with the next step in its `details`. The procedure moves to the next step, which gets its own task. After the last step: `state = 'closed'`, `closed_at = now()`, and a `closed` entry.
- **Return:** `state = 'returned'`, `current_step` back to the request step, and a `returned` entry with the task, the reasons and the message in `details`. **The requester gets no task:** UC20 and UC27 find returned requests by their state.
- **Reject:** `state = 'rejected'`, `closed_at = now()`, and a `rejected` entry with the task, the reasons and the message.
- **Undo** (`Decisions.undo`), possible until the next step is decided: the task the decision opened is completed as `withdrawn` and its notes are deleted; the decided task opens again; the procedure goes back to that step, `in-progress`, with `closed_at` empty; and an `undone` entry names the task, with the withdrawn task in `details.withdrew`.

## Attaching files (UC15)

While the request is `started`, or `returned` to be corrected (UC20), only its requester can attach and remove files:

```
POST   /api/engine/procedures/{reference}/files        multipart: field (the files field's id), file
DELETE /api/engine/procedures/{reference}/files/{id}
```

- 201 with `{id, field, filename, size}`; 204 once removed.
- 422 with the reason in `detail`: «Não foi possível juntar «programa.docx»: não é PDF, JPG nem PNG.», «…: está vazio.», or a field that takes no files. A file is told by its first bytes, whatever its name says.
- 413 for a file of more than 10 MB: «Não foi possível juntar o ficheiro: tem mais de 10 MB.» Spring reads the file when the controller asks for it (`spring.servlet.multipart.resolve-lazily`), so the controller can answer it; nginx lets bodies of up to 11 MB through.
- 404 for anyone else's request, or a file it does not have; 409 while the request is with its reviewers, or once it ended.
- `GET …/form` lists the files attached so far, so they are still there when the page is opened again.
- On submit, a required files field needs a file: «Junte um ficheiro em «Certificado de presença».» The certificate cannot end before it starts: «O fim do certificado tem de ser igual ou depois do início.», found by the ids `certIni` and `certFim`, as the return after the departure is.

## Correcting a returned request (UC20)

`Corrections`, for the requester of a `returned` request only:

```
GET  /api/engine/returned                                the person's returned requests
GET  /api/engine/procedures/{reference}/correction       the request to correct
POST /api/engine/procedures/{reference}/resubmission     {"expectedVersion": 1, "answers": {fieldId: value, …}}
```

- `returned` gives `[{reference, workflow, by, reasons, at}]`, ordered by the date of each request’s latest return, oldest first. The web app uses `GET /api/engine/inbox` (UC27) for both kinds of work. Corrections come before all reviews, including overdue ones. Each correction shows the step that returned the request, who returned it (`returnedBy`), the reasons and «Corrigir». Reviews follow in due date order, with undated reviews last.
- `correction` gives the form's `fields`, the `answers` and `version` of the last version, its `files` (`{id, field, filename}`, kept from the versions sent, and not removable), the files `attached` since it came back, the `returned` decision (`{by, reasons, message}`) and the `notes` sent with it (`{field, label, text, author}`; a note on a file has the field `file:<id>`). 404 if the request is not returned, or not this person's.
- `resubmission` says in `expectedVersion` which `version` of the correction was corrected. If the request was corrected and returned again since, in another tab, it answers 409 and asks to reload the page, so old answers never replace newer ones (Daniel, on #85). It checks the answers as a submission does (422, field by field). A files field keeps the files of the last version and adds those attached since. Then, in one transaction: any task still open on the request is withdrawn, the first review step gets a new task, the next version is added, the procedure is `in-progress` at that step, and a `resubmitted` entry keeps the version, who sent it as they were then, and where it went. 200 with `{reference, version, step, handledBy}`.
- 409 when the request is not returned any more (`NotReturnedException`: «O pedido … não está à espera de correção.»), while the reviewer who returned it is undoing that (`WaitException`), or when nobody can handle the first review step. 404 for anyone else's request.
- The request goes back to the **first review step**, as #32 says, not to the step that returned it, as the prototype does.
- The web app corrects it in `RequestFormPage` (`/pedidos/{reference}/corrigir`): it opens on the summary, with who returned it and why, and each note next to its field, highlighted, with «Ir para o campo». «Reenviar pedido» sends it, and the inbox says «Pedido reenviado».

## A request, from start to submission

UC13 (`NewRequests`, `NewRequestController`) does this in two requests from the web app. The test seed for the review stories (`ProcedureSeed.submit`) writes the same rows through the same `Procedures` methods. It just picks the reference and the first review step itself, and skips the checks.

**«Novo pedido»: `GET /api/engine/workflows`** lists the workflows the person may start, by name, each at its latest version: `[{"workflow": "<draft id>", "name": "Ajudas de custo", "path": ["Pedido", "Validação da chefia", …], "days": 15}]`. `days` adds up the deadlines of the steps after the request.

**Start: `POST /api/engine/procedures`** with `{"workflow": "<the Designer's draft id>"}`:
- `201`: `{"reference": "AC-2026-0147", "requester": {"name", "jobTitle", "unit", "manager"}}`. The requester comes from the profile, and the form shows it pre-filled.
- `403`: the person may not make this workflow's requests. Who may make them is whoever handles the request step: «Todos os trabalhadores» means everyone, otherwise it is a group or a unit (UC05).
- `404`: the workflow was never published.

The request starts on the workflow's **latest** version.

```sql
-- the next number of the workflow's year
insert into engine.reference_counter (code, year, last_number) values (:code, :year, 1)
on conflict (code, year) do update set last_number = engine.reference_counter.last_number + 1
returning last_number;

-- the procedure, waiting at the request step, and its requester
insert into engine.procedure (id, draft, version, specification, reference, current_step, requester, started_at)
values (:procedure, :draft, :version, cast(:specification as jsonb), :reference, :requestStep, :requester, :now);
insert into engine.participant (procedure, person) values (:procedure, :requester);
```

A started request has no data yet, so `GET /api/engine/procedures/{reference}` gives `404` until it is submitted.

**Submit: `POST /api/engine/procedures/{reference}/submission`** with `{"answers": {"destino": "Lisboa", "partida": "2026-11-08T07:30", …}}`:
- `200`: `{"reference", "step", "handledBy"}`, the step the request went to.
- `422`: `{"detail": "Para continuar, corrija os campos assinalados.", "fields": {"partida": "Indique a data e a hora de partida."}}`. There is one message per field: a required field left empty, an answer of the wrong type, a date that does not exist, a choice that is not one of the field's options, or a field the form does not have. A `nif` or an `iban` field is also checked for its check digits («O NIF não é válido. Confirme os algarismos.»). In «Ajudas de custo», the return must come after the departure («O regresso tem de ser depois da partida.»). The form cannot express that rule yet, so it finds `partida` and `regresso` by their ids, as UC22's final checks do. Text is kept without the spaces around it, a NIF as 9 digits, an IBAN in capitals without spaces, numbers as numbers, yes-no as `true`/`false`, dates and times as ISO 8601. `files` fields are not answers: UC15 attaches them.
- `409`: the request was already submitted (UC20 resubmits it), or nobody can handle the first review step.
- `404`: there is no such request, or this person did not start it.

The requester is never taken from the body. It is the profile at that moment, so a request cannot change its «Requerente».

```sql
-- the first review task, its candidates and participants: Tasks.open, first, so a step nobody can
-- handle stops the submission before anything is written
insert into engine.task (id, procedure, step, assignee_rule)
values (:task, :procedure, :nextStep, cast(:rule as jsonb));
-- for each candidate of the next step, never the requester
insert into engine.task_candidate (task, person) values (:task, :candidate);
insert into engine.participant (procedure, person) values (:procedure, :candidate) on conflict do nothing;

-- version 1 of the answers, and the procedure moves to the first review step
insert into engine.request_data (procedure, version, answers, requester)
values (:procedure, 1, cast(:answers as jsonb), cast(:requesterAsTheyAre as jsonb));
update engine.procedure set state = 'in-progress', current_step = :nextStep, submitted_at = :now
where id = :procedure;

insert into engine.audit_entry (procedure, actor, actor_role, action, details)
values (:procedure, :requester, 'requester', 'submitted', cast(:details as jsonb));
-- details: {"version": 1, "name": "Ana Ferreira", "jobTitle": "Técnica Superior",
--           "nextStep": "Validação da chefia", "handledBy": "Chefias da unidade do requerente"}
```

If nobody can handle the first review step, nothing above is kept. A `failed` entry is written in a transaction of its own, the same way a decision that fails is recorded: `{"name", "jobTitle", "step": "Pedido", "decision": "submitted", "nextStep", "handledBy"}`.

`Tasks.open(procedure, requester, requesterUnit, step)` opens a task, chooses its candidates and adds them as participants, for UC13's submission as for a decision. With nobody to handle the step, it opens nothing and throws `NobodyToHandleException` (409).

**The requester's unit and «Chefia direta»** come from `identity.app_user`: the `department`, and the name of the person `manager_id` points at. `OrganizationPeople.requester` reads them: starting the request shows them, and submitting it keeps them in the data version, as they were then.

**`assignee_rule`**, one per `AssigneeRule`:
- `{"type": "group", "groupId": "<the group's id>"}`
- `{"type": "unit", "unitId": "Divisão Financeira"}`
- `{"type": "managers-of-requester-unit"}`
- `{"type": "requester"}`

## The plugin contract (`packages/plugin-sdk`)

`StepPlugin`: `descriptor()`, `enter(context)`, `open(context)`, `check(context, data)`, `complete(context, decision)`. Plugins never read or write the database and never call the Engine. The Engine stores what they return. If a plugin throws, the Engine records a `failed` entry and changes nothing.

**For the MVP, the review is Engine code** (`Decisions`), not a `review` plugin. `Decision` and `FieldNote` hold what the decisions of UC17–UC19 need (reasons, message, notes with their author), so the review can become a plugin later. Undoing, taking a task and draft notes stay in the Engine.

## Answered on #65

Pedro's answers to the open points of the first draft (2026-11-29):

1. **Field notes:** `engine.field_note`, in the review stories' migration.
2. **A return gives the requester no task.** The request is `returned` at the request step, and UC20 and UC27 find it by its state.
3. **The review is Engine code for the MVP** (see [The plugin contract](#the-plugin-contract-packagesplugin-sdk)).
4. **Files:** `engine.file` and the temporary `engine.file_content`, behind `FileStore`. UC15 replaces the temporary store.
5. **Merge order:** the review stories into this branch first (done, #74), then #65 took both to `develop` (2026-12-10).

Settled since `develop` came into this branch (f03823c, 2026-12-10):

6. **A group's name or id.** The Designer keeps a step's group by its name, and the Engine finds the group's id in `identity.app_group` when it opens the task, which keeps the id (#86).
7. **Merge order with #73 (UC01).** `develop` came in with #73, and #86 moved the Engine from the identity stand-ins (`identity.Directory`, `identity.Members`) to the `identity` schema.

## Still open

1. **Units** (Candeias). Will the Designer offer a unit as who handles a step, or only groups? Until we know, `AssigneeRule.Unit` stays as the fallback (decision 9). #73 keeps a person's unit as text, so the rule holds the unit's name.
2. **The workflow's code** (Candeias). The specification has no code yet, so the Engine takes the initials of the workflow's name (decision 5). Once the Designer asks for the code, `References.codeOf` goes away.
3. **The form of «Ajudas de custo»** (Candeias). Nothing groups fields into its eight screens yet, and a form cannot say that a date comes after another. NIF and IBAN have answer types now (`nif`, `iban`), which a workflow loaded from a file can use. The designer does not offer them as cards yet, since that is UC04's choice.
4. **Requests started and never submitted, and their files** (Pedro, on #83 and #84). Each «Iniciar pedido» starts a procedure and takes a number, even if the person leaves straight away, and the files attached to it stay with it, so those rows and their bytes pile up. Who removes them, and after how long? And should a request have a limit on how many files it takes? Files attached while correcting a returned request (UC20) are left behind the same way if the reviewer undoes the return and then approves or rejects the request: only a resubmission moves them to the request, so the reviewer never sees them and the requester can no longer remove them (Daniel, on #85).

**Proposed for UC13 (2026-12-02) and UC15, for the team to confirm:**
- **NIF and IBAN are stored encrypted** (legal requirements §3.2 and §7.2). `ProtectedFields` encrypts each value on its own, with AES-256-GCM and the request and the question bound into it, when `Procedures.addVersion` stores a version, and decrypts it when the Engine reads one. Until UC04 gives each field a data category, the answer types `nif` and `iban` are what make a field protected. The key is `defiro.engine.protected-fields-key`, from the environment outside development (README). An answer stored before this is read as it is: `request_data` never changes, so it can't be encrypted afterwards.
- **«Sair»** leaves the form without keeping what was typed. The started request keeps its number.
- **Who may start a workflow** is checked when the request is started, not again when it is submitted. A request someone started stays theirs to submit, even if they leave the workflow's group meanwhile (Pedro, on #83).
- **NIF and IBAN** are answer types of their own, checked for their check digits as well as their format, as the pending alterations ask (§4, task 06). UC13's feature uses 234 567 414 and PT50 0035 0000 1234 5678 9016 3, which pass it, and since #87 the examples of UC17 to UC19 use them too.
- **The certificate's dates** are not flagged by UC13. UC22's final checks (`FinalChecks`, on `feature/UC22-validate-close`) work out the mismatch from the answers. The form's red warning, once it is built, only warns: the requester can go on.
- **The short privacy notice** (pending alterations §2.4) goes on UC13's form, though #30 does not list it. It is the workflow's own notice, with a link to the full one, and says what the workflow's process type says (purpose, legal basis, retention). The Designer does not keep process types yet (UC03, the catalogue of the pending alterations), so the form has no notice to show yet.
- **Expenses are a files field** (UC15), «Comprovativos de despesas», optional, with one receipt per expense. Candeias proposed it on #31 (2026-12-11), in place of a table of expenses. defiro does not check their dates or amounts: the reviewer at «Verificação financeira» does, and returns the request if something is wrong. The amount to reimburse is a field of that step (UC04, #92).
- **Files attached before submitting** (UC15, #84) wait in `engine.pending_file`, and move to `engine.file` with the version they are submitted with, keeping their ids (see [Attaching files](#attaching-files-uc15)). `engine.file` itself does not change.

## Still to do

- **UC13 · the screens of «Ajudas de custo».** «Novo pedido» and the form are in the web app (`NewRequestPage`, `RequestFormPage`). The form asks one question per screen, as the prototype does for a workflow without a form model. The eight screens of «Ajudas de custo» («Deslocação», «Datas», «Certificado de presença», …) and its calendar button wait for the form model (Candeias), and so do UC13's `@browser` scenarios, which are written for them.
- **UC13 · NIF and IBAN shown masked** (legal requirements §3.2 and §4.1): «PT50 •••• 9015 4» to every step but those the workflow marks, and in full to the requester. It needs the specification to say which steps see protected fields in full, which UC05 adds to the Designer (pending alterations, §2.3), so the Engine can mask what it sends to the others.
- **UC20 · the review stories' resubmissions** (Pedro). Their steps still resubmit through `ProcedureSeed.resubmit`, not through `Corrections`. Since #87 their examples use UC13's NIF and IBAN, which pass a real resubmission's checks, so once #85 reaches `develop` they can move onto `Corrections`. The seed's `resubmit` only goes if `DecisionsIT`, `NotesIT` and `ReturnAndRejectIT` stop using it too.
- **UC20 · removing a file already sent**, while correcting, is not possible yet.
- **UC15 · which question a file answers.** The request shows its files as one list, without saying which are the receipts. The reviewer tells them apart by their names only.
- **UC15 · the File store.** The real one replaces `TemporaryFileStore`, and a later migration drops `engine.file_content`. Attaching does not depend on which one it is. Unlike the temporary one, its `put` and `delete` will not be part of the transaction: the bytes of a file whose transaction rolls back after `put` stay behind, and a `delete` before the commit loses the bytes even if the transaction then rolls back. So it should delete only after the commit, and something has to remove what a rolled-back `put` leaves (Pedro, on #84).
