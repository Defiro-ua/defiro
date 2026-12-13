import { describe, expect, it } from 'vitest'
import type { Question } from '../api/newRequests'
import { partsOf } from './screens'

const q = (id: string, screen: string | null = null, label = id): Question => ({ id, label, type: 'short-text', required: true, options: [], screen })

describe('the screens of the form (#95)', () => {
  it('puts the questions with the same title together, in their order', () => {
    const parts = partsOf([q('nif', 'Os seus dados'), q('iban', 'Os seus dados'), q('destino', 'Deslocação')])

    expect(parts.map((p) => [p.title, p.questions.map((x) => x.id), p.single])).toEqual([
      ['Os seus dados', ['nif', 'iban'], false],
      ['Deslocação', ['destino'], false],
    ])
  })

  it('gives a question with no screen one of its own, titled by its label', () => {
    const parts = partsOf([q('a', null, 'Motivo'), q('b', null, 'Destino')])

    expect(parts.map((p) => [p.title, p.single])).toEqual([
      ['Motivo', true],
      ['Destino', true],
    ])
  })

  it('does not repeat the title of a screen over its only question', () => {
    expect(partsOf([q('outros', 'Outros documentos', 'Outros documentos')])[0].single).toBe(true)
  })

  it('knows whether its first questions go with the profile: only those of a screen with a title', () => {
    expect(partsOf([q('nif', 'Os seus dados')])[0].titled).toBe(true)
    expect(partsOf([q('motivo')])[0].titled).toBe(false)
  })
})
