import { send, unexpected } from './http'

/**
 * A task waiting for this person in the inbox (the least of UC27 that UC17 needs). If a candidate
 * took it, reviewer is who («Rui Matos, Chefe de Divisão») and mine whether it is this person.
 */
export type InboxItem = { task: string; reference: string; requester: string; step: string; reviewer: string | null; mine: boolean }

/** A step of the path, with the reasons its reviewer may return or reject the request for (UC18) */
export type RequestStep = { id: string; name: string; handledBy: string; returnReasons: string[]; rejectReasons: string[] }

/**
 * An answer of the current version, to a question of the request's form: its type says how to show
 * the value (dates and times come as ISO 8601). On a resubmitted request, a changed one keeps the one
 * before.
 */
export type Answer = { field: string; label: string; type: string; value: unknown; changed: boolean; previous: unknown }

/** A file of the request, with the version it was attached in */
export type RequestFile = { id: string; filename: string; version: number }

/** An entry, with the reviewer's message when it returned or rejected the request */
export type HistoryLine = { at: string; text: string; message: string | null }

/** Who returned or rejected the request, as «Rui Matos, Chefe de Divisão», why, and what they wrote */
export type Decision = { by: string; reasons: string[]; message: string | null }

/** Where a decision takes the request, as the workflow says: to a step, back to its requester, or to its end */
export type Destination = { kind: 'review' | 'requester' | 'end'; step: string | null; handledBy: string | null }

/** A request as the person signed in sees it (GET /api/engine/procedures/{reference}) */
export type ReviewRequest = {
  reference: string
  workflow: string
  status: string
  currentStep: string | null
  path: RequestStep[]
  version: number
  requester: { name: string; jobTitle: string | null; unit: string | null; manager: string | null }
  answers: Answer[]
  files: RequestFile[]
  history: HistoryLine[]
  /** The task this person took and may decide now, or null */
  task: string | null
  /** Who took the current task, as «Rui Matos, Chefe de Divisão», or null */
  reviewer: string | null
  /** Who is changing the step before, after undoing its decision, while this person waits after it, or null */
  waiting: string | null
  /** This person's notes on the task they took, still theirs alone */
  notes: Note[]
  /** The notes the previous reviewer sent with their approval or, for the requester, with the return */
  notesFrom: NoteFrom[]
  /** The decision, while the request is returned or rejected */
  decision: Decision | null
  /** Whether this person made the request */
  mine: boolean
  /** Where each decision this person may take goes: approved, returned and rejected */
  outcomes: Record<string, Destination>
  /** Whether the open task is the final validation, where the checks are shown (UC22) */
  finalValidation: boolean
  /** What the system checked in the request, for the final validation's candidates; else empty */
  checks: Check[]
}

/** A check of the final validation: its message, the detail when it failed, and the fields to mark */
export type Check = { name: string; passed: boolean; message: string; detail: string | null; fields: string[] }

/** The procedure that was closed, and who may download its document */
export type Closed = { task: string; reference: string; filename: string; requesterName: string; requesterJobTitle: string | null }

/** One of this person's own requests, in «Os meus pedidos» (GET /api/engine/my-requests) */
export type MyRequest = {
  reference: string
  workflow: string
  status: string
  currentStep: string | null
  /** When the procedure was closed, as an ISO date and time, or null */
  closedAt: string | null
  hasDocument: boolean
}

export type Taken = { task: string; reference: string }

/** A reviewer's note on a field of the request: an answer's field, or «file:» and a file's id (UC19) */
export type Note = { field: string; label: string; text: string }

/** A note sent with a decision, with who wrote it: «Rui Matos, Chefe de Divisão» */
export type NoteFrom = Note & { author: string }

/** Where the decided request went: its next step and task, or none when it went back to the requester or ended */
export type Decided = { task: string; reference: string; nextStep: string | null; handledBy: string | null; nextTask: string | null }

/** The step open again, and the decision that was undone: approved, returned or rejected */
export type Undone = { task: string; reference: string; step: string; decision: string }

/**
 * A decision the server took, or the reason it refused it: someone acted first, or the next step
 * was already handled. The reason is the text the person is shown.
 */
export type Outcome<T> = { done: true; result: T } | { done: false; reason: string }

/** Who takes no part in the request may not see it */
export type Opened = { found: true; request: ReviewRequest } | { found: false; status: 403 | 404 }

const PROCEDURES = '/api/engine/procedures'

export async function listInbox(): Promise<InboxItem[]> {
  const url = '/api/engine/inbox'
  const response = await send('GET', url)
  if (!response.ok) throw unexpected('GET', url, response)
  return (await response.json()) as InboxItem[]
}

export async function openRequest(reference: string): Promise<Opened> {
  const url = `${PROCEDURES}/${encodeURIComponent(reference)}`
  const response = await send('GET', url)
  if (response.status === 403 || response.status === 404) return { found: false, status: response.status }
  if (!response.ok) throw unexpected('GET', url, response)
  return { found: true, request: (await response.json()) as ReviewRequest }
}

export async function listMyRequests(): Promise<MyRequest[]> {
  const url = '/api/engine/my-requests'
  const response = await send('GET', url)
  if (!response.ok) throw unexpected('GET', url, response)
  return (await response.json()) as MyRequest[]
}

/** The final document of a closed procedure (UC23), with the file name the server gives it */
export async function fetchDocument(reference: string): Promise<{ blob: Blob; filename: string }> {
  const url = `${PROCEDURES}/${encodeURIComponent(reference)}/document`
  const response = await send('GET', url)
  if (response.status !== 200) throw unexpected('GET', url, response)
  return { blob: await response.blob(), filename: filenameOf(response) ?? `ordem_reembolso_${reference}.pdf` }
}

// The name in Content-Disposition: the UTF-8 one (filename*) when there is one, else the plain one
function filenameOf(response: Response): string | null {
  const header = response.headers.get('Content-Disposition') ?? ''
  const encoded = /filename\*=UTF-8''([^;]+)/i.exec(header)
  if (encoded) {
    try {
      return decodeURIComponent(encoded[1].trim())
    } catch {
      // Fall through to the plain name
    }
  }
  const plain = /filename="?([^";]+)"?/i.exec(header)
  return plain ? plain[1].trim() : null
}

/** The address of a file of the request, to open in the browser */
export const fileUrl = (reference: string, file: string) => `${PROCEDURES}/${encodeURIComponent(reference)}/files/${file}`

async function decide<T>(task: string, decision: 'take' | 'release' | 'approve' | 'return' | 'reject' | 'undo', body?: unknown): Promise<Outcome<T>> {
  const url = `/api/engine/tasks/${task}/${decision}`
  const response = await send('POST', url, body)
  if (response.status === 409) return { done: false, reason: ((await response.json()) as { detail: string }).detail }
  if (!response.ok) throw unexpected('POST', url, response)
  return { done: true, result: (await response.json()) as T }
}

/** «Rever»: takes the task, or gives who took it first */
export const take = (task: string) => decide<Taken>(task, 'take')

/** «Libertar a tarefa»: gives the task back to every candidate */
export const release = (task: string) => decide<Taken>(task, 'release')

export const approve = (task: string) => decide<Decided>(task, 'approve')

/** «Devolver para correção», for reasons of the step (UC18) */
export const sendBack = (task: string, why: { reasons: string[]; message: string }) => decide<Decided>(task, 'return', why)

/** «Rejeitar o pedido», for reasons of the step (UC18) */
export const reject = (task: string, why: { reasons: string[]; message: string }) => decide<Decided>(task, 'reject', why)

export const undoDecision = (task: string) => decide<Undone>(task, 'undo')

/**
 * What closing the procedure came to: done, refused (someone acted first), invalid (the dates were not
 * accepted, shown by the dates box) or failed (the server could not close it, or did not answer).
 */
export type CloseOutcome = Outcome<Closed> | { done: false; invalid: string } | { done: false; failed: true }

/** «Validar e fechar»: closes the procedure at the final validation */
export async function close(task: string, datesAccepted: boolean): Promise<CloseOutcome> {
  const url = `/api/engine/tasks/${task}/close`
  let response: Response
  try {
    response = await send('POST', url, { datesAccepted })
  } catch {
    return { done: false, failed: true }
  }
  if (response.status === 409) return { done: false, reason: ((await response.json()) as { detail: string }).detail }
  if (response.status === 422) return { done: false, invalid: ((await response.json()) as { detail: string }).detail }
  if (response.status === 503) return { done: false, failed: true }
  if (!response.ok) throw unexpected('POST', url, response)
  return { done: true, result: (await response.json()) as Closed }
}

/** The server refused, with the text the person is shown: the step before is being changed */
export class Refused extends Error {}

async function refused(response: Response) {
  return new Refused(((await response.json()) as { detail: string }).detail)
}

const noteUrl = (task: string, field: string) => `/api/engine/tasks/${task}/notes/${encodeURIComponent(field)}`

/** Writes the note on the field, new or changed */
export async function saveNote(task: string, field: string, text: string): Promise<Note> {
  const url = noteUrl(task, field)
  const response = await send('PUT', url, { text })
  if (response.status === 409) throw await refused(response)
  if (!response.ok) throw unexpected('PUT', url, response)
  return (await response.json()) as Note
}

export async function deleteNote(task: string, field: string): Promise<void> {
  const url = noteUrl(task, field)
  const response = await send('DELETE', url)
  if (response.status === 409) throw await refused(response)
  if (!response.ok) throw unexpected('DELETE', url, response)
}

/** The key of a note on a file */
export const fileField = (file: string) => `file:${file}`
