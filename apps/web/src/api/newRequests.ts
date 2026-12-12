import { csrfHeader, send, unexpected } from './http'

/** A workflow the person may start, as «Novo pedido» lists it (GET /api/engine/workflows) */
export type Startable = {
  /** The Designer's draft, which names the workflow across its versions */
  workflow: string
  name: string
  /** The names of its steps, the request's first */
  path: string[]
  /** The working days its steps may take in all */
  days: number
}

/** The requester as their profile has them: the «Requerente» of the request, never asked */
export type Requester = { name: string; jobTitle: string | null; unit: string | null; manager: string | null }

/** A question of the request's form (UC04), with its answer type: short-text, date-time, nif… */
export type Question = {
  id: string
  label: string
  type: string
  required: boolean
  options: string[]
  /** The title of the screen it is on (#95); none for a question on a screen of its own */
  screen?: string | null
  /** For the end of a period (#95), the id of the date it cannot be before */
  after?: string | null
}

/** A file attached to a request not submitted yet, in the files question with the id `field` (UC15) */
export type AttachedFile = { id: string; field: string; filename: string; size: number }

/** A request started and not submitted yet, with what its form asks and the files attached so far */
export type RequestForm = { reference: string; workflow: string; requester: Requester; fields: Question[]; files: AttachedFile[] }

/** Where the submitted request went: the first review step and who handles it */
export type Submitted = { reference: string; step: string; handledBy: string }

/** The file attached, or why not, as the requester reads it */
export type Attachment = { done: true; file: AttachedFile } | { done: false; reason: string }

export type Started = { started: true; reference: string } | { started: false; status: 403 | 404 }

/** The submission, or why not: a message for each field to correct, by its id, or the server's reason */
export type Submission = { done: true; result: Submitted } | { done: false; fields: Record<string, string>; reason: string }

const PROCEDURES = '/api/engine/procedures'

export async function listStartable(): Promise<Startable[]> {
  const url = '/api/engine/workflows'
  const response = await send('GET', url)
  if (!response.ok) throw unexpected('GET', url, response)
  return (await response.json()) as Startable[]
}

/** «Iniciar pedido»: the request gets its reference now */
export async function startRequest(workflow: string): Promise<Started> {
  const response = await send('POST', PROCEDURES, { workflow })
  if (response.status === 403 || response.status === 404) return { started: false, status: response.status }
  if (!response.ok) throw unexpected('POST', PROCEDURES, response)
  return { started: true, reference: ((await response.json()) as { reference: string }).reference }
}

/** The form of a request this person started, or null once it is submitted, or if it is not theirs */
export async function openForm(reference: string): Promise<RequestForm | null> {
  const url = `${PROCEDURES}/${encodeURIComponent(reference)}/form`
  const response = await send('GET', url)
  if (response.status === 404) return null
  if (!response.ok) throw unexpected('GET', url, response)
  return (await response.json()) as RequestForm
}

/** «Submeter pedido», with the answers by the question's id, dates and times as ISO 8601 */
export async function submitRequest(reference: string, answers: Record<string, unknown>): Promise<Submission> {
  const url = `${PROCEDURES}/${encodeURIComponent(reference)}/submission`
  const response = await send('POST', url, { answers })
  if (response.status === 422 || response.status === 409) {
    const problem = (await response.json()) as { detail: string; fields?: Record<string, string> }
    return { done: false, fields: problem.fields ?? {}, reason: problem.detail }
  }
  if (!response.ok) throw unexpected('POST', url, response)
  return { done: true, result: (await response.json()) as Submitted }
}

/** Attaches a file in a files question of the request (UC15): a PDF, JPG or PNG of up to 10 MB */
export async function attachFile(reference: string, field: string, file: File): Promise<Attachment> {
  const url = `${PROCEDURES}/${encodeURIComponent(reference)}/files`
  const body = new FormData()
  body.append('field', field)
  body.append('file', file)
  // the browser writes the multipart Content-Type, with its boundary
  const response = await fetch(url, { method: 'POST', credentials: 'same-origin', headers: { Accept: 'application/json', ...csrfHeader() }, body })
  if (response.status === 422 || response.status === 413 || response.status === 409) {
    return { done: false, reason: ((await response.json()) as { detail: string }).detail }
  }
  if (!response.ok) throw unexpected('POST', url, response)
  return { done: true, file: (await response.json()) as AttachedFile }
}

/** A file removed, or why it was not */
export type Removal = { done: true } | { done: false; reason: string }

/** Removes a file attached to the request; one that was already gone counts as removed */
export async function removeFile(reference: string, id: string): Promise<Removal> {
  const url = `${PROCEDURES}/${encodeURIComponent(reference)}/files/${encodeURIComponent(id)}`
  const response = await send('DELETE', url)
  if (response.status === 409) return { done: false, reason: ((await response.json()) as { detail: string }).detail }
  if (!response.ok && response.status !== 404) throw unexpected('DELETE', url, response)
  return { done: true }
}
