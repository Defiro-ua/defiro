import { maskIban, maskNif } from '../request/answers'

/** An answer as the Engine keeps it: by the form's question, with a value of the question's type */
export type TypedAnswer = { field: string; type: string; value: unknown }

const iso = /^(\d{4})-(\d{2})-(\d{2})(?:T(\d{2}):(\d{2}))?/

/**
 * A value as the screen shows it: dates and times as dd/mm/aaaa hh:mm (the Engine keeps them as ISO
 * 8601), the NIF and the IBAN grouped as the request form types them (the Engine keeps them without
 * spaces), a number with a decimal comma and no thousands separator, as Excel writes it in
 * Portuguese, several values one after the other, and «—» for an answer left empty.
 */
export function shown(type: string, value: unknown): string {
  if (value === null || value === undefined || value === '') return '—'
  if (Array.isArray(value)) return value.length ? value.map((v) => shown(type, v)).join(', ') : '—'
  if (type === 'yes-no' && typeof value === 'boolean') return value ? 'Sim' : 'Não'
  if (type === 'number' && typeof value === 'number') return String(value).replace('.', ',')
  const text = String(value)
  // Masked by the Engine for who may not see it in full (#109): grouping it would take its dots out
  if ((type === 'nif' || type === 'iban') && text.includes('•')) return text
  if (type === 'nif') return maskNif(text)
  if (type === 'iban') return maskIban(text)
  const parts = (type === 'date' || type === 'date-time') && iso.exec(text)
  if (!parts) return text
  const [, year, month, day, hours, minutes] = parts
  const date = `${day}/${month}/${year}`
  return type === 'date-time' && hours ? `${date} ${hours}:${minutes}` : date
}
