import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Outlet, Route, Routes, useLocation } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as api from '../api/newRequests'
import type { Question, RequestForm } from '../api/newRequests'
import type { Profile } from '../api/session'
import type { ReviewState } from '../review/notices'
import { RequestFormPage } from './RequestFormPage'

vi.mock('../api/newRequests')

const ana: Profile = {
  name: 'Ana Ferreira',
  unit: 'Divisão de Obras Municipais',
  jobTitle: 'Técnica Superior',
  manager: 'Rui Matos',
  menu: ['new-request', 'inbox'],
}

const q = (id: string, label: string, type: string, required = true, options: string[] = []): Question => ({ id, label, type, required, options })

// Part of «Ajudas de custo»: one screen per question, after «Os seus dados» and before the summary
const form: RequestForm = {
  reference: 'AC-2026-0147',
  workflow: 'Ajudas de custo',
  requester: { name: 'Ana Ferreira', jobTitle: 'Técnica Superior', unit: 'Divisão de Obras Municipais', manager: 'Rui Matos' },
  fields: [
    q('destino', 'Destino', 'short-text'),
    q('desc', 'Descrição', 'long-text', false),
    q('partida', 'Partida', 'date-time'),
    q('regresso', 'Regresso', 'date-time'),
    q('nif', 'NIF', 'nif'),
    q('outros', 'Outros documentos', 'files', false),
  ],
}

function Inbox() {
  const state = useLocation().state as ReviewState | null
  return (
    <p>
      Caixa de tarefas: {state?.notice?.titulo} · {state?.notice?.texto}
    </p>
  )
}

function Address() {
  return <p>Chegou a {useLocation().pathname}</p>
}

function open() {
  render(
    <MemoryRouter initialEntries={['/novo-pedido/AC-2026-0147']}>
      <Routes>
        <Route element={<Outlet context={ana} />}>
          <Route path="/novo-pedido/:reference" element={<RequestFormPage />} />
        </Route>
        <Route path="/caixa-de-tarefas" element={<Inbox />} />
        <Route path="*" element={<Address />} />
      </Routes>
    </MemoryRouter>,
  )
}

const title = () => screen.getByRole('heading', { level: 2 })
const proceed = () => userEvent.click(screen.getByRole('button', { name: /^(Continuar|Rever o pedido|Guardar e voltar à revisão)/ }))

// Answers every screen up to the NIF's, and stops on it
async function answerAllButTheNif() {
  await screen.findByRole('heading', { level: 2, name: /Confirme os seus dados/ })
  await proceed()
  await userEvent.type(screen.getByRole('textbox', { name: /Destino/ }), 'Lisboa')
  await proceed()
  await proceed()
  await userEvent.type(screen.getByRole('textbox', { name: /Data/ }), '08112026')
  await userEvent.type(screen.getByRole('textbox', { name: /Hora/ }), '0730')
  await proceed()
  await userEvent.type(screen.getByRole('textbox', { name: /Data/ }), '10112026')
  await userEvent.type(screen.getByRole('textbox', { name: /Hora/ }), '1940')
  await proceed()
}

// Answers every screen, up to the summary
async function answerAll() {
  await answerAllButTheNif()
  await userEvent.type(screen.getByRole('textbox', { name: /NIF/ }), '234567414')
  await proceed()
}

beforeEach(() => vi.mocked(api.openForm).mockResolvedValue(form))
afterEach(() => vi.resetAllMocks())

describe('the request form', () => {
  it('starts with the profile, as «Passo 1 de N», which the person cannot change', async () => {
    open()

    expect(await screen.findByRole('heading', { level: 2, name: 'Passo 1 de 7: Confirme os seus dados' })).toBeInTheDocument()
    expect(screen.getByText('Nome').nextSibling).toHaveTextContent('Ana Ferreira')
    expect(screen.getByText('Unidade orgânica').nextSibling).toHaveTextContent('Divisão de Obras Municipais')
    expect(screen.getByText('Chefia direta').nextSibling).toHaveTextContent('Rui Matos')
    expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: /^Sair/ })).toHaveAttribute('href', '/novo-pedido')
  })

  it('asks one question per screen, files apart, with an asterisk when it must be answered and «(opcional)» when not', async () => {
    open()
    await screen.findByRole('heading', { level: 2, name: /Confirme os seus dados/ })

    await proceed()
    expect(title()).toHaveAccessibleName('Passo 2 de 7: Destino (obrigatório)')
    await userEvent.type(screen.getByRole('textbox', { name: /Destino/ }), 'Lisboa')
    await proceed()
    expect(title()).toHaveAccessibleName('Passo 3 de 7: Descrição (opcional)')
  })

  it('does not move on from a screen with a mistake, and says what to correct', async () => {
    open()
    await screen.findByRole('heading', { level: 2, name: /Confirme os seus dados/ })
    await proceed()

    await proceed()

    expect(title()).toHaveTextContent('Destino')
    expect(screen.getByRole('alert')).toHaveTextContent('Para continuar, corrija o campo assinalado.')
    const destino = screen.getByRole('textbox', { name: /Destino/ })
    expect(destino).toHaveAttribute('aria-invalid', 'true')
    expect(destino).toHaveAccessibleDescription(expect.stringContaining('Preencha «Destino».'))
  })

  it('moves on with Enter', async () => {
    open()
    await screen.findByRole('heading', { level: 2, name: /Confirme os seus dados/ })
    await proceed()

    await userEvent.type(screen.getByRole('textbox', { name: /Destino/ }), 'Lisboa{Enter}')

    expect(title()).toHaveTextContent('Descrição')
  })

  it('works whatever the ids of the questions, even those of its own screens', async () => {
    vi.mocked(api.openForm).mockResolvedValue({ ...form, fields: [q('dados', 'Destino', 'short-text'), q('rever', 'Motivo', 'short-text')] })
    open()
    await screen.findByRole('heading', { level: 2, name: /Confirme os seus dados/ })
    await proceed()
    await userEvent.type(screen.getByRole('textbox', { name: /Destino/ }), 'Lisboa')
    await proceed()
    expect(title()).toHaveTextContent('Motivo')

    await userEvent.type(screen.getByRole('textbox', { name: /Motivo/ }), 'Formação')
    await proceed()

    expect(title()).toHaveTextContent('Confira o pedido antes de submeter')
    expect(api.submitRequest).not.toHaveBeenCalled()
    await userEvent.click(screen.getByRole('button', { name: /^Alterar Destino/ }))
    expect(title()).toHaveTextContent('Destino')
  })

  it('takes holding Enter down as one press, and on the summary submits only by its button', async () => {
    open()
    await answerAllButTheNif()
    await userEvent.type(screen.getByRole('textbox', { name: /NIF/ }), '234567414')

    await userEvent.keyboard('{Enter>4/}')

    expect(title()).toHaveTextContent('Confira o pedido antes de submeter')
    await userEvent.keyboard('{Enter}')
    expect(api.submitRequest).not.toHaveBeenCalled()
  })

  it('does not ask for the time while the person goes from the date to it', async () => {
    open()
    await screen.findByRole('heading', { level: 2, name: /Confirme os seus dados/ })
    await proceed()
    await userEvent.type(screen.getByRole('textbox', { name: /Destino/ }), 'Lisboa')
    await proceed()
    await proceed()

    await userEvent.type(screen.getByRole('textbox', { name: /Data/ }), '08112026')
    await userEvent.click(screen.getByRole('textbox', { name: /Hora/ }))
    expect(screen.queryByText('Indique a hora de partida.')).not.toBeInTheDocument()

    await userEvent.tab()
    expect(screen.getByText('Indique a hora de partida.')).toBeInTheDocument()
  })

  it('opens a keyboard with a comma for a number, and one of digits for the NIF', async () => {
    vi.mocked(api.openForm).mockResolvedValue({ ...form, fields: [q('km', 'Quilómetros', 'number'), q('nif', 'NIF', 'nif')] })
    open()
    await screen.findByRole('heading', { level: 2, name: /Confirme os seus dados/ })
    await proceed()

    expect(screen.getByRole('textbox', { name: /Quilómetros/ })).toHaveAttribute('inputmode', 'decimal')
    await userEvent.type(screen.getByRole('textbox', { name: /Quilómetros/ }), '312,5')
    await proceed()
    expect(screen.getByRole('textbox', { name: /NIF/ })).toHaveAttribute('inputmode', 'numeric')
  })

  it('keeps the cursor where the person types when a digit goes in the middle of a NIF or a date', async () => {
    vi.mocked(api.openForm).mockResolvedValue({ ...form, fields: [q('nif', 'NIF', 'nif'), q('certIni', 'Início do certificado', 'date')] })
    open()
    await screen.findByRole('heading', { level: 2, name: /Confirme os seus dados/ })
    await proceed()
    const nif = screen.getByRole('textbox', { name: /NIF/ })
    await userEvent.type(nif, '23456741')

    await userEvent.type(nif, '1', { initialSelectionStart: 4, initialSelectionEnd: 4 })

    expect(nif).toHaveValue('234 156 741')
    expect(nif).toHaveProperty('selectionStart', 5)
    await userEvent.keyboard('{Backspace}')
    expect(nif).toHaveValue('234 567 41')
    expect(nif).toHaveProperty('selectionStart', 3)
    await userEvent.clear(nif)
    await userEvent.type(nif, '234567414')
    await proceed()
    const date = screen.getByRole('textbox', { name: /Data/ })
    await userEvent.type(date, '0811026')

    await userEvent.type(date, '2', { initialSelectionStart: 6, initialSelectionEnd: 6 })

    expect(date).toHaveValue('08/11/2026')
    expect(date).toHaveProperty('selectionStart', 7)
  })

  it('goes back without losing the answers', async () => {
    open()
    await screen.findByRole('heading', { level: 2, name: /Confirme os seus dados/ })
    await proceed()
    await userEvent.type(screen.getByRole('textbox', { name: /Destino/ }), 'Lisboa')
    await proceed()

    await userEvent.click(screen.getByRole('button', { name: 'Anterior' }))

    expect(title()).toHaveTextContent('Destino')
    expect(screen.getByRole('textbox', { name: /Destino/ })).toHaveValue('Lisboa')
  })

  it('writes dates as dd/mm/aaaa and times as hh:mm, and groups the NIF as it is typed', async () => {
    open()
    await answerAll()

    expect(screen.getByRole('list', { name: 'O pedido' })).toHaveTextContent('Partida08/11/2026 07:30')
    expect(screen.getByRole('list', { name: 'O pedido' })).toHaveTextContent('NIF234 567 414')
  })

  it('points out a return before the departure as soon as the person leaves the field', async () => {
    open()
    await screen.findByRole('heading', { level: 2, name: /Confirme os seus dados/ })
    await proceed()
    await userEvent.type(screen.getByRole('textbox', { name: /Destino/ }), 'Lisboa')
    await proceed()
    await proceed()
    await userEvent.type(screen.getByRole('textbox', { name: /Data/ }), '10112026')
    await userEvent.type(screen.getByRole('textbox', { name: /Hora/ }), '1940')
    await proceed()

    await userEvent.type(screen.getByRole('textbox', { name: /Data/ }), '08112026')
    await userEvent.type(screen.getByRole('textbox', { name: /Hora/ }), '0730')
    await userEvent.tab()

    expect(screen.getByText('O regresso tem de ser depois da partida.')).toBeInTheDocument()
  })

  it('sums up every answer, with «Alterar» for each, which comes back to the summary', async () => {
    open()
    await answerAll()
    expect(title()).toHaveTextContent('Passo 7 de 7: Confira o pedido antes de submeter')

    await userEvent.click(screen.getByRole('button', { name: 'Alterar Partida' }))
    expect(title()).toHaveTextContent('Partida')
    const time = screen.getByRole('textbox', { name: /Hora/ })
    await userEvent.clear(time)
    await userEvent.type(time, '0800')
    await userEvent.click(screen.getByRole('button', { name: /Guardar e voltar à revisão/ }))

    expect(title()).toHaveTextContent('Confira o pedido antes de submeter')
    expect(screen.getByRole('list', { name: 'O pedido' })).toHaveTextContent('Partida08/11/2026 08:00')
  })

  it('submits the answers as the Engine takes them, and the inbox says where the request went', async () => {
    vi.mocked(api.submitRequest).mockResolvedValue({
      done: true,
      result: { reference: 'AC-2026-0147', step: 'Validação da chefia', handledBy: 'Chefias da unidade do requerente' },
    })
    open()
    await answerAll()

    await userEvent.click(screen.getByRole('button', { name: /Submeter pedido/ }))

    expect(api.submitRequest).toHaveBeenCalledWith('AC-2026-0147', {
      destino: 'Lisboa',
      desc: null,
      partida: '2026-11-08T07:30',
      regresso: '2026-11-10T19:40',
      nif: '234567414',
    })
    expect(
      await screen.findByText(
        'Caixa de tarefas: Pedido submetido · Referência AC-2026-0147. Seguiu para o passo «Validação da chefia», com Chefias da unidade do requerente.',
      ),
    ).toBeInTheDocument()
  })

  it('shows on the summary what the Engine refused', async () => {
    vi.mocked(api.submitRequest).mockResolvedValue({
      done: false,
      fields: { nif: 'O NIF não é válido. Confirme os algarismos.' },
      reason: 'Para continuar, corrija os campos assinalados.',
    })
    open()
    await answerAll()

    await userEvent.click(screen.getByRole('button', { name: /Submeter pedido/ }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Ainda não pode submeter: falta corrigir 1 coisa, assinalada abaixo.')
    const nif = within(screen.getByRole('list', { name: 'O pedido' }))
      .getByRole('heading', { level: 3, name: 'NIF' })
      .closest('li')
    expect(nif).toHaveTextContent('O NIF não é válido. Confirme os algarismos.')
  })

  it('gives the reason when the Engine cannot take the request', async () => {
    vi.mocked(api.submitRequest).mockResolvedValue({
      done: false,
      fields: {},
      reason: 'Não é possível passar ao passo «Validação da chefia»: ninguém o pode tratar.',
    })
    open()
    await answerAll()

    await userEvent.click(screen.getByRole('button', { name: /Submeter pedido/ }))

    expect(await screen.findByRole('alert')).toHaveTextContent('ninguém o pode tratar')
  })

  it('does not submit a request with a mistake', async () => {
    open()
    await screen.findByRole('heading', { level: 2, name: /Confirme os seus dados/ })
    for (let k = 0; k < 6; k++) {
      await proceed()
      if (title().textContent?.includes('Destino')) await userEvent.type(screen.getByRole('textbox', { name: /Destino/ }), 'Lisboa')
    }
    // «Continuar» stopped it at «Partida»: the summary is only reached from the last question
    expect(title()).toHaveTextContent('Partida')
    expect(api.submitRequest).not.toHaveBeenCalled()
  })

  it('says so when the request was submitted already', async () => {
    vi.mocked(api.openForm).mockResolvedValue(null)
    open()

    expect(await screen.findByRole('alert')).toHaveTextContent('Este pedido já foi submetido, ou não é seu.')
  })
})
