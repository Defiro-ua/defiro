import type { Question } from '../api/newRequests'

/** A screen of the form between the requester's profile and the summary, with its questions (#95) */
export type Part = {
  /** The title the Workflow Manager gave the screen or, for a question on a screen of its own, its label */
  title: string
  questions: Question[]
  /** Whether it has a title of its own: the first one then also shows the requester's profile */
  titled: boolean
  /** Whether it is one question that the screen's title already names, so its label is not repeated */
  single: boolean
}

/**
 * The screens of a form. The Designer keeps the questions of each screen together, so a new screen
 * starts where the title changes; a question with no screen is a screen of its own.
 */
export function partsOf(questions: Question[]): Part[] {
  const parts: Part[] = []
  for (const q of questions) {
    const last = parts.at(-1)
    if (q.screen && last?.titled && last.title === q.screen) last.questions.push(q)
    else parts.push({ title: q.screen || q.label, questions: [q], titled: !!q.screen, single: false })
  }
  return parts.map((p) => ({ ...p, single: p.questions.length === 1 && p.questions[0].label === p.title }))
}
