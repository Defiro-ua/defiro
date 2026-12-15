import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  approve,
  attachStepFile,
  close,
  deleteNote,
  fetchDocument,
  fileField,
  fileUrl,
  keepAnswers,
  listInbox,
  listMyRequests,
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

  it('lists my requests', async () => {
    const requests = [
      { reference: 'AC-2026-0098', workflow: 'Ajudas de custo', status: 'closed', currentStep: null, closedAt: '2026-10-17T15:30:00+01:00', hasDocument: true },
    ]
    const fetch = answer(200, requests)

    await expect(listMyRequests()).resolves.toEqual(requests)
    expect(fetch.mock.calls[0][0]).toBe('/api/engine/my-requests')
  })

  it('fetches the document of a request with the name the server gives it', async () => {
    const fetch = vi.fn().mockResolvedValue(
      new Response('%PDF-1.4', {
        status: 200,
        headers: { 'Content-Type': 'application/pdf', 'Content-Disposition': 'inline; filename="ordem_reembolso_AC-2026-0098.pdf"' },
      }),
    )
    vi.stubGlobal('fetch', fetch)

    const document = await fetchDocument('AC-2026-0098')

    expect(fetch.mock.calls[0][0]).toBe('/api/engine/procedures/AC-2026-0098/document')
    expect(document.filename).toBe('ordem_reembolso_AC-2026-0098.pdf')
    expect(document.blob.type).toBe('application/pdf')
  })

  it('names the document after the request when the server gives no name', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('%PDF-1.4', { status: 200 })))

    await expect(fetchDocument('AC-2026-0098')).resolves.toMatchObject({ filename: 'ordem_reembolso_AC-2026-0098.pdf' })
  })

  it('has no document for someone who takes no part in the request', async () => {
    answer(403)
    await expect(fetchDocument('AC-2026-0098')).rejects.toThrow('answered 403')
  })

  describe('closing the procedure', () => {
    const closed = {
      task: 't1',
      reference: 'AC-2026-0147',
      filename: 'ordem_reembolso_AC-2026-0147.pdf',
      requesterName: 'Pedro Sousa',
      requesterJobTitle: 'Técnico Superior',
    }

    it('posts whether the dates were accepted, and gives what was closed', async () => {
      document.cookie = 'XSRF-TOKEN=token-1'
      const fetch = answer(200, closed)

      await expect(close('t1', true)).resolves.toEqual({ done: true, result: closed })
      const [url, init] = fetch.mock.calls[0]
      expect(url).toBe('/api/engine/tasks/t1/close')
      expect(init).toMatchObject({ method: 'POST' })
      expect(JSON.parse(init.body)).toEqual({ datesAccepted: true })
    })

    it('gives the reason when someone else was first', async () => {
      answer(409, { detail: 'Este pedido já foi tratado por Segunda Chefia, Chefe de Divisão.' })

      await expect(close('t1', true)).resolves.toEqual({ done: false, reason: 'Este pedido já foi tratado por Segunda Chefia, Chefe de Divisão.' })
    })

    it('tells apart the dates not being accepted', async () => {
      answer(422, { detail: 'Para fechar, confirme as datas ou devolva o pedido.' })

      await expect(close('t1', false)).resolves.toEqual({ done: false, invalid: 'Para fechar, confirme as datas ou devolva o pedido.' })
    })

    it('tells apart the server failing to close', async () => {
      answer(503, { detail: 'Não foi possível fechar o pedido. Tente outra vez daqui a pouco.' })
      await expect(close('t1', true)).resolves.toEqual({ done: false, failed: true })
    })

    it('tells apart the server not answering', async () => {
      vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))
      await expect(close('t1', true)).resolves.toEqual({ done: false, failed: true })
    })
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
