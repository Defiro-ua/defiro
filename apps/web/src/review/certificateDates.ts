import { shown, type TypedAnswer } from './answers'

/** The reason that fills in the message with the dates (UC18 #6), as the workflow names it */
export const DATES_REASON = 'Datas do certificado não coincidem'

// The questions of the «Ajudas de custo» form with the trip's and the certificate's dates (UC04)
const DEPARTURE = 'partida'
const RETURN = 'regresso'
const CERTIFICATE_STARTS = 'certIni'
const CERTIFICATE_ENDS = 'certFim'

/**
 * The prototype's message when the certificate's dates are not the trip's, or nothing when they
 * match or one is missing. The dates are the answers to the form's questions, by their ids.
 */
export function datesMessage(answers: TypedAnswer[]): string {
  // The day of a date, or of a date and time, as ISO 8601 keeps it
  const dayOf = (field: string): string | undefined => {
    const value = answers.find((a) => a.field === field)?.value
    return typeof value === 'string' && /^\d{4}-\d{2}-\d{2}/.test(value) ? value.slice(0, 10) : undefined
  }
  const start = dayOf(CERTIFICATE_STARTS)
  const end = dayOf(CERTIFICATE_ENDS) ?? start
  const departure = dayOf(DEPARTURE)
  const back = dayOf(RETURN)
  if (!start || !end || !departure || !back) return ''
  if (start === departure && end === back) return ''
  const day = (iso: string) => shown('date', iso)
  return (
    `O certificado indica ${day(start)} a ${day(end)} e a deslocação foi de ${day(departure)} a ${day(back)}.` +
    ' Junte o certificado correto ou corrija as datas da deslocação.'
  )
}
