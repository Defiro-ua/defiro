import { describe, expect, it } from 'vitest'
import type { TypedAnswer } from './answers'
import { datesMessage } from './certificateDates'

const trip = { partida: '2026-11-08T07:30', regresso: '2026-11-10T19:40' }
const certificate = { certIni: '2026-11-08', certFim: '2026-11-09' }
const answers = (values: Record<string, string>): TypedAnswer[] =>
  Object.entries(values).map(([field, value]) => ({ field, type: field.startsWith('cert') ? 'date' : 'date-time', value }))

describe('the dates that do not match', () => {
  it('says the dates of the certificate and of the trip', () => {
    expect(datesMessage(answers({ ...trip, ...certificate }))).toBe(
      'O certificado indica 08/11/2026 a 09/11/2026 e a deslocação foi de 08/11/2026 a 10/11/2026. Junte o certificado correto ou corrija as datas da deslocação.',
    )
  })

  it('takes a certificate with no end as ending on the day it starts', () => {
    expect(datesMessage(answers({ ...trip, certIni: '2026-11-08' }))).toMatch(/^O certificado indica 08\/11\/2026 a 08\/11\/2026 e /)
  })

  it('notices when only the start differs', () => {
    expect(datesMessage(answers({ ...trip, certIni: '2026-11-09', certFim: '2026-11-10' }))).not.toBe('')
  })

  it('says nothing when they match', () => {
    expect(datesMessage(answers({ ...trip, certIni: '2026-11-08', certFim: '2026-11-10' }))).toBe('')
  })

  it.each(['partida', 'regresso', 'certIni'])('says nothing without «%s», or with no date in it', (field) => {
    const all: Record<string, string> = { ...trip, ...certificate }
    expect(datesMessage(answers({ ...all, [field]: '—' }))).toBe('')
    delete all[field]
    expect(datesMessage(answers(all))).toBe('')
  })
})
