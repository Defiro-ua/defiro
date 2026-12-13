import type { AttachedFile, Question } from '../api/newRequests'

/**
 * What the requester typed, by the question's id: text as typed, dates as dd/mm/aaaa, a date and
 * time's time under timeKey(id) as hh:mm, a yes-no as «sim» or «não». The answers only exist once
 * what was typed is right (answersOf).
 */
export type Typed = Record<string, string>

export const timeKey = (id: string) => `${id}-hora`

const FILES = 'files'

/** A files question takes files, attached as they are chosen (UC15), and nothing typed */
export const takesFiles = (q: Question) => q.type === FILES

const typedIn = (questions: Question[]) => questions.filter((q) => !takesFiles(q))

/** The most a file may have: 10 MB, as the Engine has it */
export const MOST_BYTES = 10 * 1024 * 1024

/**
 * What is wrong with a file before it is sent, as the Engine says it, or '': a PDF, JPG or PNG of up
 * to 10 MB, as the prototype has it. Here by its name; the Engine also looks at its content.
 */
export function fileProblem(file: { name: string; size: number }): string {
  const problem = !/\.(pdf|jpe?g|png)$/i.test(file.name)
    ? 'não é PDF, JPG nem PNG'
    : file.size === 0
      ? 'está vazio'
      : file.size > MOST_BYTES
        ? 'tem mais de 10 MB'
        : ''
  return problem && `Não foi possível juntar «${file.name}»: ${problem}.`
}

/** The size of a file as people read it: 240 KB, 2,4 MB */
export function sizeOf(bytes: number): string {
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1).replace('.', ',')} MB`
}

const digits = (v: string, max: number) => v.replace(/\D/g, '').slice(0, max)
const grouped = (v: string, n: number) => v.replace(new RegExp(`(.{${n}})(?=.)`, 'g'), '$1 ')

/** Grouped while typed, as the prototype does: 234 567 414 */
export const maskNif = (v: string) => grouped(digits(v, 9), 3)

/** Grouped while typed, in capitals: PT50 0035 0000 1234 5678 9016 3 */
export const maskIban = (v: string) =>
  grouped(
    v
      .replace(/[^0-9a-zA-Z]/g, '')
      .toUpperCase()
      .slice(0, 25),
    4,
  )

/** Adds the slashes while typing: 08112026 → 08/11/2026 */
export function maskDate(v: string) {
  const n = digits(v, 8)
  return n.slice(0, 2) + (n.length > 2 ? '/' + n.slice(2, 4) : '') + (n.length > 4 ? '/' + n.slice(4) : '')
}

/** Adds the colon while typing: 0730 → 07:30 */
export function maskTime(v: string) {
  const n = digits(v, 4)
  return n.slice(0, 2) + (n.length > 2 ? ':' + n.slice(2) : '')
}

const DATE = /^(\d{2})\/(\d{2})\/(\d{4})$/

/** dd/mm/aaaa → aaaa-mm-dd, or '' when it is not a day of the calendar */
export function dateFromText(text: string) {
  const m = DATE.exec(text.trim())
  if (!m) return ''
  const [day, month, year] = [Number(m[1]), Number(m[2]), Number(m[3])]
  const x = new Date(year, month - 1, day, 12)
  return x.getFullYear() === year && x.getMonth() === month - 1 && x.getDate() === day ? `${m[3]}-${m[2]}-${m[1]}` : ''
}

export function timeOk(text: string) {
  const m = /^(\d{2}):(\d{2})$/.exec(text.trim())
  return !!m && Number(m[1]) < 24 && Number(m[2]) < 60
}

// «Partida» in the middle of a sentence: «partida». A label that starts with an acronym, such as
// «IBAN», stays as it is. As the Engine writes its messages.
function inSentence(label: string) {
  return label.length > 1 && label[1] === label[1].toLowerCase() && label[1] !== label[1].toUpperCase() ? label[0].toLowerCase() + label.slice(1) : label
}

/** What the Engine says of a required question left empty */
function missing(q: Question) {
  switch (q.type) {
    case 'date-time':
      return `Indique a data e a hora de ${inSentence(q.label)}.`
    case 'date':
      return `Indique a data de ${inSentence(q.label)}.`
    case 'single-choice':
      return `Escolha uma opção em «${q.label}».`
    case 'yes-no':
      return `Responda sim ou não a «${q.label}».`
    case 'nif':
      return 'Indique o NIF.'
    case 'iban':
      return 'Indique o IBAN.'
    case FILES:
      return `Junte um ficheiro em «${q.label}».`
    default:
      return `Preencha «${q.label}».`
  }
}

const WRONG_DATE = 'Escreva a data com dia, mês e ano: dd/mm/aaaa, por exemplo 12/10/2026.'
const WRONG_TIME = 'Escreva a hora com 4 algarismos, de 00:00 a 23:59, por exemplo 08:30.'

function dateProblem(q: Question, text: string) {
  if (!DATE.test(text)) return WRONG_DATE
  return dateFromText(text) ? '' : `A data de ${inSentence(q.label)} não é possível.`
}

// As written in Portugal: 1.500 is a thousand and five hundred, 12,5 has a decimal
const NUMBER = /^-?(\d{1,3}(\.\d{3})+|\d+)(,\d+)?$/
const numberOf = (text: string) => Number(text.replace(/\./g, '').replace(',', '.'))

function numberProblem(q: Question, text: string) {
  if (NUMBER.test(text)) return ''
  return /^-?[\d.]+$/.test(text) ? `Em «${q.label}», as casas decimais vão depois de uma vírgula, por exemplo 12,5.` : `«${q.label}» tem de ser um número.`
}

// No NIF starts with 0, though 000 000 000's check digit works out
function nifOk(nif: string) {
  if (nif.startsWith('0')) return false
  const sum = [...nif.slice(0, 8)].reduce((total, d, k) => total + Number(d) * (9 - k), 0)
  const check = 11 - (sum % 11)
  return (check >= 10 ? 0 : check) === Number(nif[8])
}

// ISO 13616: the country and check digits go to the end, letters become numbers, modulo 97 is 1
function ibanOk(iban: string) {
  const moved = iban.slice(4) + iban.slice(0, 4)
  let rest = 0
  for (const c of moved) {
    for (const d of String(Number.parseInt(c, 36))) rest = (rest * 10 + Number(d)) % 97
  }
  return rest === 1
}

/** What is wrong with the answer to a question, as the Engine says it, or '' */
export function problemOf(q: Question, typed: Typed): string {
  const text = (typed[q.id] ?? '').trim()
  const time = (typed[timeKey(q.id)] ?? '').trim()
  if (!text && !(q.type === 'date-time' && time)) return q.required ? missing(q) : ''
  switch (q.type) {
    case 'date':
      return dateProblem(q, text)
    case 'date-time':
      if (!text) return `Indique a data de ${inSentence(q.label)}.`
      if (dateProblem(q, text)) return dateProblem(q, text)
      if (!time) return `Indique a hora de ${inSentence(q.label)}.`
      return timeOk(time) ? '' : WRONG_TIME
    case 'number':
      return numberProblem(q, text)
    case 'single-choice':
      return q.options.includes(text) ? '' : `Escolha uma das opções de «${q.label}».`
    case 'nif': {
      const nif = text.replace(/\s/g, '')
      if (!/^\d{9}$/.test(nif)) return 'O NIF tem 9 algarismos.'
      return nifOk(nif) ? '' : 'O NIF não é válido. Confirme os algarismos.'
    }
    case 'iban': {
      const iban = text.replace(/\s/g, '').toUpperCase()
      if (!/^PT50\d{21}$/.test(iban)) return 'O IBAN português começa por PT50 e tem 25 caracteres.'
      return ibanOk(iban) ? '' : 'O IBAN não é válido. Confirme os algarismos.'
    }
    default:
      return ''
  }
}

const DEPARTURE = 'partida'
const RETURN = 'regresso'
const CERTIFICATE_START = 'certIni'
const CERTIFICATE_END = 'certFim'

/**
 * What is wrong with each answer, by the question's id; a required files question needs a file.
 * TEMPORARY, for UC04 (Candeias): as in the Engine, the return of «Ajudas de custo» must come after
 * its departure, and its certificate cannot end before it starts, found by their ids, until a form
 * can say that a date comes after another.
 */
export function problems(questions: Question[], typed: Typed, files: AttachedFile[] = []): Record<string, string> {
  const found: Record<string, string> = {}
  for (const q of questions) {
    const problem = takesFiles(q) ? (q.required && !files.some((f) => f.field === q.id) ? missing(q) : '') : problemOf(q, typed)
    if (problem) found[q.id] = problem
  }
  const trip = questions.filter((q) => (q.id === DEPARTURE || q.id === RETURN) && q.type === 'date-time')
  if (trip.length === 2 && !found[DEPARTURE] && !found[RETURN]) {
    const [from, to] = [isoOf(DEPARTURE, typed), isoOf(RETURN, typed)]
    if (from && to && to <= from) found[RETURN] = 'O regresso tem de ser depois da partida.'
  }
  // the certificate of attendance (UC15), found by its ids in the same way
  const certificate = questions.filter((q) => (q.id === CERTIFICATE_START || q.id === CERTIFICATE_END) && q.type === 'date')
  if (certificate.length === 2 && !found[CERTIFICATE_START] && !found[CERTIFICATE_END]) {
    const [start, end] = [dateFromText(typed[CERTIFICATE_START] ?? ''), dateFromText(typed[CERTIFICATE_END] ?? '')]
    if (start && end && end < start) found[CERTIFICATE_END] = 'O fim do certificado tem de ser igual ou depois do início.'
  }
  return found
}

const isoOf = (id: string, typed: Typed) => {
  const day = dateFromText(typed[id] ?? '')
  return day && typed[timeKey(id)] ? `${day}T${typed[timeKey(id)].trim()}` : ''
}

/**
 * The answers as the Engine takes them, from what was typed once it is right: null when left empty.
 * While correcting (UC20), `kept` has the answers of the last version: one nobody edited goes back as
 * it was, with what the form does not show, such as the seconds of a time.
 */
export function answersOf(questions: Question[], typed: Typed, kept: Record<string, unknown> = {}): Record<string, unknown> {
  const answers: Record<string, unknown> = {}
  const before = typedOf(questions, kept)
  for (const q of typedIn(questions)) {
    if (before[q.id] && typed[q.id] === before[q.id] && typed[timeKey(q.id)] === before[timeKey(q.id)]) {
      answers[q.id] = kept[q.id]
      continue
    }
    const text = (typed[q.id] ?? '').trim()
    if (!text) {
      answers[q.id] = null
      continue
    }
    switch (q.type) {
      case 'date':
        answers[q.id] = dateFromText(text)
        break
      case 'date-time':
        answers[q.id] = isoOf(q.id, typed)
        break
      case 'number':
        answers[q.id] = numberOf(text)
        break
      case 'yes-no':
        answers[q.id] = text === 'sim'
        break
      case 'nif':
        answers[q.id] = text.replace(/\s/g, '')
        break
      case 'iban':
        answers[q.id] = text.replace(/\s/g, '').toUpperCase()
        break
      default:
        answers[q.id] = text
    }
  }
  return answers
}

/** The answers the Engine kept, as the requester typed them, to correct a returned request (UC20) */
export function typedOf(questions: Question[], answers: Record<string, unknown>): Typed {
  const typed: Typed = {}
  for (const q of typedIn(questions)) {
    const answer = answers[q.id]
    if (answer === null || answer === undefined || answer === '') continue
    const text = String(answer)
    switch (q.type) {
      case 'date':
        typed[q.id] = dayOf(text)
        break
      case 'date-time':
        typed[q.id] = dayOf(text.slice(0, 10))
        typed[timeKey(q.id)] = text.slice(11, 16)
        break
      case 'number':
        typed[q.id] = text.replace('.', ',')
        break
      case 'yes-no':
        typed[q.id] = answer === true ? 'sim' : 'não'
        break
      case 'nif':
        typed[q.id] = maskNif(text)
        break
      case 'iban':
        typed[q.id] = maskIban(text)
        break
      default:
        typed[q.id] = text
    }
  }
  return typed
}

// aaaa-mm-dd → dd/mm/aaaa
const dayOf = (iso: string) => `${iso.slice(8, 10)}/${iso.slice(5, 7)}/${iso.slice(0, 4)}`

/** The answer as the summary shows it, or «Sem resposta»; a files question, the names of its files */
export function shown(q: Question, typed: Typed, files: AttachedFile[] = []): string {
  if (takesFiles(q)) {
    const names = files.filter((f) => f.field === q.id).map((f) => f.filename)
    return names.length ? names.join(', ') : 'Sem ficheiros'
  }
  const text = (typed[q.id] ?? '').trim()
  if (!text) return 'Sem resposta'
  if (q.type === 'date-time') return `${text} ${(typed[timeKey(q.id)] ?? '').trim()}`.trim()
  if (q.type === 'yes-no') return text === 'sim' ? 'Sim' : 'Não'
  return text
}
