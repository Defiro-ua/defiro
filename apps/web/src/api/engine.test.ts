import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  approve,
  attachStepFile,
  deleteNote,
  fileField,
  fileUrl,
  keepAnswers,
  listInbox,
  openRequest,
  Refused,
  reject,
  release,
  removeStepFile,
  sendBack,
  saveNote,
  take,
  undoDecision,
} from './engine'

function answer(status: number, body?: unknown) {
  const fetch = vi.fn().mockResolvedValue(new Response(body === undefined ? null : JSON.stringify(body), { status }))
  vi.stubGlobal('fetch', fetch)
  return fetch
}

afterEach(() => {
  vi.unstubAllGlobals()
  document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT'
})

describe('the Engine API', () => {
  it('lists the tasks of the inbox', async () => {
    const items = [{ task: 't1', reference: 'AC-2026-0147', requester: 'Ana Ferreira', step: 'Validação da chefia' }]
    const fetch = answer(200, items)

    await expect(listInbox()).resolves.toEqual(items)
    expect(fetch.mock.calls[0][0]).toBe('/api/engine/inbox')
  })

  it('opens a request by its reference', async () => {
    const fetch = answer(200, { reference: 'AC-2026-0147' })

    await expect(openRequest('AC-2026-0147')).resolves.toEqual({ found: true, request: { reference: 'AC-2026-0147' } })
    expect(fetch.mock.calls[0][0]).toBe('/api/engine/procedures/AC-2026-0147')
  })

  it('has no request for someone who takes no part in it, nor for an unknown reference', async () => {
    answer(403)
    await expect(openRequest('AC-2026-0147')).resolves.toEqual({ found: false, status: 403 })

    answer(404)
    await expect(openRequest('AC-0000')).resolves.toEqual({ found: false, status: 404 })
  })

  it('fails on any other answer', async () => {
    answer(500)
    await expect(openRequest('AC-2026-0147')).rejects.toThrow('answered 500')
    await expect(listInbox()).rejects.toThrow('answered 500')
  })

  it('gives the address of a file', () => {
    expect(fileUrl('AC-2026-0147', 'f1')).toBe('/api/engine/procedures/AC-2026-0147/files/f1')
  })

  it('approves a task, sending the CSRF token as the server asks', async () => {
    document.cookie = 'XSRF-TOKEN=token-1'
    const approved = { task: 't1', reference: 'AC-2026-0147', nextStep: 'Verificação financeira', handledBy: 'Divisão Financeira', nextTask: 't2' }
    const fetch = answer(200, approved)

    await expect(approve('t1')).resolves.toEqual({ done: true, result: approved })
    const [url, init] = fetch.mock.calls[0]
    expect(url).toBe('/api/engine/tasks/t1/approve')
    expect(init).toMatchObject({ method: 'POST' })
    expect(init.headers).toMatchObject({ 'X-XSRF-TOKEN': 'token-1' })
  })

  it('gives the reason when someone else acted first', async () => {
    answer(409, { detail: 'Este pedido já foi tratado por Segunda Chefia, Chefe de Divisão.' })

    await expect(approve('t1')).resolves.toEqual({ done: false, reason: 'Este pedido já foi tratado por Segunda Chefia, Chefe de Divisão.' })
  })

  it('undoes a decision, or gives why it no longer can', async () => {
    const fetch = answer(200, { task: 't1', reference: 'AC-2026-0147', step: 'Validação da chefia' })
    await expect(undoDecision('t1')).resolves.toMatchObject({ done: true })
    expect(fetch.mock.calls[0][0]).toBe('/api/engine/tasks/t1/undo')

    answer(409, { detail: 'Já não é possível desfazer: o pedido já foi tratado no passo «Verificação financeira». Comunique o caso a um superior.' })
    await expect(undoDecision('t1')).resolves.toEqual({
      done: false,
      reason: 'Já não é possível desfazer: o pedido já foi tratado no passo «Verificação financeira». Comunique o caso a um superior.',
    })
  })

  it.each([
    ['return', sendBack],
    ['reject', reject],
  ])('sends the reasons and the message to %s', async (decision, send) => {
    const why = { reasons: ['Preenchido incorretamente'], message: 'Corrija a data de regresso e junte o certificado, por favor.' }
    const fetch = answer(200, { task: 't1', reference: 'AC-2026-0147' })

    await expect(send('t1', why)).resolves.toEqual({ done: true, result: { task: 't1', reference: 'AC-2026-0147' } })
    const [url, init] = fetch.mock.calls[0]
    expect(url).toBe(`/api/engine/tasks/t1/${decision}`)
    expect(init).toMatchObject({ method: 'POST', body: JSON.stringify(why) })

    answer(422)
    await expect(send('t1', why)).rejects.toThrow('answered 422')
  })

  it('takes a task, or gives who took it first', async () => {
    const fetch = answer(200, { task: 't1', reference: 'AC-2026-0147' })
    await expect(take('t1')).resolves.toEqual({ done: true, result: { task: 't1', reference: 'AC-2026-0147' } })
    expect(fetch.mock.calls[0]).toEqual(['/api/engine/tasks/t1/take', expect.objectContaining({ method: 'POST' })])

    answer(409, { detail: 'Em revisão por Segunda Chefia, Chefe de Divisão.' })
    await expect(take('t1')).resolves.toEqual({ done: false, reason: 'Em revisão por Segunda Chefia, Chefe de Divisão.' })
  })

  it('releases a task', async () => {
    const fetch = answer(200, { task: 't1', reference: 'AC-2026-0147' })
    await expect(release('t1')).resolves.toMatchObject({ done: true })
    expect(fetch.mock.calls[0][0]).toBe('/api/engine/tasks/t1/release')
  })

  it('writes a note on a field, and on a file by its key', async () => {
    const note = { field: 'file:f1', label: 'fatura_hotel.pdf', text: 'Falta o certificado de presença com o carimbo da entidade formadora.' }
    const fetch = answer(200, note)

    await expect(saveNote('t1', fileField('f1'), note.text)).resolves.toEqual(note)
    const [url, init] = fetch.mock.calls[0]
    expect(url).toBe('/api/engine/tasks/t1/notes/file%3Af1')
    expect(init).toMatchObject({ method: 'PUT', body: JSON.stringify({ text: note.text }) })
  })

  it('deletes a note', async () => {
    const fetch = answer(204)

    await expect(deleteNote('t1', 'regresso')).resolves.toBeUndefined()
    expect(fetch.mock.calls[0]).toEqual(['/api/engine/tasks/t1/notes/regresso', expect.objectContaining({ method: 'DELETE' })])
  })

  it('gives the text the reviewer is shown when the step before is being changed', async () => {
    const wait = 'Aguarde um momento, Rui Matos, Chefe de Divisão, está a alterar o passo anterior.'
    answer(409, { detail: wait })
    await expect(saveNote('t1', 'regresso', 'x')).rejects.toEqual(new Refused(wait))
    answer(409, { detail: wait })
    await expect(deleteNote('t1', 'regresso')).rejects.toBeInstanceOf(Refused)
  })

  it('fails when a note is refused', async () => {
    answer(422)
    await expect(saveNote('t1', 'regresso', '')).rejects.toThrow('answered 422')
    answer(403)
    await expect(deleteNote('t1', 'regresso')).rejects.toThrow('answered 403')
  })

  it('fails when the server refuses the decision for another reason', async () => {
    answer(403)
    await expect(approve('t1')).rejects.toThrow('answered 403')
  })

  describe("a review step's answers and files (#102)", () => {
    it('approves with the answers, and gives what the Engine refused by question', async () => {
      const fetch = answer(422, { detail: 'Para continuar, corrija os campos assinalados.', fields: { valor: 'Preencha «Valor a reembolsar».' } })

      await expect(approve('t1', {})).resolves.toEqual({
        done: false,
        reason: 'Para continuar, corrija os campos assinalados.',
        fields: { valor: 'Preencha «Valor a reembolsar».' },
      })
      expect(JSON.parse(fetch.mock.calls[0][1].body)).toEqual({ answers: {} })

      // A 422 with no answers refused, as when the workflow has no transition, is a failure
      answer(422, { detail: 'The step has no transition for approved.' })
      await expect(approve('t1')).rejects.toThrow('answered 422')
    })

    it('keeps her draft', async () => {
      const fetch = answer(204)

      await keepAnswers('t1', { valor: 86.4 })
      const [url, init] = fetch.mock.calls[0]
      expect(url).toBe('/api/engine/tasks/t1/answers')
      expect(init).toMatchObject({ method: 'PUT' })
      expect(JSON.parse(init.body)).toEqual({ answers: { valor: 86.4 } })

      answer(500)
      await expect(keepAnswers('t1', {})).rejects.toThrow('answered 500')
    })

    it('attaches a file in a question of the step, or says why not', async () => {
      const file = { id: 'm1', step: 's3', field: 'mapa', filename: 'mapa_calculo.pdf' }
      const pdf = new File(['%PDF-1.7'], 'mapa_calculo.pdf')
      const fetch = answer(201, file)

      await expect(attachStepFile('t1', 'mapa', pdf)).resolves.toEqual({ done: true, file })
      const [url, init] = fetch.mock.calls[0]
      expect(url).toBe('/api/engine/tasks/t1/files')
      expect((init.body as FormData).get('field')).toBe('mapa')

      answer(422, { detail: 'Não foi possível juntar «mapa_calculo.pdf»: não é PDF, JPG nem PNG.' })
      await expect(attachStepFile('t1', 'mapa', pdf)).resolves.toEqual({
        done: false,
        reason: 'Não foi possível juntar «mapa_calculo.pdf»: não é PDF, JPG nem PNG.',
      })

      answer(413, { detail: 'Não foi possível juntar o ficheiro: tem mais de 10 MB.' })
      await expect(attachStepFile('t1', 'mapa', pdf)).resolves.toEqual({ done: false, reason: 'Não foi possível juntar o ficheiro: tem mais de 10 MB.' })

      answer(500)
      await expect(attachStepFile('t1', 'mapa', pdf)).rejects.toThrow('answered 500')
    })

    it('removes a file, and a file already gone is no error', async () => {
      const fetch = answer(204)

      await removeStepFile('t1', 'm1')
      expect(fetch.mock.calls[0][0]).toBe('/api/engine/tasks/t1/files/m1')
      expect(fetch.mock.calls[0][1]).toMatchObject({ method: 'DELETE' })

      answer(404)
      await expect(removeStepFile('t1', 'm1')).resolves.toBeUndefined()

      answer(500)
      await expect(removeStepFile('t1', 'm1')).rejects.toThrow('answered 500')
    })
  })
})
