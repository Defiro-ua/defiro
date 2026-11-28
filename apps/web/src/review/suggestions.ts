import type { TypedAnswer } from './answers'
import { DATES_REASON, datesMessage } from './certificateDates'

type Answers = TypedAnswer[]

/** The reasons that write something in the message when chosen, and what they write from the answers */
const suggestions: Record<string, (answers: Answers) => string> = {
  [DATES_REASON]: datesMessage,
}

/** What choosing this reason suggests for the message, or nothing */
export const suggestedMessage = (reason: string, answers: Answers) => suggestions[reason]?.(answers) ?? ''
