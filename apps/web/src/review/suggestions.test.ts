import { describe, expect, it } from 'vitest'
import { suggestedMessage } from './suggestions'

const answers = [
  { field: 'partida', type: 'date-time', value: '2026-11-08T07:30' },
  { field: 'regresso', type: 'date-time', value: '2026-11-10T19:40' },
  { field: 'certIni', type: 'date', value: '2026-11-08' },
  { field: 'certFim', type: 'date', value: '2026-11-09' },
]

describe('the message a reason suggests', () => {
  it('has the dates, for the reason about them', () => {
    expect(suggestedMessage('Datas do certificado não coincidem', answers)).toMatch(/^O certificado indica 08\/11\/2026 a 09\/11\/2026/)
  })

  it('is empty for any other reason', () => {
    expect(suggestedMessage('Preenchido incorretamente', answers)).toBe('')
  })
})
