import { describe, expect, it } from 'vitest'
import { suggestedMessage } from './suggestions'

const answers = [
  { label: 'Partida', value: '08/11/2026 07:30' },
  { label: 'Regresso', value: '10/11/2026 19:40' },
  { label: 'Datas do certificado', value: '08/11/2026 a 09/11/2026' },
]

describe('the message a reason suggests', () => {
  it('has the dates, for the reason about them', () => {
    expect(suggestedMessage('Datas do certificado não coincidem', answers)).toMatch(/^O certificado indica 08\/11\/2026 a 09\/11\/2026/)
  })

  it('is empty for any other reason', () => {
    expect(suggestedMessage('Preenchido incorretamente', answers)).toBe('')
  })
})
