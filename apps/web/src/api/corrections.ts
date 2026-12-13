import type { NoteFrom } from './engine'
import { send, unexpected } from './http'
import type { AttachedFile, Question, Requester } from './newRequests'

/** A request of this person that came back to them to be corrected (UC20), as the inbox lists it */
export type ReturnedRequest = { reference: string; workflow: string; by: string; reasons: string[]; at: string }

/** A file the request has from a version already sent, in its files question */
export type KeptFile = { id: string; field: string; filename: string }

/**
 * The request to correct: its form, the answers of its last version, its files, who returned it and
 * why, and the notes they sent with it. `attached` are the files added since it came back.
 */
export type Correction = {
  reference: string
  workflow: string
  requester: Requester
  fields: Question[]
  version: number
  answers: Record<string, unknown>
  files: KeptFile[]
  attached: AttachedFile[]
  /** The message is optional when the return has notes (UC18) */
  returned: { by: string; reasons: string[]; message: string | null }
  notes: NoteFrom[]
}

/** While the reviewer who returned the request undoes that, its requester waits: what they read */
export type Waiting = { waiting: string }

/** The request sent again: the version it now is, and the step it went to */
export type Resubmitted = { reference: string; version: number; step: string; handledBy: string }

export type Resubmission = { done: true; result: Resubmitted } | { done: false; fields: Record<string, string>; reason: string }

const PROCEDURES = '/api/engine/procedures'

export async function listReturned(): Promise<ReturnedRequest[]> {
  const url = '/api/engine/returned'
  const response = await send('GET', url)
  if (!response.ok) throw unexpected('GET', url, response)
  return (await response.json()) as ReturnedRequest[]
}

/**
 * The request to correct, what to wait for while its return is being undone, or null if it is not
 * waiting to be corrected, or not this person's
 */
export async function openCorrection(reference: string): Promise<Correction | Waiting | null> {
  const url = `${PROCEDURES}/${encodeURIComponent(reference)}/correction`
  const response = await send('GET', url)
  if (response.status === 404) return null
  if (response.status === 409) return { waiting: ((await response.json()) as { detail: string }).detail }
  if (!response.ok) throw unexpected('GET', url, response)
  return (await response.json()) as Correction
}

/**
 * «Reenviar pedido», with all the answers by the question's id, as a submission (UC13) has them, and
 * the version that was corrected: the Engine refuses it if the request was corrected since, in another tab
 */
export async function resubmit(reference: string, expectedVersion: number, answers: Record<string, unknown>): Promise<Resubmission> {
  const url = `${PROCEDURES}/${encodeURIComponent(reference)}/resubmission`
  const response = await send('POST', url, { expectedVersion, answers })
  if (response.status === 422 || response.status === 409) {
    const problem = (await response.json()) as { detail: string; fields?: Record<string, string> }
    return { done: false, fields: problem.fields ?? {}, reason: problem.detail }
  }
  if (!response.ok) throw unexpected('POST', url, response)
  return { done: true, result: (await response.json()) as Resubmitted }
}
