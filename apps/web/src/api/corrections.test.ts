import { afterEach, describe, expect, it, vi } from 'vitest'
import { listReturned, openCorrection, resubmit } from './corrections'

function answer(status: number, body?: unknown) {
  const fetch = vi.fn().mockResolvedValue(new Response(body === undefined ? null : JSON.stringify(body), { status }))
  vi.stubGlobal('fetch', fetch)
  return fetch
}

afterEach(() => {
  vi.unstubAllGlobals()
  document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT'
})

describe('the API of correcting a request', () => {
  it('lists the requests that came back to the person', async () => {
    const list = [
      {
        reference: 'AC-2026-0147',
        workflow: 'Ajudas de custo',
        by: 'Rui Matos, Chefe de Divisão',
        reasons: ['Preenchido incorretamente'],
        at: '2026-11-12T10:00:00Z',
      },
    ]
    const fetch = answer(200, list)

    await expect(listReturned()).resolves.toEqual(list)
    expect(fetch.mock.calls[0][0]).toBe('/api/engine/returned')
  })

  it('opens the request to correct, or nothing once it is not waiting to be corrected', async () => {
    const fetch = answer(200, { reference: 'AC-2026-0147', version: 1 })
    await expect(openCorrection('AC-2026-0147')).resolves.toMatchObject({ version: 1 })
    expect(fetch.mock.calls[0][0]).toBe('/api/engine/procedures/AC-2026-0147/correction')

    answer(404)
    await expect(openCorrection('AC-2026-0147')).resolves.toBeNull()
  })

  it('gives what to wait for while the reviewer undoes the return', async () => {
    answer(409, { detail: 'Aguarde um momento, Rui Matos, Chefe de Divisão, está a alterar o passo anterior.' })

    await expect(openCorrection('AC-2026-0147')).resolves.toEqual({
      waiting: 'Aguarde um momento, Rui Matos, Chefe de Divisão, está a alterar o passo anterior.',
    })
  })

  it('sends the corrected request again, with the CSRF token', async () => {
    document.cookie = 'XSRF-TOKEN=token-1'
    const result = { reference: 'AC-2026-0147', version: 2, step: 'Validação da chefia', handledBy: 'Chefias da unidade do requerente' }
    const fetch = answer(200, result)

    await expect(resubmit('AC-2026-0147', 1, { destino: 'Lisboa' })).resolves.toEqual({ done: true, result })
    const [url, init] = fetch.mock.calls[0]
    expect(url).toBe('/api/engine/procedures/AC-2026-0147/resubmission')
    expect(init).toMatchObject({ method: 'POST', body: JSON.stringify({ expectedVersion: 1, answers: { destino: 'Lisboa' } }) })
    expect(init.headers).toMatchObject({ 'X-XSRF-TOKEN': 'token-1' })
  })

  it('gives what to correct, field by field, or why it was not sent', async () => {
    answer(422, { detail: 'O pedido tem respostas por corrigir.', fields: { regresso: '«Regresso» não pode ser antes de «Partida».' } })
    await expect(resubmit('AC-2026-0147', 1, {})).resolves.toEqual({
      done: false,
      fields: { regresso: '«Regresso» não pode ser antes de «Partida».' },
      reason: 'O pedido tem respostas por corrigir.',
    })

    answer(409, { detail: 'O pedido AC-2026-0147 não está à espera de correção.' })
    await expect(resubmit('AC-2026-0147', 1, {})).resolves.toEqual({ done: false, fields: {}, reason: 'O pedido AC-2026-0147 não está à espera de correção.' })
  })

  it('fails on any other answer', async () => {
    answer(500)
    await expect(resubmit('AC-2026-0147', 1, {})).rejects.toThrow()
  })
})
