import { describe, expect, it } from 'vitest'
import {
  arranged,
  blocksOf,
  canMove,
  canMoveField,
  canMoveScreen,
  changeDraft,
  fieldProblem,
  initials,
  problemsOf,
  totalDeadline,
  type Draft,
  type Field,
  type Step,
} from './draft'

const submission = { name: 'submission', version: '0.1.0' }
const review = { name: 'review', version: '0.1.0' }
const finalValidation = { name: 'final-validation', version: '0.1.0' }

const question = (id: string, label: string, more: Partial<Field> = {}): Field => ({
  id,
  label,
  type: 'short-text',
  required: true,
  options: [],
  ...more,
})

const material = question('material', 'Material pedido')
const NL = String.fromCharCode(10)

const request: Step = {
  id: 'pedido',
  plugin: submission,
  name: 'Pedido',
  handledBy: 'Todos os trabalhadores',
  deadline: null,
  returnReasons: [],
  rejectReasons: [],
  fields: [material],
}

function reviewStep(id: string, name: string): Step {
  return {
    id,
    plugin: review,
    name,
    handledBy: 'Chefias da unidade do requerente',
    deadline: 5,
    returnReasons: ['Preenchido incorretamente'],
    rejectReasons: ['Pedido não autorizado'],
    fields: [],
  }
}

const draft = (...steps: Step[]): Draft => ({ name: 'Ajudas de custo', steps: [request, ...steps] })
const path = (d: Draft) => d.steps.map((s) => s.name)

describe('changing a draft', () => {
  it('renames the workflow', () => {
    expect(changeDraft(draft(), { t: 'name', v: 'Horas extraordinárias' }).name).toBe('Horas extraordinárias')
  })

  it('adds a review step at the end, with a reason of each kind to start from', () => {
    const changed = changeDraft(draft(), { t: 'addStep', id: 'n2', plugin: review })

    expect(path(changed)).toEqual(['Pedido', 'Revisão'])
    expect(changed.steps[1]).toMatchObject({
      id: 'n2',
      plugin: review,
      handledBy: null,
      deadline: null,
      returnReasons: ['Preenchido incorretamente'],
      rejectReasons: ['Pedido não autorizado'],
      fields: [],
    })
  })

  it('keeps the final validation last, and alone', () => {
    let d = changeDraft(draft(reviewStep('n2', 'Validação da chefia')), { t: 'addStep', id: 'f', plugin: finalValidation })
    d = changeDraft(d, { t: 'addStep', id: 'n3', plugin: review })
    d = changeDraft(d, { t: 'addStep', id: 'f2', plugin: finalValidation })

    expect(path(d)).toEqual(['Pedido', 'Validação da chefia', 'Revisão', 'Validação final'])
  })

  it('moves a review step up or down among the review steps', () => {
    const d = draft(reviewStep('a', 'Validação da chefia'), reviewStep('b', 'Verificação financeira'))

    expect(path(changeDraft(d, { t: 'moveStep', step: 'b', by: -1 }))).toEqual(['Pedido', 'Verificação financeira', 'Validação da chefia'])
    expect(path(changeDraft(d, { t: 'moveStep', step: 'a', by: 1 }))).toEqual(['Pedido', 'Verificação financeira', 'Validação da chefia'])
  })

  it('never moves a step above the request or below the final validation, nor the request itself', () => {
    let d = draft(reviewStep('a', 'Validação da chefia'))
    d = changeDraft(d, { t: 'addStep', id: 'f', plugin: finalValidation })

    expect(path(changeDraft(d, { t: 'moveStep', step: 'a', by: -1 }))).toEqual(path(d))
    expect(path(changeDraft(d, { t: 'moveStep', step: 'a', by: 1 }))).toEqual(path(d))
    expect(path(changeDraft(d, { t: 'moveStep', step: 'pedido', by: 1 }))).toEqual(path(d))
    expect(path(changeDraft(d, { t: 'moveStep', step: 'f', by: -1 }))).toEqual(path(d))
  })

  it('says which moves the path allows, for the buttons to offer only those', () => {
    const d = draft(reviewStep('a', 'Validação da chefia'), reviewStep('b', 'Verificação financeira'))

    expect(canMove(d.steps, 'a', -1)).toBe(false)
    expect(canMove(d.steps, 'a', 1)).toBe(true)
    expect(canMove(d.steps, 'b', -1)).toBe(true)
    expect(canMove(d.steps, 'b', 1)).toBe(false)
  })

  it('removes a step, but never the request', () => {
    const d = draft(reviewStep('a', 'Validação da chefia'), reviewStep('b', 'Verificação financeira'))

    expect(path(changeDraft(d, { t: 'removeStep', step: 'b' }))).toEqual(['Pedido', 'Validação da chefia'])
    expect(path(changeDraft(d, { t: 'removeStep', step: 'pedido' }))).toEqual(path(d))
  })

  it('changes the name and who handles a step', () => {
    let d = changeDraft(draft(reviewStep('a', 'Validação da chefia')), { t: 'step', step: 'a', k: 'name', v: 'Validação' })
    d = changeDraft(d, { t: 'step', step: 'a', k: 'handledBy', v: 'Divisão Financeira' })

    expect(d.steps[1]).toMatchObject({ name: 'Validação', handledBy: 'Divisão Financeira' })
  })

  it('only converts a whole string of digits into a deadline', () => {
    const d = draft(reviewStep('a', 'Validação da chefia'))

    expect(changeDraft(d, { t: 'deadline', step: 'a', v: '12' }).steps[1].deadline).toBe(12)
    expect(changeDraft(d, { t: 'deadline', step: 'a', v: ' 5 ' }).steps[1].deadline).toBe(5)
    expect(changeDraft(d, { t: 'deadline', step: 'a', v: '1 2' }).steps[1].deadline).toBeNull()
    expect(changeDraft(d, { t: 'deadline', step: 'a', v: '1a2' }).steps[1].deadline).toBeNull()
    expect(changeDraft(d, { t: 'deadline', step: 'a', v: '' }).steps[1].deadline).toBeNull()
  })

  it('adds, renames and removes the reasons of each list on their own', () => {
    let d = draft(reviewStep('a', 'Validação da chefia'))
    d = changeDraft(d, { t: 'addReason', step: 'a', list: 'rejectReasons' })
    d = changeDraft(d, { t: 'renameReason', step: 'a', list: 'rejectReasons', index: 1, v: 'Fora de prazo' })
    d = changeDraft(d, { t: 'removeReason', step: 'a', list: 'returnReasons', index: 0 })

    expect(d.steps[1].returnReasons).toEqual([])
    expect(d.steps[1].rejectReasons).toEqual(['Pedido não autorizado', 'Fora de prazo'])
  })
})

describe('the problems of a draft', () => {
  it('has none when every answer is there', () => {
    expect(problemsOf(draft(reviewStep('a', 'Validação da chefia')))).toEqual([])
  })

  it('names the workflow, as the server does', () => {
    expect(problemsOf({ ...draft(reviewStep('a', 'Validação da chefia')), name: '  ' })).toEqual([{ field: 'name', message: 'Dê um nome ao workflow.' }])
  })

  it('asks for who can make the request', () => {
    const d = draft(reviewStep('a', 'Validação da chefia'))
    expect(problemsOf(changeDraft(d, { t: 'step', step: 'pedido', k: 'handledBy', v: '' }))).toEqual([
      { field: 'steps[0].handledBy', message: 'Passo 1 («Pedido»): escolha quem trata.' },
    ])
  })

  it('asks a step for its name, who handles it and its deadline', () => {
    const step = { ...reviewStep('a', ''), handledBy: null, deadline: null }

    expect(problemsOf(draft(step))).toEqual([
      { field: 'steps[1].name', message: 'Passo 2: falta o nome.' },
      { field: 'steps[1].handledBy', message: 'Passo 2: escolha quem trata.' },
      { field: 'steps[1].deadline', message: 'Passo 2: indique o prazo legal, de 1 a 90 dias úteis.' },
    ])
  })

  it('takes a deadline from 1 to 90 working days', () => {
    const at = (deadline: number) => problemsOf(draft({ ...reviewStep('a', 'Validação da chefia'), deadline }))

    expect(at(1)).toEqual([])
    expect(at(90)).toEqual([])
    expect(at(91)).toEqual([{ field: 'steps[1].deadline', message: 'Passo 2 («Validação da chefia»): o prazo legal tem de ser de 1 a 90 dias úteis.' }])
    expect(at(0)).toHaveLength(1)
  })

  it('asks for at least one reason, and a name for each, counted in its own list', () => {
    const none = { ...reviewStep('a', 'Validação da chefia'), returnReasons: [], rejectReasons: [] }
    const unnamed = { ...reviewStep('a', 'Validação da chefia'), returnReasons: [''], rejectReasons: ['Pedido não autorizado', ' '] }

    expect(problemsOf(draft(none))).toEqual([
      { field: 'steps[1].reasons', message: 'Passo 2 («Validação da chefia»): acrescente pelo menos um motivo para devolver ou rejeitar.' },
    ])
    expect(problemsOf(draft(unnamed))).toEqual([
      { field: 'steps[1].returnReasons[0]', message: 'Passo 2 («Validação da chefia»): dê um nome ao motivo de devolução 1.' },
      { field: 'steps[1].rejectReasons[1]', message: 'Passo 2 («Validação da chefia»): dê um nome ao motivo de rejeição 2.' },
    ])
  })
})

const asking = (...fields: Field[]): Draft => {
  const d = draft(reviewStep('a', 'Validação da chefia'))
  return { ...d, steps: [{ ...request, fields }, ...d.steps.slice(1)] }
}
const labels = (d: Draft) => d.steps[0].fields.map((f) => f.label)

describe('the questions of the request form', () => {
  it('adds a question at the end: a short text, optional, to be named on its own screen', () => {
    const d = changeDraft(asking(material), { t: 'addField', id: 'q2' })

    expect(d.steps[0].fields).toEqual([material, { id: 'q2', label: '', type: 'short-text', required: false, options: [] }])
  })

  it('changes the label, the answer type and whether it is mandatory', () => {
    let d = changeDraft(asking(material), { t: 'field', field: 'material', patch: { label: 'Transporte' } })
    d = changeDraft(d, { t: 'field', field: 'material', patch: { type: 'single-choice', required: false } })

    expect(d.steps[0].fields[0]).toEqual({ ...material, label: 'Transporte', type: 'single-choice', required: false })
  })

  it('takes the options of a single choice one per line, keeping the line being written', () => {
    const d = changeDraft(asking(question('t', 'Transporte', { type: 'single-choice' })), { t: 'options', field: 't', v: 'Carro' + NL + 'Comboio' + NL })

    expect(d.steps[0].fields[0].options).toEqual(['Carro', 'Comboio', ''])
  })

  it('moves a question up or down, and says which moves the form allows', () => {
    const d = asking(question('a', 'Local da deslocação'), question('b', 'Transporte'))

    expect(labels(changeDraft(d, { t: 'moveField', field: 'b', by: -1 }))).toEqual(['Transporte', 'Local da deslocação'])
    expect(labels(changeDraft(d, { t: 'moveField', field: 'a', by: -1 }))).toEqual(labels(d))
    expect(labels(changeDraft(d, { t: 'moveField', field: 'b', by: 1 }))).toEqual(labels(d))
    expect([canMoveField(d, 'a', -1), canMoveField(d, 'a', 1), canMoveField(d, 'b', -1), canMoveField(d, 'b', 1)]).toEqual([false, true, true, false])
  })

  it('removes a question', () => {
    const d = asking(question('a', 'Local da deslocação'), question('b', 'Transporte'))

    expect(labels(changeDraft(d, { t: 'removeField', field: 'a' }))).toEqual(['Transporte'])
  })

  it('asks the requester at least one question, as the server does', () => {
    expect(problemsOf(asking())).toEqual([
      {
        field: 'steps[0].fields',
        message: 'Formulário do pedido: ainda não tem perguntas para quem faz o pedido… crie pelo menos uma pergunta, por exemplo «Material pedido»',
      },
    ])
  })

  it('asks each question for a label and a single choice for two options, as the server does', () => {
    const d = asking(material, question('q2', ' '), question('q3', 'Transporte', { type: 'single-choice', options: ['Carro', ' '] }))

    expect(problemsOf(d)).toEqual([
      { field: 'steps[0].fields[1].label', message: 'Formulário do pedido, campo 2: falta o rótulo.' },
      { field: 'steps[0].fields[2].options', message: 'Formulário do pedido, campo 3 («Transporte»): faltam opções de resposta (pelo menos duas).' },
    ])
    expect(problemsOf(asking(question('q3', 'Transporte', { type: 'single-choice', options: ['Carro', 'Comboio'] })))).toEqual([])
  })

  it('says in a few words what is wrong with a question, for the list of questions', () => {
    expect(fieldProblem(question('q', ''))).toBe('Falta o rótulo')
    expect(fieldProblem(question('q', 'Transporte', { type: 'single-choice', options: ['Carro'] }))).toBe('Faltam opções de resposta (pelo menos duas)')
    expect(fieldProblem(question('q', 'Transporte', { type: 'single-choice', options: ['Carro', 'Comboio'] }))).toBe('')
    expect(fieldProblem(material)).toBe('')
  })
})

const amount = question('amount', 'Valor a reembolsar', { type: 'number' })
const financial = (...fields: Field[]): Draft => draft(reviewStep('a', 'Validação da chefia'), { ...reviewStep('f', 'Verificação financeira'), fields })
const reviewLabels = (d: Draft) => d.steps[2].fields.map((f) => f.label)

describe('the fields of a review step (#92)', () => {
  it('adds a field to the step it is given, and not to the request form', () => {
    const d = changeDraft(financial(), { t: 'addField', id: 'r1', step: 'f' })

    expect(d.steps[2].fields).toEqual([{ id: 'r1', label: '', type: 'short-text', required: false, options: [] }])
    expect(d.steps[0].fields).toEqual([material])
    expect(d.steps[1].fields).toEqual([])
  })

  it('changes, moves and removes a field in the step that has it', () => {
    let d = financial(amount, question('r2', 'Parecer'))
    d = changeDraft(d, { t: 'field', field: 'amount', patch: { required: false } })
    d = changeDraft(d, { t: 'options', field: 'r2', v: 'Favorável' })

    expect(d.steps[2].fields).toEqual([{ ...amount, required: false }, question('r2', 'Parecer', { options: ['Favorável'] })])
    expect(reviewLabels(changeDraft(d, { t: 'moveField', field: 'r2', by: -1 }))).toEqual(['Parecer', 'Valor a reembolsar'])
    expect([canMoveField(d, 'amount', -1), canMoveField(d, 'amount', 1), canMoveField(d, 'r2', 1)]).toEqual([false, true, false])
    expect(reviewLabels(changeDraft(d, { t: 'removeField', field: 'amount' }))).toEqual(['Parecer'])
    expect(changeDraft(d, { t: 'removeField', field: 'amount' }).steps[0].fields).toEqual([material])
  })

  it('needs no field', () => {
    expect(problemsOf(financial())).toEqual([])
    expect(problemsOf(financial(amount))).toEqual([])
  })

  it('asks each field for a label and a single choice for two options, naming the step, as the server does', () => {
    const d = financial(amount, question('r2', ' '), question('r3', 'Parecer', { type: 'single-choice', options: ['Favorável'] }))

    expect(problemsOf(d)).toEqual([
      { field: 'steps[2].fields[1].label', message: 'Passo 3 («Verificação financeira»), campo 2: falta o rótulo.' },
      { field: 'steps[2].fields[2].options', message: 'Passo 3 («Verificação financeira»), campo 3 («Parecer»): faltam opções de resposta (pelo menos duas).' },
    ])
  })
})

const on = (screen: string | null, id: string, more: Partial<Field> = {}) => question(id, id, { screen, ...more })
const ids = (d: Draft) => d.steps[0].fields.map((f) => f.id)
const dados = [on('Dados', 'nif', { type: 'nif' }), on('Dados', 'iban', { type: 'iban' })]
const datas = [on('Datas', 'partida', { type: 'date-time' })]

describe('the screens of the request form (#95)', () => {
  it('keeps the questions of each screen together, screens in the order they first appear, as the server does', () => {
    expect(arranged([on('Dados', 'nif'), on('Datas', 'partida'), on('Dados', 'iban')]).map((f) => f.id)).toEqual(['nif', 'iban', 'partida'])
    expect(arranged([on(null, 'a'), on('X', 'b'), on(null, 'c'), on('X', 'd')]).map((f) => f.id)).toEqual(['a', 'b', 'd', 'c'])
  })

  it('groups the questions in blocks: one per screen, and one for each question with no screen', () => {
    const blocks = blocksOf([...dados, ...datas, on(null, 'outros')])

    expect(blocks.map((b) => [b.screen, b.fields.map((f) => f.id)])).toEqual([
      ['Dados', ['nif', 'iban']],
      ['Datas', ['partida']],
      [null, ['outros']],
    ])
  })

  it('adds a question to the last screen', () => {
    expect(changeDraft(asking(...dados, ...datas), { t: 'addField', id: 'q' }).steps[0].fields.at(-1)).toMatchObject({ id: 'q', screen: 'Datas' })
  })

  it('moves a question to another screen, at its end', () => {
    const d = changeDraft(asking(...dados, ...datas), { t: 'screen', field: 'partida', v: 'Dados' })

    expect(ids(d)).toEqual(['nif', 'iban', 'partida'])
    expect(d.steps[0].fields[2].screen).toBe('Dados')
  })

  it('gives a question a screen of its own, next to the one it leaves', () => {
    const d = changeDraft(asking(...dados, ...datas), { t: 'screen', field: 'nif', v: 'Contribuinte' })

    expect(blocksOf(d.steps[0].fields).map((b) => b.screen)).toEqual(['Dados', 'Contribuinte', 'Datas'])
  })

  it('keeps a title as it is typed, the same screen as without the spaces at its ends', () => {
    const d = changeDraft(asking(...dados, ...datas), { t: 'screen', field: 'partida', v: 'Dados ' })

    expect(d.steps[0].fields[2].screen).toBe('Dados ')
    expect(blocksOf(d.steps[0].fields).map((b) => b.screen)).toEqual(['Dados'])
    expect(changeDraft(d, { t: 'screen', field: 'partida', v: '  ' }).steps[0].fields[2].screen).toBeNull()
  })

  it('renames a screen, which joins another of the same title', () => {
    expect(
      blocksOf(changeDraft(asking(...dados, ...datas), { t: 'renameScreen', from: 'Datas', to: ' Datas da deslocação ' }).steps[0].fields).map((b) => b.screen),
    ).toEqual(['Dados', 'Datas da deslocação'])
    expect(ids(changeDraft(asking(...dados, ...datas), { t: 'renameScreen', from: 'Datas', to: 'Dados' }))).toEqual(['nif', 'iban', 'partida'])
    expect(changeDraft(asking(...dados), { t: 'renameScreen', from: 'Dados', to: ' ' }).steps[0].fields[0].screen).toBe('Dados')
  })

  it('moves a screen up or down with its questions, and says which moves the form allows', () => {
    const d = asking(...dados, ...datas)

    expect(ids(changeDraft(d, { t: 'moveScreen', screen: 'Datas', by: -1 }))).toEqual(['partida', 'nif', 'iban'])
    expect(ids(changeDraft(d, { t: 'moveScreen', screen: 'Datas', by: 1 }))).toEqual(ids(d))
    expect([canMoveScreen(d.steps[0].fields, 'Dados', -1), canMoveScreen(d.steps[0].fields, 'Dados', 1)]).toEqual([false, true])
  })

  it('moves a question only inside its screen, and a question with no screen as a screen of its own', () => {
    const d = asking(...dados, ...datas, on(null, 'outros'))

    expect(canMoveField(d, 'iban', -1)).toBe(true)
    expect(canMoveField(d, 'iban', 1)).toBe(false)
    expect(canMoveField(d, 'partida', -1)).toBe(false)
    expect(ids(changeDraft(d, { t: 'moveField', field: 'outros', by: -1 }))).toEqual(['nif', 'iban', 'outros', 'partida'])
  })
})

describe('a period (#95)', () => {
  const period = () => changeDraft(asking(...dados), { t: 'addPeriod', start: 's', end: 'e' })

  it('adds two dates on the last screen, the end not before the start', () => {
    expect(period().steps[0].fields.slice(2)).toEqual([
      { id: 's', label: 'Início', type: 'date', required: true, options: [], screen: 'Dados', after: null },
      { id: 'e', label: 'Fim', type: 'date', required: true, options: [], screen: 'Dados', after: 's' },
    ])
  })

  it('goes on a screen «Período» when the last question has none', () => {
    expect(
      changeDraft(asking(material), { t: 'addPeriod', start: 's', end: 'e' })
        .steps[0].fields.slice(1)
        .map((f) => f.screen),
    ).toEqual(['Período', 'Período'])
  })

  it('changes the type and the screen of both dates together', () => {
    let d = changeDraft(period(), { t: 'field', field: 'e', patch: { type: 'date-time' } })
    d = changeDraft(d, { t: 'screen', field: 's', v: 'Datas' })

    expect(d.steps[0].fields.slice(2).map((f) => [f.id, f.type, f.screen])).toEqual([
      ['s', 'date-time', 'Datas'],
      ['e', 'date-time', 'Datas'],
    ])
  })

  it('goes when either date is removed', () => {
    expect(ids(changeDraft(period(), { t: 'removeField', field: 's' }))).toEqual(['nif', 'iban'])
    expect(ids(changeDraft(period(), { t: 'removeField', field: 'e' }))).toEqual(['nif', 'iban'])
  })

  it('must start on an earlier date of the same type on the same screen, as the server does', () => {
    const bad = asking(on('Ida', 'partida', { type: 'date' }), on('Volta', 'regresso', { type: 'date', after: 'partida' }))
    const message = 'Formulário do pedido, campo 2 («regresso»): o período tem de começar numa data do mesmo tipo, antes deste campo e no mesmo ecrã.'

    expect(problemsOf(bad)).toEqual([{ field: 'steps[0].fields[1].after', message }])
    expect(problemsOf(period())).toEqual([])
    expect(fieldProblem(bad.steps[0].fields[1], bad.steps[0].fields)).toBe('O período não está certo')
    expect(fieldProblem(period().steps[0].fields[3], period().steps[0].fields)).toBe('')
  })
})

describe('the code of the workflow (#95)', () => {
  it('is the initials of the name, as the server makes them', () => {
    expect(initials('Ajudas de custo')).toBe('AC')
    expect(initials('Pedido de material de escritório')).toBe('PME')
    expect(initials('Apoio à formação e ao desenvolvimento profissional')).toBe('AFDP')
    expect(initials('Férias')).toBe('FE')
    expect(initials('2026 Ajudas')).toBe('AJ')
    expect(initials('')).toBe('')
  })

  it('follows the name until it is changed, in capitals', () => {
    let d = changeDraft({ name: '', code: '', steps: [request] }, { t: 'name', v: 'Ajudas de custo' })
    expect(d.code).toBe('AC')
    d = changeDraft(d, { t: 'code', v: 'ajc' })
    expect(d.code).toBe('AJC')
    expect(changeDraft(d, { t: 'name', v: 'Horas extraordinárias' }).code).toBe('AJC')
  })

  it('is 2 to 4 capital letters, as the server checks', () => {
    const coded = (code: string) => ({ ...draft(reviewStep('a', 'Validação da chefia')), code })

    expect(problemsOf(coded('AC'))).toEqual([])
    expect(problemsOf(coded('A1'))).toEqual([{ field: 'code', message: 'O código do workflow tem de ter de 2 a 4 letras maiúsculas, por exemplo AC.' }])
    expect(problemsOf(coded(''))).toEqual([{ field: 'code', message: 'Dê um código ao workflow, de 2 a 4 letras maiúsculas.' }])
    expect(problemsOf({ ...coded(''), name: '' }).map((p) => p.field)).toEqual(['name'])
  })
})

describe('the steps that see the NIF and the IBAN in full (pending alterations §2.3)', () => {
  it('adds a step that sees them masked, until it is marked', () => {
    const d = changeDraft(draft(), { t: 'addStep', id: 'n', plugin: review })

    expect(d.steps[1].seesProtectedFields).toBe(false)
    expect(changeDraft(d, { t: 'seesProtectedFields', step: 'n', v: true }).steps[1].seesProtectedFields).toBe(true)
  })

  it('never marks the request, as the requester always sees their own, as the server says', () => {
    const marked = {
      ...draft(reviewStep('a', 'Validação da chefia')),
      steps: [{ ...request, seesProtectedFields: true }, reviewStep('a', 'Validação da chefia')],
    }

    expect(problemsOf(marked)).toEqual([
      {
        field: 'steps[0].seesProtectedFields',
        message: 'Passo 1 («Pedido»): quem faz o pedido vê sempre o NIF e o IBAN por inteiro, por isso só se marca um passo que trata o pedido.',
      },
    ])
    expect(problemsOf(draft({ ...reviewStep('a', 'Verificação financeira'), seesProtectedFields: true }))).toEqual([])
  })
})

describe('the total deadline', () => {
  it('ignores a deadline on the request in an old draft, like «Novo pedido»', () => {
    const old = draft(reviewStep('a', 'Validação da chefia'))
    old.steps[0] = { ...old.steps[0], deadline: 7 }

    expect(totalDeadline(old)).toBe(5)
  })

  it('adds the deadlines of every step', () => {
    expect(totalDeadline(draft(reviewStep('a', 'A'), { ...reviewStep('b', 'B'), deadline: 10 }, { ...reviewStep('c', 'C'), deadline: null }))).toBe(15)
  })
})
