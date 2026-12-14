# The workflow file

A workflow travels as one JSON file: its **specification**, the format the Workflow Designer publishes and the Workflow Engine keeps as an immutable version (`packages/spec`, `WorkflowSpecification`).

- **Download.** In «Workflows», «Descarregar» gives the published version of a workflow, named after it and its version: `ajudas-de-custo-v1.json`. It is exactly what the Engine runs.
- **Load.** In «Workflows», «Carregar ficheiro» turns a file into a **new draft**. The designer opens it on «Rever e criar». Nothing is published until the Workflow Manager chooses «Criar workflow»; then the Designer checks it against every rule, as it checks any draft, and deploys it to the Engine as version 1 of a new workflow.

API, for Workflow Managers only:

| | |
|---|---|
| `GET /api/designer/drafts/{id}/specification` | the last published version, as a file (404 if never published) |
| `POST /api/designer/drafts/import` | the file as the body; answers 201 with the new draft, or 400 with why the file was refused |

## Fields

| Field | What it is |
|---|---|
| `schemaVersion` | The version of this format: `1`. A defiro refuses a file of a version it does not know. |
| `name` | The workflow's name, as people see it in «Novo pedido». |
| `code` | The start of the references of its requests, 2 to 4 capital letters: `AC` gives AC-2026-0147 (#95). The Designer asks for it on the first screen, filled in from the initials of the name. A file with none takes the initials of its name: «Ajudas de custo» is `AC`, «Férias» is `FE`. |
| `steps` | The path, in order. The first step is the request. |
| `steps[].id` | The step's id, unique in the file. Transitions name steps by it. |
| `steps[].plugin` | The step type, a plugin of the Registry's catalogue: `{ "name": "review", "version": "0.1.0" }`. The built-in ones are `submission` (the request), `review`, `final-validation` and `document-generation`. |
| `steps[].name` | The step's name in the path, for example «Validação da chefia». |
| `steps[].handledBy` | The group that handles the step; for the request, who can make it. It is one of the Designer's options (`GET /api/designer/groups`, UC05): «Todos os trabalhadores» for the request, «Chefias da unidade do requerente» for a step, or a group of the organization (a unit is a group too). |
| `steps[].deadline` | A whole number of working days from 1 to 90 for each review or final validation. Use `null` for the request. When loading an older file, the Designer removes any deadline on the request, keeps the other deadlines and informs the Workflow Manager. |
| `steps[].returnReasons` | Why the step may return the request to the requester, to be corrected. |
| `steps[].rejectReasons` | Why the step may reject the request for good. |
| `steps[].fields` | The questions of the step's form. The request's are the request form (UC04), which asks at least one; name, organizational unit and manager are never questions there: they come from the requester's profile. A review step's are what its reviewer records, such as «Valor a reembolsar» (#92); most have `[]`. |
| `steps[].fields[].id` | The question's id, unique in the whole workflow, not only in its step: the answers of a request and of each review are kept by it. A file that repeats one is not loaded. |
| `steps[].fields[].label` | The question, as the requester (or the step's reviewer) reads it, for example «Material pedido». |
| `steps[].fields[].type` | The answer type: `short-text`, `long-text`, `number`, `date`, `date-time`, `yes-no`, `single-choice`, `files`, `nif` (a Portuguese NIF, 9 digits) or `iban` (a Portuguese IBAN, PT50 and 21 digits). The Engine checks the NIF and the IBAN, digits included, and keeps them without spaces. |
| `steps[].fields[].required` | Whether it must be answered; an optional one says «(opcional)» in the form. |
| `steps[].fields[].options` | The answers to choose from, at least two, for a `single-choice`; `[]` otherwise. |
| `steps[].fields[].screen` | The title of the form's screen the question is on, for example «Datas» (#95); the questions with the same title are shown together, with «Passo X de N». `null` for a question on a screen of its own, titled by its label. Name, unit and manager from the profile are on the first screen. |
| `steps[].fields[].after` | For the end of a period, the `id` of the date it cannot be before: an earlier question of the same type (`date` or `date-time`), on the same screen (#95). `null` otherwise. |
| `steps[].seesProtectedFields` | Whether whoever handles the step sees the NIF and the IBAN in full. Every other step sees them masked, as in «PT50 •••• 9015 4», and the requester always sees their own (pending alterations §2.3). `false` when missing, so a specification from before it shows them in full to no step. Never `true` for the request: when loading a file that has it, the Designer removes it from the request, keeps it on the other steps and informs the Workflow Manager. |
| `transitions` | Where a request goes when a step ends with an outcome: `{ "from", "outcome", "to" }`, `to` being `null` when the procedure ends. |

**The questions of a screen are kept together.** When the Designer keeps a draft, from the designer, a file or the API, it puts the questions of each screen together: the screens in the order their title first appears, and the questions of a screen in their order. A title is kept without the spaces at its ends, so «Datas» and « Datas » are the same screen; «Datas» and «datas» are not.

The transitions follow the path: «approved» goes to the next step, «returned» back to the request, «rejected» to the end. A loaded file's transitions are not read: the Designer makes them again from the order of the steps when publishing, so a file may leave them out.

## Example

```json
{
  "schemaVersion": 1,
  "name": "Ajudas de custo",
  "code": "AC",
  "steps": [
    {
      "id": "pedido",
      "plugin": { "name": "submission", "version": "0.1.0" },
      "name": "Pedido",
      "handledBy": "Todos os trabalhadores",
      "deadline": null,
      "returnReasons": [],
      "rejectReasons": [],
      "fields": [
        { "id": "local", "label": "Local da deslocação", "type": "short-text", "required": true, "options": [],
          "screen": "Deslocação", "after": null },
        { "id": "transporte", "label": "Transporte", "type": "single-choice", "required": true,
          "options": ["Carro próprio", "Transportes públicos", "Viatura da câmara"], "screen": "Deslocação", "after": null },
        { "id": "partida", "label": "Partida", "type": "date-time", "required": true, "options": [],
          "screen": "Datas", "after": null },
        { "id": "regresso", "label": "Regresso", "type": "date-time", "required": true, "options": [],
          "screen": "Datas", "after": "partida" },
        { "id": "justificacao", "label": "Justificação", "type": "long-text", "required": false, "options": [],
          "screen": null, "after": null }
      ],
      "seesProtectedFields": false
    },
    {
      "id": "chefia",
      "plugin": { "name": "review", "version": "0.1.0" },
      "name": "Validação da chefia",
      "handledBy": "Chefias da unidade do requerente",
      "deadline": 5,
      "returnReasons": ["Preenchido incorretamente"],
      "rejectReasons": ["Pedido não autorizado"],
      "fields": [],
      "seesProtectedFields": false
    },
    {
      "id": "final",
      "plugin": { "name": "final-validation", "version": "0.1.0" },
      "name": "Validação final",
      "handledBy": "Divisão Financeira",
      "deadline": 10,
      "returnReasons": ["Preenchido incorretamente"],
      "rejectReasons": ["Pedido não autorizado"],
      "fields": [],
      "seesProtectedFields": true
    }
  ],
  "transitions": [
    { "from": "pedido", "outcome": "submitted", "to": "chefia" },
    { "from": "chefia", "outcome": "approved", "to": "final" },
    { "from": "chefia", "outcome": "returned", "to": "pedido" },
    { "from": "chefia", "outcome": "rejected", "to": null },
    { "from": "final", "outcome": "approved", "to": null },
    { "from": "final", "outcome": "returned", "to": "pedido" },
    { "from": "final", "outcome": "rejected", "to": null }
  ]
}
```

## Changing the format

A change that a defiro of the previous version could not read takes the next `schemaVersion`, and the Designer goes on reading the versions before it.
