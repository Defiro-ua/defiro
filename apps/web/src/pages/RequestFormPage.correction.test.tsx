import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Outlet, Route, Routes, useLocation } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as corrections from '../api/corrections'
import type { Correction } from '../api/corrections'
import * as newRequests from '../api/newRequests'
import type { Question } from '../api/newRequests'
import type { Profile } from '../api/session'
import type { ReviewState } from '../review/notices'
import { RequestFormPage } from './RequestFormPage'

vi.mock('../api/corrections')
vi.mock('../api/newRequests')

const ana: Profile = {
  name: 'Ana Ferreira',
  unit: 'Divisão de Obras Municipais',
  jobTitle: 'Técnica Superior',
  manager: 'Rui Matos',
  menu: ['new-request', 'inbox'],
}

const q = (id: string, label: string, type: string, required = true): Question => ({ id, label, type, required, options: [] })

const NOTE = 'O regresso foi a 9 de novembro, como diz o bilhete.'

// UC18's request, returned by Rui Matos with a note on «Regresso»
const correction: Correction = {
  reference: 'AC-2026-0147',
  workflow: 'Ajudas de custo',
  requester: { name: 'Ana Ferreira', jobTitle: 'Técnica Superior', unit: 'Divisão de Obras Municipais', manager: 'Rui Matos' },
  fields: [
    q('destino', 'Destino', 'short-text'),
    q('partida', 'Partida', 'date-time'),
    { ...q('regresso', 'Regresso', 'date-time'), after: 'partida' },
    q('nif', 'NIF', 'nif'),
    q('certificado', 'Certificado de presença', 'files'),
  ],
  version: 1,
  answers: { destino: 'Lisboa', partida: '2026-11-08T07:30', regresso: '2026-11-10T19:40', nif: '234567414', certificado: ['f1'] },
  files: [{ id: 'f1', field: 'certificado', filename: 'certificado_presenca.pdf' }],
  attached: [],
  returned: { by: 'Rui Matos, Chefe de Divisão', reasons: ['Preenchido incorretamente'], message: 'Corrija a data de regresso, por favor.' },
  notes: [{ field: 'regresso', label: 'Regresso', text: NOTE, author: 'Rui Matos, Chefe de Divisão' }],
}

function Inbox() {
  const state = useLocation().state as ReviewState | null
  return (
    <p>
      Caixa de tarefas: {state?.notice?.titulo} · {state?.notice?.texto}
    </p>
  )
}

function open() {
  render(
    <MemoryRouter initialEntries={['/pedidos/AC-2026-0147/corrigir']}>
      <Routes>
        <Route element={<Outlet context={ana} />}>
          <Route path="/pedidos/:reference/corrigir" element={<RequestFormPage correcting />} />
        </Route>
        <Route path="/caixa-de-tarefas" element={<Inbox />} />
      </Routes>
    </MemoryRouter>,
  )
}

const summary = () => screen.findByRole('list', { name: 'O pedido' })
const part = async (label: string) =>
  within(await summary())
    .getByRole('heading', { level: 3, name: label })
    .closest('li') as HTMLElement

beforeEach(() => vi.mocked(corrections.openCorrection).mockResolvedValue(correction))
afterEach(() => vi.resetAllMocks())

describe('correcting a returned request (UC20)', () => {
  it('opens on the summary, with who returned it, why, and the answers already given', async () => {
    open()

    expect(await screen.findByRole('heading', { level: 2, name: /Corrija o que foi assinalado e reenvie/ })).toBeInTheDocument()
    expect(screen.getByText(/Devolvido por Rui Matos, Chefe de Divisão · Preenchido incorretamente/)).toBeInTheDocument()
    expect(screen.getByText(/«Corrija a data de regresso, por favor\.»/)).toBeInTheDocument()
    expect(within(await part('Destino')).getByText('Lisboa')).toBeInTheDocument()
    expect(within(await part('Regresso')).getByText('10/11/2026 19:40')).toBeInTheDocument()
    expect(within(await part('NIF')).getByText('234 567 414')).toBeInTheDocument()
    expect(within(await part('Certificado de presença')).getByText('certificado_presenca.pdf')).toBeInTheDocument()
  })

  it('puts each note next to its field, with «Ir para o campo»; the other fields keep «Alterar»', async () => {
    open()

    const regresso = await part('Regresso')
    expect(within(regresso).getByText(NOTE)).toBeInTheDocument()
    expect(within(regresso).getByText(/Nota de Rui Matos, Chefe de Divisão/)).toBeInTheDocument()
    expect(within(regresso).getByRole('button', { name: 'Ir para o campo Regresso' })).toBeInTheDocument()
    expect(within(await part('Destino')).getByRole('button', { name: 'Alterar Destino' })).toBeInTheDocument()
  })

  it('says nothing of a message when the return has none, only that the notes are next to their fields', async () => {
    vi.mocked(corrections.openCorrection).mockResolvedValue({ ...correction, returned: { ...correction.returned, message: null } })
    open()

    expect(await screen.findByText('As notas estão também junto de cada campo.')).toBeInTheDocument()
    expect(screen.queryByText(/«»/)).not.toBeInTheDocument()
  })

  it('says which file a note on a file is about', async () => {
    vi.mocked(corrections.openCorrection).mockResolvedValue({
      ...correction,
      answers: { ...correction.answers, certificado: ['f1', 'f2'] },
      files: [...correction.files, { id: 'f2', field: 'certificado', filename: 'bilhete.pdf' }],
      notes: [{ field: 'file:f2', label: 'bilhete.pdf', text: 'Está ilegível.', author: 'Carla Sousa, Técnica Superior' }],
    })
    open()

    const certificado = await part('Certificado de presença')
    expect(within(certificado).getByText(/Nota de Carla Sousa, Técnica Superior, sobre «bilhete\.pdf»/)).toBeInTheDocument()
    expect(within(certificado).getByText(/Está ilegível\./)).toBeInTheDocument()
  })

  it('«Ir para o campo» goes to the question, with the note beside it and the answer to correct', async () => {
    open()

    await userEvent.click(within(await part('Regresso')).getByRole('button', { name: 'Ir para o campo Regresso' }))

    expect(screen.getByRole('heading', { level: 2, name: /Regresso/ })).toHaveFocus()
    expect(screen.getByText(NOTE)).toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: /Data/ })).toHaveValue('10/11/2026')
    expect(screen.getByRole('textbox', { name: /Hora/ })).toHaveValue('19:40')
  })

  it('«Reenviar pedido» sends all the answers, corrected, and the inbox says where version 2 went', async () => {
    vi.mocked(corrections.resubmit).mockResolvedValue({
      done: true,
      result: { reference: 'AC-2026-0147', version: 2, step: 'Validação da chefia', handledBy: 'Chefias da unidade do requerente' },
    })
    open()
    await userEvent.click(within(await part('Regresso')).getByRole('button', { name: 'Ir para o campo Regresso' }))
    const day = screen.getByRole('textbox', { name: /Data/ })
    const time = screen.getByRole('textbox', { name: /Hora/ })
    await userEvent.clear(day)
    await userEvent.type(day, '09112026')
    await userEvent.clear(time)
    await userEvent.type(time, '1910')
    await userEvent.click(screen.getByRole('button', { name: /Guardar e voltar à revisão/ }))

    await userEvent.click(screen.getByRole('button', { name: /Reenviar pedido/ }))

    expect(corrections.resubmit).toHaveBeenCalledWith('AC-2026-0147', 1, {
      destino: 'Lisboa',
      partida: '2026-11-08T07:30',
      regresso: '2026-11-09T19:10',
      nif: '234567414',
    })
    expect(
      await screen.findByText(
        'Caixa de tarefas: Pedido reenviado · A versão 2 de AC-2026-0147 seguiu para o passo «Validação da chefia», com Chefias da unidade do requerente.',
      ),
    ).toBeInTheDocument()
  })

  it('shows what the Engine refused next to its field, and does not leave', async () => {
    vi.mocked(corrections.resubmit).mockResolvedValue({
      done: false,
      fields: { regresso: '«Regresso» não pode ser antes de «Partida».' },
      reason: 'O pedido tem respostas por corrigir.',
    })
    open()

    await userEvent.click(await screen.findByRole('button', { name: /Reenviar pedido/ }))

    expect(await screen.findByText(/Ainda não pode reenviar: falta corrigir 1 coisa/)).toBeInTheDocument()
    expect(within(await part('Regresso')).getByText('«Regresso» não pode ser antes de «Partida».')).toBeInTheDocument()
  })

  it('sends an answer nobody edited as the Engine kept it', async () => {
    vi.mocked(corrections.openCorrection).mockResolvedValue({ ...correction, answers: { ...correction.answers, partida: '2026-11-08T07:30:45' } })
    vi.mocked(corrections.resubmit).mockResolvedValue({ done: false, fields: {}, reason: 'Aguarde um momento.' })
    open()

    await userEvent.click(await screen.findByRole('button', { name: /Reenviar pedido/ }))

    expect(corrections.resubmit).toHaveBeenCalledWith('AC-2026-0147', 1, expect.objectContaining({ partida: '2026-11-08T07:30:45' }))
  })

  it('says to reload a page left open on an earlier version, and does not leave', async () => {
    vi.mocked(corrections.resubmit).mockResolvedValue({
      done: false,
      fields: {},
      reason: 'Esta página tem uma versão antiga do pedido AC-2026-0147. Recarregue-a para corrigir a versão 2.',
    })
    open()

    await userEvent.click(await screen.findByRole('button', { name: /Reenviar pedido/ }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Recarregue-a para corrigir a versão 2.')
    expect(screen.getByRole('button', { name: /Reenviar pedido/ })).toBeInTheDocument()
  })

  it('keeps the files already sent, which cannot be removed, and attaches new ones', async () => {
    vi.mocked(newRequests.attachFile).mockResolvedValue({
      done: true,
      file: { id: 'f2', field: 'certificado', filename: 'certificado_carimbado.pdf', size: 2048 },
    })
    open()
    await userEvent.click(within(await part('Certificado de presença')).getByRole('button', { name: 'Alterar Certificado de presença' }))

    const attached = screen.getByRole('list', { name: 'Ficheiros juntos' })
    expect(within(attached).getByText('Já enviado com o pedido')).toBeInTheDocument()
    expect(within(attached).queryByRole('button', { name: /Remover/ })).not.toBeInTheDocument()

    const pdf = new File(['%PDF-1.7'], 'certificado_carimbado.pdf', { type: 'application/pdf' })
    await userEvent.upload(screen.getByLabelText(/Certificado de presença/, { selector: 'input[type=file]' }), pdf)

    expect(newRequests.attachFile).toHaveBeenCalledWith('AC-2026-0147', 'certificado', pdf)
    expect(await screen.findByRole('button', { name: 'Remover certificado_carimbado.pdf' })).toBeInTheDocument()
  })

  it('tells the requester to wait while the reviewer undoes the return', async () => {
    vi.mocked(corrections.openCorrection).mockResolvedValue({
      waiting: 'Aguarde um momento, Rui Matos, Chefe de Divisão, está a alterar o passo anterior.',
    })
    open()

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Aguarde um momento, Rui Matos, Chefe de Divisão, está a alterar o passo anterior. Recarregue a página daqui a pouco.',
    )
  })

  it('says so when the request is no longer waiting to be corrected', async () => {
    vi.mocked(corrections.openCorrection).mockResolvedValue(null)
    open()

    expect(await screen.findByRole('alert')).toHaveTextContent('Este pedido já não está à espera de correção, ou não é seu.')
  })
})
