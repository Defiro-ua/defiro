/** A plugin at one version: what a step of a workflow runs (the Registry's catalogue) */
export type PluginRef = { name: string; version: string }

/** The answer types of a question (docs/workflow-specification.md) */
export type FieldType = 'short-text' | 'long-text' | 'number' | 'date' | 'date-time' | 'single-choice' | 'yes-no' | 'files' | 'nif' | 'iban'

/**
 * One question of a step's form: of the request form (UC04), where name, unit and manager are never
 * questions, as they come from the profile; or of a review step, for what its reviewer records (#92)
 */
export type Field = {
  id: string
  /** The question, as the requester reads it */
  label: string
  type: FieldType
  required: boolean
  /** The answers to choose from, one per line as written, for a single choice */
  options: string[]
  /** The title of the form's screen it is on (#95); none for a question on a screen of its own */
  screen?: string | null
  /** For the end of a period (#95), the id of the date it cannot be before */
  after?: string | null
}

/** The cards of the answer types, in the order the designer shows them */
export const answerTypes: Array<{ type: FieldType; name: string; example: string }> = [
  { type: 'short-text', name: 'Texto curto', example: 'Uma linha. Ex.: local, matrícula' },
  { type: 'long-text', name: 'Texto longo', example: 'Várias linhas. Ex.: justificação' },
  { type: 'number', name: 'Número', example: 'Só algarismos. Ex.: quantidade' },
  { type: 'date', name: 'Data', example: 'Dia, mês e ano' },
  { type: 'date-time', name: 'Data e hora', example: 'Dia, mês, ano e hora' },
  { type: 'single-choice', name: 'Escolha única', example: 'Uma de várias opções que define' },
  { type: 'yes-no', name: 'Sim ou não', example: 'Duas opções: sim ou não' },
  { type: 'files', name: 'Ficheiros', example: 'Documentos que o requerente junta' },
  { type: 'nif', name: 'NIF', example: 'Número de contribuinte, verificado. Ex.: 123 456 789' },
  { type: 'iban', name: 'IBAN', example: 'Conta bancária portuguesa, verificada. Ex.: PT50 0002 0123 1234 5678 9015 4' },
]

/** The answer types a period's dates can have */
export const dateTypes: FieldType[] = ['date', 'date-time']

/** How a question is named in the lists: by its label, or as a question with none */
export const fieldTitle = (q: Field) => q.label.trim() || 'Campo sem rótulo'

export const answerTypeName = (type: FieldType) => answerTypes.find((a) => a.type === type)?.name ?? type

/** What the form fills in from the requester's profile: shown, never asked */
export const profileFields = ['Nome', 'Unidade orgânica', 'Chefia direta']

/** One step of the path, as the Designer keeps it (GET and PUT /api/designer/drafts/{id}) */
export type Step = {
  id: string
  plugin: PluginRef
  name: string
  /** The group or unit that handles the step; for the request, who can make it */
  handledBy: string | null
  /** Legal deadline in working days; the request has none */
  deadline: number | null
  returnReasons: string[]
  rejectReasons: string[]
  /** The questions of the step's form: the request form, or what the step's reviewer records (#92) */
  fields: Field[]
  /**
   * Whether whoever handles the step sees the NIF and the IBAN in full: the other steps see them
   * masked, and the requester always sees their own (pending alterations §2.3). Unmarked when missing
   */
  seesProtectedFields?: boolean
}

/** `code` starts the references of the requests, such as AC (#95); a draft with none takes the initials of its name */
export type Draft = { name: string; code?: string; steps: Step[] }

/** A missing or invalid answer: the field it belongs to and what to tell the Workflow Manager */
export type Problem = { field: string; message: string }

export type ReasonList = 'returnReasons' | 'rejectReasons'

export const REQUEST = 'submission'
export const REVIEW = 'review'
export const FINAL_VALIDATION = 'final-validation'

export type DraftChange =
  | { t: 'name'; v: string }
  | { t: 'step'; step: string; k: 'name' | 'handledBy'; v: string }
  | { t: 'deadline'; step: string; v: string }
  | { t: 'seesProtectedFields'; step: string; v: boolean }
  | { t: 'addStep'; id: string; plugin: PluginRef }
  | { t: 'removeStep'; step: string }
  | { t: 'moveStep'; step: string; by: -1 | 1 }
  | { t: 'addReason'; step: string; list: ReasonList }
  | { t: 'renameReason'; step: string; list: ReasonList; index: number; v: string }
  | { t: 'removeReason'; step: string; list: ReasonList; index: number }
  /** A new question at the end of a step's form: the request's, unless another step is given */
  | { t: 'addField'; id: string; step?: string }
  | { t: 'field'; field: string; patch: Partial<Omit<Field, 'id' | 'options'>> }
  | { t: 'options'; field: string; v: string }
  | { t: 'moveField'; field: string; by: -1 | 1 }
  | { t: 'removeField'; field: string }
  | { t: 'code'; v: string }
  /** The screen a question is on: it goes to the end of that screen, or to a new screen where it was */
  | { t: 'screen'; field: string; v: string }
  | { t: 'renameScreen'; from: string; to: string }
  | { t: 'moveScreen'; screen: string; by: -1 | 1 }
  /** Two dates at the end of the request form, on its last screen: the end cannot be before the start */
  | { t: 'addPeriod'; start: string; end: string }

export const isRequest = (s: Step) => s.plugin.name === REQUEST
export const isFinalValidation = (s: Step) => s.plugin.name === FINAL_VALIDATION

/** Every change to a draft, as a pure function: the browser edits the draft, the Designer keeps it */
export function changeDraft(d: Draft, c: DraftChange): Draft {
  const steps = d.steps
  const requestId = steps.find(isRequest)?.id ?? ''
  /** Changes the request form, keeping the questions of each screen together */
  const requestForm = (f: (fields: Field[]) => Field[]) => update(requestId, (s) => ({ ...s, fields: arranged(f(s.fields)) }))
  const update = (id: string, f: (s: Step) => Step) => ({ ...d, steps: steps.map((s) => (s.id === id ? f(s) : s)) })
  /** Changes the form of the step that has this question */
  const form = (id: string, f: (fields: Field[]) => Field[]) => ({
    ...d,
    steps: steps.map((s) => (s.fields.some((q) => q.id === id) ? { ...s, fields: f(s.fields) } : s)),
  })
  const question = (id: string, f: (q: Field) => Field) => form(id, (fields) => fields.map((q) => (q.id === id ? f(q) : q)))
  switch (c.t) {
    case 'name': {
      const follows = (d.code ?? initials(d.name)) === initials(d.name)
      return { ...d, name: c.v, ...(follows ? { code: initials(c.v) } : {}) }
    }
    case 'code':
      return { ...d, code: c.v.toUpperCase() }
    case 'step':
      return update(c.step, (s) => ({ ...s, [c.k]: c.v }))
    case 'deadline': {
      const value = c.v.trim()
      const deadline = /^\d+$/.test(value) ? Number(value) : null
      return update(c.step, (s) => ({ ...s, deadline: Number.isSafeInteger(deadline) ? deadline : null }))
    }
    case 'seesProtectedFields':
      return update(c.step, (s) => ({ ...s, seesProtectedFields: c.v }))
    case 'addStep':
      return { ...d, steps: withStep(steps, c.id, c.plugin) }
    case 'removeStep':
      return { ...d, steps: steps.filter((s) => s.id !== c.step || isRequest(s)) }
    case 'moveStep':
      return { ...d, steps: moved(steps, c.step, c.by) }
    case 'addReason':
      return update(c.step, (s) => ({ ...s, [c.list]: [...s[c.list], ''] }))
    case 'renameReason':
      return update(c.step, (s) => ({ ...s, [c.list]: s[c.list].map((r, i) => (i === c.index ? c.v : r)) }))
    case 'removeReason':
      return update(c.step, (s) => ({ ...s, [c.list]: s[c.list].filter((_, i) => i !== c.index) }))
    case 'addField': {
      const owner = c.step ?? requestId
      return update(owner, (s) => {
        const last = s.fields.at(-1)
        const screen = last && screenOf(last)
        return { ...s, fields: [...s.fields, { id: c.id, label: '', type: 'short-text', required: false, options: [], ...(screen ? { screen } : {}) }] }
      })
    }
    case 'field': {
      // The dates of a period keep the same type
      const together = c.patch.type && dateTypes.includes(c.patch.type) ? partnerIn(ownerOf(d, c.field)?.fields ?? [], c.field)?.id : undefined
      return form(c.field, (fields) =>
        fields.map((q) => (q.id === c.field ? { ...q, ...c.patch } : q.id === together ? { ...q, type: c.patch.type ?? q.type } : q)),
      )
    }
    case 'options':
      return question(c.field, (q) => ({ ...q, options: c.v.split(/\r?\n/) }))
    case 'moveField':
      return form(c.field, (fields) => movedField(fields, c.field, c.by))
    case 'removeField': {
      const partner = partnerIn(ownerOf(d, c.field)?.fields ?? [], c.field)?.id
      return form(c.field, (fields) => fields.filter((q) => q.id !== c.field && q.id !== partner))
    }
    case 'screen':
      return form(c.field, (fields) => onScreen(fields, c.field, c.v))
    case 'renameScreen': {
      const to = c.to.trim()
      if (!to) return d
      return requestForm((fields) => fields.map((q) => (screenOf(q) === c.from ? { ...q, screen: to } : q)))
    }
    case 'moveScreen':
      return requestForm((fields) => movedBlock(fields, c.screen, c.by))
    case 'addPeriod':
      return requestForm((fields) => {
        const last = fields.at(-1)
        const screen = (last && screenOf(last)) || 'Período'
        const date = { type: 'date' as const, required: true, options: [], screen }
        return [...fields, { id: c.start, label: 'Início', ...date, after: null }, { id: c.end, label: 'Fim', ...date, after: c.start }]
      })
  }
}

/** The final validation closes the procedure: there is at most one, and it stays the last step */
function withStep(steps: Step[], id: string, plugin: PluginRef): Step[] {
  const final = steps.findIndex(isFinalValidation)
  const finalValidation = plugin.name === FINAL_VALIDATION
  if (finalValidation && final >= 0) return steps
  const step: Step = {
    id,
    plugin,
    name: finalValidation ? 'Validação final' : 'Revisão',
    handledBy: null,
    deadline: null,
    returnReasons: ['Preenchido incorretamente'],
    rejectReasons: ['Pedido não autorizado'],
    fields: [],
    seesProtectedFields: false,
  }
  const at = final >= 0 ? final : steps.length
  return [...steps.slice(0, at), step, ...steps.slice(at)]
}

/** A review step swaps with its neighbour, if that neighbour is a review step too */
function moved(steps: Step[], id: string, by: -1 | 1): Step[] {
  const from = steps.findIndex((s) => s.id === id)
  const to = from + by
  const isReview = (i: number) => i >= 0 && i < steps.length && steps[i].plugin.name === REVIEW
  if (from < 0 || !isReview(from) || !isReview(to)) return steps
  const path = [...steps]
  ;[path[from], path[to]] = [path[to], path[from]]
  return path
}

export const canMove = (steps: Step[], id: string, by: -1 | 1) => moved(steps, id, by) !== steps

/** A question moves inside its screen; a question with no screen moves as a screen of its own */
function movedField(fields: Field[], id: string, by: -1 | 1): Field[] {
  const from = fields.findIndex((q) => q.id === id)
  if (from < 0) return fields
  if (!screenOf(fields[from])) return movedBlock(fields, keyOf(fields[from]), by)
  const to = from + by
  if (to < 0 || to >= fields.length || screenOf(fields[to]) !== screenOf(fields[from])) return fields
  const form = [...fields]
  ;[form[from], form[to]] = [form[to], form[from]]
  return form
}

/** A screen of the form: its questions, in order; a question with no screen is a screen of its own */
export type Block = { key: string; screen: string | null; fields: Field[] }

/** The title of the question's screen as the Designer keeps it, without the spaces at the ends; none if blank */
export const screenOf = (q: Field) => q.screen?.trim() || null

const keyOf = (q: Field) => screenOf(q) ?? '#' + q.id

/** The screens of a form, in order, as the questions are kept (see `arranged`) */
export function blocksOf(fields: Field[]): Block[] {
  const blocks: Block[] = []
  for (const q of fields) {
    const last = blocks.at(-1)
    if (last && screenOf(q) && last.screen === screenOf(q)) last.fields.push(q)
    else blocks.push({ key: keyOf(q), screen: screenOf(q), fields: [q] })
  }
  return blocks
}

/**
 * The questions with those of each screen together: screens in the order their title first appears,
 * questions in their order; a question with no screen keeps its place. The server does the same
 * when it keeps a draft (#95).
 */
export function arranged(fields: Field[]): Field[] {
  const screens = new Map<unknown, Field[]>()
  for (const q of fields) {
    const key = screenOf(q) ?? q
    screens.set(key, [...(screens.get(key) ?? []), q])
  }
  return [...screens.values()].flat()
}

/** A screen swaps with its neighbour, with all its questions */
function movedBlock(fields: Field[], key: string, by: -1 | 1): Field[] {
  const blocks = blocksOf(fields)
  const from = blocks.findIndex((b) => b.key === key)
  const to = from + by
  if (from < 0 || to < 0 || to >= blocks.length) return fields
  ;[blocks[from], blocks[to]] = [blocks[to], blocks[from]]
  return blocks.flatMap((b) => b.fields)
}

export const canMoveScreen = (fields: Field[], screen: string, by: -1 | 1) => movedBlock(fields, screen, by) !== fields

/** The other date of the question's period, if it is part of one */
export const partnerIn = (fields: Field[], id: string) => {
  const q = fields.find((f) => f.id === id)
  if (!q) return undefined
  return q.after ? fields.find((f) => f.id === q.after) : fields.find((f) => f.after === q.id)
}

/**
 * Puts a question, with the other date of its period, on a screen: at the end of that screen if
 * there is one, or else where it was, after what is left of the screen it leaves
 */
function onScreen(fields: Field[], id: string, title: string): Field[] {
  // Kept as written while it is being written; the server keeps it without the spaces at the ends
  const screen = title.trim() ? title : null
  const ids = [id, partnerIn(fields, id)?.id]
  const first = fields.findIndex((q) => ids.includes(q.id))
  if (first < 0) return fields
  const left = screenOf(fields[first])
  const moving = fields.filter((q) => ids.includes(q.id)).map((q) => ({ ...q, screen }))
  const rest = fields.filter((q) => !ids.includes(q.id))
  const lastOf = (s: string | null) => (s ? rest.findLastIndex((q) => screenOf(q) === s) : -1)
  let at = lastOf(screen?.trim() || null)
  if (at < 0) at = lastOf(left)
  const index = at >= 0 ? at + 1 : fields.slice(0, first).filter((q) => !ids.includes(q.id)).length
  return arranged([...rest.slice(0, index), ...moving, ...rest.slice(index)])
}

const SMALL_WORDS = new Set(['a', 'o', 'as', 'os', 'e', 'de', 'da', 'do', 'das', 'dos', 'em', 'no', 'na', 'nos', 'nas', 'ao', 'aos', 'com', 'para', 'por'])

/** The first letters of the name's words, without the small words, up to four; one word gives its first two letters */
export function initials(name: string): string {
  const plain = name.normalize('NFD').replace(/\p{M}/gu, '').toUpperCase()
  const words = plain.split(/[^A-Z0-9]+/).filter((w) => /^[A-Z]/.test(w))
  const named = words.filter((w) => !SMALL_WORDS.has(w.toLowerCase()))
  const chosen = named.length ? named : words
  if (chosen.length === 1) return chosen[0].replace(/[^A-Z]/g, '').slice(0, 2)
  return chosen
    .slice(0, 4)
    .map((w) => w[0])
    .join('')
}

export const canMoveField = (d: Draft, id: string, by: -1 | 1) => {
  const fields = ownerOf(d, id)?.fields ?? []
  return movedField(fields, id, by) !== fields
}

/** The step whose form has this question */
export const ownerOf = (d: Draft, id: string) => d.steps.find((s) => s.fields.some((q) => q.id === id))

/** What is wrong with a question, in a few words for the list of questions; empty when nothing is */
export function fieldProblem(q: Field, fields: Field[] = []): string {
  if (blank(q.label)) return 'Falta o rótulo'
  if (q.type === 'single-choice' && q.options.filter((o) => !blank(o)).length < 2) return 'Faltam opções de resposta (pelo menos duas)'
  if (
    q.after &&
    !endsAPeriod(
      fields,
      fields.findIndex((f) => f.id === q.id),
    )
  )
    return 'O período não está certo'
  return ''
}

/** The end of a period starts at an earlier date of its own type, on its own screen, as the server checks */
function endsAPeriod(fields: Field[], j: number): boolean {
  const end = fields[j]
  const start = fields.slice(0, Math.max(j, 0)).find((q) => q.id === end?.after)
  return !!start && dateTypes.includes(end.type) && end.type === start.type && !!screenOf(end) && screenOf(end) === screenOf(start)
}

const FORM = 'Formulário do pedido'

/** The request form asks at least one question; a review step can ask none (#92) */
function problemsOfForm(fields: Field[]): Problem[] {
  if (!fields.length)
    return [
      {
        field: 'steps[0].fields',
        message: `${FORM}: ainda não tem perguntas para quem faz o pedido… crie pelo menos uma pergunta, por exemplo «Material pedido»`,
      },
    ]
  return problemsOfQuestions(fields, 'steps[0]', FORM)
}

/** Each question of a step has a label and, for a single choice, two options; `form` names the step in the messages */
function problemsOfQuestions(fields: Field[], step: string, form: string): Problem[] {
  return fields.flatMap((q, j) => {
    const at = `${step}.fields[${j}]`
    const where = `${form}, campo ${j + 1}${blank(q.label) ? '' : ` («${q.label}»)`}: `
    const problems: Problem[] = []
    if (blank(q.label)) problems.push({ field: `${at}.label`, message: where + 'falta o rótulo.' })
    if (q.type === 'single-choice' && q.options.filter((o) => !blank(o)).length < 2)
      problems.push({ field: `${at}.options`, message: where + 'faltam opções de resposta (pelo menos duas).' })
    if (q.after && !endsAPeriod(fields, j))
      problems.push({ field: `${at}.after`, message: where + 'o período tem de começar numa data do mesmo tipo, antes deste campo e no mesmo ecrã.' })
    return problems
  })
}

const blank = (text: string | null | undefined) => !text || !text.trim()

/**
 * The same checks the Designer makes when publishing, so the Workflow Manager sees each problem
 * next to its field before going on. The Designer stays the judge: it checks again.
 */
export function problemsOf(d: Draft): Problem[] {
  const problems: Problem[] = []
  if (blank(d.name)) problems.push({ field: 'name', message: 'Dê um nome ao workflow.' })
  const code = d.code ?? initials(d.name)
  if (blank(code) && !blank(d.name)) problems.push({ field: 'code', message: 'Dê um código ao workflow, de 2 a 4 letras maiúsculas.' })
  else if (!blank(code) && !/^[A-Z]{2,4}$/.test(code))
    problems.push({ field: 'code', message: 'O código do workflow tem de ter de 2 a 4 letras maiúsculas, por exemplo AC.' })
  d.steps.forEach((s, k) => {
    const field = `steps[${k}]`
    const named = `Passo ${k + 1}${blank(s.name) ? '' : ` («${s.name}»)`}`
    const where = named + ': '
    if (blank(s.name)) problems.push({ field: `${field}.name`, message: where + 'falta o nome.' })
    if (blank(s.handledBy)) problems.push({ field: `${field}.handledBy`, message: where + 'escolha quem trata.' })
    if (isRequest(s)) {
      if (s.seesProtectedFields)
        problems.push({
          field: `${field}.seesProtectedFields`,
          message: where + 'quem faz o pedido vê sempre o NIF e o IBAN por inteiro, por isso só se marca um passo que trata o pedido.',
        })
      return
    }
    if (s.deadline === null) problems.push({ field: `${field}.deadline`, message: where + 'indique o prazo legal, de 1 a 90 dias úteis.' })
    else if (!Number.isInteger(s.deadline) || s.deadline < 1 || s.deadline > 90)
      problems.push({ field: `${field}.deadline`, message: where + 'o prazo legal tem de ser de 1 a 90 dias úteis.' })
    if (!s.returnReasons.length && !s.rejectReasons.length)
      problems.push({ field: `${field}.reasons`, message: where + 'acrescente pelo menos um motivo para devolver ou rejeitar.' })
    const unnamed = (list: ReasonList, kind: string) =>
      s[list].forEach((r, j) => {
        if (blank(r)) problems.push({ field: `${field}.${list}[${j}]`, message: `${where}dê um nome ao motivo de ${kind} ${j + 1}.` })
      })
    unnamed('returnReasons', 'devolução')
    unnamed('rejectReasons', 'rejeição')
    problems.push(...problemsOfQuestions(s.fields, field, named))
  })
  const request = d.steps.find(isRequest)
  if (request) problems.push(...problemsOfForm(request.fields))
  return problems
}

/** Only decisions count, even if an old draft put a deadline on the request. */
export const totalDeadline = (d: Draft) => d.steps.reduce((total, s) => (isRequest(s) ? total : total + (s.deadline ?? 0)), 0)
