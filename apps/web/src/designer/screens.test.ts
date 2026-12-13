import { describe, expect, it } from 'vitest'
import type { Draft, Step } from './draft'
import { domId, homeOf, isScreen, kindOf, numberOf, ofForm, ofPath, screenOfField, screenOrder } from './screens'

const step = (id: string, plugin: string): Step => ({
  id,
  plugin: { name: plugin, version: '0.1.0' },
  name: id,
  handledBy: null,
  deadline: null,
  returnReasons: [],
  rejectReasons: [],
  fields: [],
})

const request: Step = { ...step('pedido', 'submission'), fields: [{ id: 'q1', label: 'Material pedido', type: 'short-text', required: true, options: [] }] }
const review: Step = { ...step('a', 'review'), fields: [{ id: 'r1', label: 'Valor a reembolsar', type: 'number', required: true, options: [] }] }
const draft: Draft = { name: 'Ajudas de custo', steps: [request, review, step('f', 'final-validation')] }

describe('the designer screens', () => {
  it('go through the name, who can request, four screens per step, the path, the request form and the review', () => {
    expect(screenOrder(draft)).toEqual(['ident', 'quem', 'pn:a', 'pp:a', 'pm:a', 'pf:a', 'pn:f', 'pp:f', 'pm:f', 'pf:f', 'percurso', 'campos', 'rever'])
  })

  it("open each field of a review step on its own screen, from the step's fields", () => {
    expect(isScreen(draft, 'pf:a')).toBe(true)
    expect(isScreen(draft, 'pq:r1')).toBe(true)
    expect(isScreen(draft, 'pq:q1')).toBe(false)
    expect(isScreen(draft, 'campo:r1')).toBe(false)
  })

  it('know the list each screen of a field goes back to', () => {
    expect(homeOf(draft, 'pq:r1')).toBe('pf:a')
    expect(homeOf(draft, 'campo:q1')).toBe('campos')
    expect(homeOf(draft, 'pm:a')).toBe('pm:a')
  })

  it('open each question on its own screen, from the request form', () => {
    expect(isScreen(draft, 'campo:q1')).toBe(true)
    expect(isScreen(draft, 'campo:gone')).toBe(false)
    expect(isScreen(draft, 'pn:a')).toBe(true)
    expect(isScreen(draft, 'pn:gone')).toBe(false)
  })

  it('are numbered out of five, the steps counting as the path and the questions as the form', () => {
    expect(['ident', 'quem', 'pn:a', 'pm:a', 'pf:a', 'pq:r1', 'percurso', 'campos', 'campo:q1', 'rever'].map((s) => numberOf(kindOf(s).kind))).toEqual([
      1, 2, 3, 3, 3, 3, 3, 4, 4, 5,
    ])
  })

  it('know which screen answers each field of a problem', () => {
    expect(screenOfField(draft, 'name')).toBe('ident')
    expect(screenOfField(draft, 'code')).toBe('ident')
    expect(screenOfField(draft, 'steps[0].handledBy')).toBe('quem')
    expect(screenOfField(draft, 'steps[1].name')).toBe('pn:a')
    expect(screenOfField(draft, 'steps[1].plugin')).toBe('pn:a')
    expect(screenOfField(draft, 'steps[1].deadline')).toBe('pp:a')
    expect(screenOfField(draft, 'steps[2].rejectReasons[0]')).toBe('pm:f')
    expect(screenOfField(draft, 'steps')).toBe('percurso')
    expect(screenOfField(draft, 'steps[9].name')).toBe('percurso')
    expect(screenOfField(draft, 'steps[0].fields')).toBe('campos')
    expect(screenOfField(draft, 'steps[0].fields[0].label')).toBe('campo:q1')
    expect(screenOfField(draft, 'steps[0].fields[3].options')).toBe('campos')
    expect(screenOfField(draft, 'steps[1].fields')).toBe('pf:a')
    expect(screenOfField(draft, 'steps[1].fields[0].label')).toBe('pq:r1')
    expect(screenOfField(draft, 'steps[1].fields[4].options')).toBe('pf:a')
  })

  it('tell the request form screens apart', () => {
    expect(['campos', 'campo:q1', 'percurso', 'rever', 'pf:a', 'pq:r1'].map(ofForm)).toEqual([true, true, false, false, false, false])
  })

  it('tell the path screens apart', () => {
    expect(['pn:a', 'pp:a', 'pm:a', 'pf:a', 'pq:r1', 'percurso', 'ident', 'quem', 'rever'].map(ofPath)).toEqual([
      true,
      true,
      true,
      true,
      true,
      true,
      false,
      false,
      false,
    ])
  })

  it('give each field an element id', () => {
    expect(domId('name')).toBe('f-name')
    expect(domId('steps[1].returnReasons[0]')).toBe('f-steps-1-returnReasons-0')
  })
})
