import { describe, expect, it } from 'vitest'
import { shown } from './answers'

describe('an answer as the screen shows it', () => {
  it('writes a date and a date with its time as the prototype does', () => {
    expect(shown('date', '2026-11-08')).toBe('08/11/2026')
    expect(shown('date-time', '2026-11-08T07:30')).toBe('08/11/2026 07:30')
  })

  it('groups the NIF and the IBAN, which the Engine keeps without spaces, as the form does', () => {
    expect(shown('nif', '234567414')).toBe('234 567 414')
    expect(shown('iban', 'PT50003500001234567890163')).toBe('PT50 0035 0000 1234 5678 9016 3')
  })

  it('shows a masked NIF or IBAN as the Engine sends it, with its dots', () => {
    expect(shown('nif', '••• ••• 414')).toBe('••• ••• 414')
    expect(shown('iban', 'PT50 •••• 9016 3')).toBe('PT50 •••• 9016 3')
  })

  it('shows any other answer as it is', () => {
    expect(shown('short-text', 'PT50 0035 0000 1234 5678 9016 3')).toBe('PT50 0035 0000 1234 5678 9016 3')
    expect(shown('short-text', '2026-11-08')).toBe('2026-11-08')
  })

  it('writes a number as Excel does in Portuguese: a decimal comma, no thousands separator', () => {
    expect(shown('number', 3)).toBe('3')
    expect(shown('number', 86.4)).toBe('86,4')
    expect(shown('number', 1234.5)).toBe('1234,5')
  })

  it('says yes or no, and lists several values', () => {
    expect(shown('yes-no', true)).toBe('Sim')
    expect(shown('yes-no', false)).toBe('Não')
    expect(shown('date', ['2026-11-08', '2026-11-09'])).toBe('08/11/2026, 09/11/2026')
  })

  it.each([null, undefined, '', []])('shows «—» for an answer left empty (%s)', (empty) => {
    expect(shown('short-text', empty)).toBe('—')
  })
})
