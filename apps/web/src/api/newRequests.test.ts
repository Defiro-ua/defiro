import { afterEach, describe, expect, it, vi } from 'vitest'
import { attachFile, listStartable, openForm, removeFile, startRequest, submitRequest } from './newRequests'

function answer(status: number, body?: unknown) {
  const fetch = vi.fn().mockResolvedValue(new Response(body === undefined ? null : JSON.stringify(body), { status }))
  vi.stubGlobal('fetch', fetch)
  return fetch
}

afterEach(() => {
  vi.unstubAllGlobals()
  document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT'
})

describe('the API of a new request', () => {
  it('lists the workflows the person may start', async () => {
    const list = [{ workflow: 'w1', name: 'Ajudas de custo', path: ['Pedido', 'Validação da chefia'], days: 5 }]
    const fetch = answer(200, list)

    await expect(listStartable()).resolves.toEqual(list)
    expect(fetch.mock.calls[0][0]).toBe('/api/engine/workflows')
  })

  it('starts a request, sending the CSRF token as the server asks', async () => {
    document.cookie = 'XSRF-TOKEN=token-1'
    const fetch = answer(201, { reference: 'AC-2026-0147', requester: { name: 'Ana Ferreira' } })

    await expect(startRequest('w1')).resolves.toEqual({ started: true, reference: 'AC-2026-0147' })
    const [url, init] = fetch.mock.calls[0]
    expect(url).toBe('/api/engine/procedures')
    expect(init).toMatchObject({ method: 'POST', body: JSON.stringify({ workflow: 'w1' }) })
    expect(init.headers).toMatchObject({ 'X-XSRF-TOKEN': 'token-1' })
  })

  it('does not start a request the person may not make, nor one of a workflow that is gone', async () => {
    answer(403)
    await expect(startRequest('w1')).resolves.toEqual({ started: false, status: 403 })

    answer(404)
    await expect(startRequest('w1')).resolves.toEqual({ started: false, status: 404 })
  })

  it('opens the form of a started request', async () => {
    const form = { reference: 'AC-2026-0147', workflow: 'Ajudas de custo', requester: { name: 'Ana Ferreira' }, fields: [] }
    const fetch = answer(200, form)

    await expect(openForm('AC-2026-0147')).resolves.toEqual(form)
    expect(fetch.mock.calls[0][0]).toBe('/api/engine/procedures/AC-2026-0147/form')
  })

  it('has no form once the request is submitted', async () => {
    answer(404)
    await expect(openForm('AC-2026-0147')).resolves.toBeNull()
  })

  it('submits the answers', async () => {
    const submitted = { reference: 'AC-2026-0147', step: 'Validação da chefia', handledBy: 'Chefias da unidade do requerente' }
    const fetch = answer(200, submitted)

    await expect(submitRequest('AC-2026-0147', { destino: 'Lisboa' })).resolves.toEqual({ done: true, result: submitted })
    const [url, init] = fetch.mock.calls[0]
    expect(url).toBe('/api/engine/procedures/AC-2026-0147/submission')
    expect(init).toMatchObject({ method: 'POST', body: JSON.stringify({ answers: { destino: 'Lisboa' } }) })
  })

  it('gives what to correct, field by field', async () => {
    answer(422, { detail: 'Para continuar, corrija os campos assinalados.', fields: { partida: 'Indique a data e a hora de partida.' } })

    await expect(submitRequest('AC-2026-0147', {})).resolves.toEqual({
      done: false,
      fields: { partida: 'Indique a data e a hora de partida.' },
      reason: 'Para continuar, corrija os campos assinalados.',
    })
  })

  it('gives the reason it was not submitted, such as nobody to review it', async () => {
    answer(409, { detail: 'Não é possível passar ao passo «Validação da chefia»: ninguém o pode tratar.' })

    await expect(submitRequest('AC-2026-0147', {})).resolves.toEqual({
      done: false,
      fields: {},
      reason: 'Não é possível passar ao passo «Validação da chefia»: ninguém o pode tratar.',
    })
  })

  it('fails on any other answer', async () => {
    answer(500)
    await expect(listStartable()).rejects.toThrow('answered 500')
    await expect(startRequest('w1')).rejects.toThrow('answered 500')
    await expect(openForm('AC-2026-0147')).rejects.toThrow('answered 500')
    await expect(submitRequest('AC-2026-0147', {})).rejects.toThrow('answered 500')
  })

  it('attaches a file in its question, as a multipart form with the CSRF token', async () => {
    document.cookie = 'XSRF-TOKEN=token-1'
    const attached = { id: 'f1', field: 'certificado', filename: 'certificado.pdf', size: 8 }
    const fetch = answer(201, attached)
    const file = new File(['%PDF-1.7'], 'certificado.pdf', { type: 'application/pdf' })

    await expect(attachFile('AC-2026-0147', 'certificado', file)).resolves.toEqual({ done: true, file: attached })
    const [url, init] = fetch.mock.calls[0]
    expect(url).toBe('/api/engine/procedures/AC-2026-0147/files')
    expect(init.headers).toMatchObject({ 'X-XSRF-TOKEN': 'token-1' })
    expect(init.headers).not.toHaveProperty('Content-Type')
    expect((init.body as FormData).get('field')).toBe('certificado')
    expect((init.body as FormData).get('file')).toBe(file)
  })

  it('gives the reason a file is not attached', async () => {
    const file = new File(['PK'], 'programa.pdf')
    answer(422, { detail: 'Não foi possível juntar «programa.pdf»: não é PDF, JPG nem PNG.' })
    await expect(attachFile('AC-2026-0147', 'outros', file)).resolves.toEqual({
      done: false,
      reason: 'Não foi possível juntar «programa.pdf»: não é PDF, JPG nem PNG.',
    })

    answer(413, { detail: 'Não foi possível juntar o ficheiro: tem mais de 10 MB.' })
    await expect(attachFile('AC-2026-0147', 'outros', file)).resolves.toEqual({ done: false, reason: 'Não foi possível juntar o ficheiro: tem mais de 10 MB.' })
  })

  it('removes a file of the request', async () => {
    const fetch = answer(204)
    await expect(removeFile('AC-2026-0147', 'f1')).resolves.toEqual({ done: true })
    expect(fetch.mock.calls[0][0]).toBe('/api/engine/procedures/AC-2026-0147/files/f1')
    expect(fetch.mock.calls[0][1]).toMatchObject({ method: 'DELETE' })

    // it was already gone
    answer(404)
    await expect(removeFile('AC-2026-0147', 'f1')).resolves.toEqual({ done: true })
  })

  it('gives why a file was not removed, such as while the return is being undone (UC20)', async () => {
    const reason = 'Aguarde um momento, Rui Matos, Chefe de Divisão, está a alterar o passo anterior.'
    answer(409, { detail: reason })

    await expect(removeFile('AC-2026-0147', 'f1')).resolves.toEqual({ done: false, reason })
  })
})
