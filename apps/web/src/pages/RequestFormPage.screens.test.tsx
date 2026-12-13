import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import * as corrections from '../api/corrections'
import * as api from '../api/newRequests'
import type { Question, RequestForm } from '../api/newRequests'
import { RequestFormPage } from './RequestFormPage'

vi.mock('../api/newRequests')
vi.mock('../api/corrections')

const on = (title: string | null, id: string, label: string, type: string, more: Partial<Question> = {}): Question => ({
  id,
  label,
  type,
  required: true,
  options: [],
  screen: title,
  after: null,
  ...more,
})

// Part of «Ajudas de custo», on the screens the Designer gives it (UC04, #95)
const form: RequestForm = {
  reference: 'AC-2026-0147',
  workflow: 'Ajudas de custo',
  requester: { name: 'Ana Ferreira', jobTitle: 'Técnica Superior', unit: 'Divisão de Obras Municipais', manager: 'Rui Matos' },
  fields: [
    on('Os seus dados', 'nif', 'NIF', 'nif'),
    on('Deslocação', 'motivo', 'Motivo', 'single-choice', { options: ['Formação', 'Reunião'] }),
    on('Deslocação', 'desc', 'Descrição', 'long-text', { required: false }),
    on('Datas', 'partida', 'Partida', 'date-time'),
    on('Datas', 'regresso', 'Regresso', 'date-time', { after: 'partida' }),
    on('Despesas', 'despesas', 'Comprovativos de despesas', 'files', { required: false }),
    on('Outros documentos', 'outros', 'Outros documentos', 'files', { required: false }),
  ],
  files: [],
}

const title = () => screen.getByRole('heading', { level: 2 })
const button = (name: RegExp | string) => screen.getByRole('button', { name })
const proceed = () => userEvent.click(button(/^(Continuar|Rever o pedido|Guardar e voltar à revisão)/))
const group = (name: RegExp) => screen.getByRole('group', { name })
const type = async (name: RegExp, day: string, time: string) => {
  await userEvent.type(within(group(name)).getByRole('textbox', { name: /^Data/ }), day)
  await userEvent.type(within(group(name)).getByRole('textbox', { name: /^Hora/ }), time)
}

async function open() {
  render(
    <MemoryRouter initialEntries={['/novo-pedido/AC-2026-0147']}>
      <Routes>
        <Route path="/novo-pedido/:reference" element={<RequestFormPage />} />
        <Route path="/corrigir/:reference" element={<RequestFormPage correcting />} />
      </Routes>
    </MemoryRouter>,
  )
  await screen.findByRole('heading', { level: 2, name: /Passo 1 de 6/ })
}

async function atTheDates() {
  await open()
  await userEvent.type(screen.getByRole('textbox', { name: /NIF/ }), '234567414')
  await proceed()
  await userEvent.click(screen.getByRole('radio', { name: 'Formação' }))
  await proceed()
  expect(title()).toHaveAccessibleName('Passo 3 de 6: Datas')
}

describe('the request form with the screens of its workflow (UC13, #95)', () => {
  beforeEach(() => vi.mocked(api.openForm).mockResolvedValue(form))

  it('asks the questions of a screen together, the first with the profile', async () => {
    await open()

    expect(title()).toHaveAccessibleName('Passo 1 de 6: Os seus dados')
    expect(screen.getByText('Divisão de Obras Municipais')).toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: 'NIF (obrigatório)' })).toBeInTheDocument()
  })

  it('marks each question as mandatory or «(opcional)», and a screen with only optional ones too', async () => {
    await atTheDates()
    await userEvent.click(button(/Anterior/))
    expect(group(/^Motivo \(obrigatório\)/)).toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: 'Descrição (opcional)' })).toBeInTheDocument()
    expect(title()).toHaveAccessibleName('Passo 2 de 6: Deslocação')

    await proceed()
    await type(/Partida/, '08112026', '0730')
    await type(/Regresso/, '10112026', '1940')
    await proceed()
    expect(title()).toHaveAccessibleName('Passo 4 de 6: Despesas (opcional)')
    expect(screen.getByText('Comprovativos de despesas')).toBeInTheDocument()

    // Its only question has the screen's title: it is not said twice
    await proceed()
    expect(title()).toHaveAccessibleName('Passo 5 de 6: Outros documentos (opcional)')
    expect(screen.getAllByText('Outros documentos')).toEqual([screen.getByText('Outros documentos', { selector: 'p > span' }), title()])
  })

  it('stays on a screen with a mistake, says which, and goes to the first one', async () => {
    await atTheDates()
    await type(/Regresso/, '10112026', '1940')
    await proceed()

    expect(title()).toHaveAccessibleName('Passo 3 de 6: Datas')
    expect(screen.getByRole('alert')).toHaveTextContent('Para continuar, corrija o campo assinalado.')
    const day = within(group(/Partida/)).getByRole('textbox', { name: /^Data/ })
    expect(day).toHaveAccessibleDescription('Indique a data e a hora de partida.')
    await waitFor(() => expect(day).toHaveFocus())
  })

  it('counts the mistakes of a screen when there are more', async () => {
    await atTheDates()
    await proceed()

    expect(screen.getByRole('alert')).toHaveTextContent('Para continuar, corrija os 2 campos assinalados.')
  })

  it('flags an end before its start as soon as the person leaves the field, and not while going to its time', async () => {
    await atTheDates()
    await type(/Partida/, '10112026', '1940')
    await userEvent.type(within(group(/Regresso/)).getByRole('textbox', { name: /^Data/ }), '08112026')
    await userEvent.click(within(group(/Regresso/)).getByRole('textbox', { name: /^Hora/ }))
    expect(screen.queryByText('Indique a hora de regresso.')).not.toBeInTheDocument()

    await userEvent.keyboard('0730')
    await userEvent.click(title())
    expect(within(group(/Regresso/)).getByRole('textbox', { name: /^Data/ })).toHaveAccessibleDescription('«Regresso» não pode ser antes de «Partida».')
  })

  it('keeps the answers when going back, and moves on with Enter', async () => {
    await atTheDates()
    await type(/Partida/, '08112026', '0730')
    await type(/Regresso/, '10112026', '1940')
    await userEvent.click(button(/Anterior/))
    expect(screen.getByRole('radio', { name: 'Formação' })).toBeChecked()
    await proceed()

    expect(within(group(/Partida/)).getByRole('textbox', { name: /^Data/ })).toHaveValue('08/11/2026')
    await userEvent.type(within(group(/Regresso/)).getByRole('textbox', { name: /^Hora/ }), '{Enter}')
    expect(title()).toHaveAccessibleName('Passo 4 de 6: Despesas (opcional)')
  })

  it('has a calendar button next to each date, which writes the day as dd/mm/aaaa', async () => {
    await atTheDates()
    const calendar = within(group(/Partida/)).getByRole('button', { name: 'Escolher a data de partida no calendário' })
    const picker = calendar.parentElement!.querySelector<HTMLInputElement>('input[type=date]')!
    picker.showPicker = vi.fn()

    await userEvent.click(calendar)
    expect(picker.showPicker).toHaveBeenCalled()
    fireEvent.change(picker, { target: { value: '2026-11-08' } })

    expect(within(group(/Partida/)).getByRole('textbox', { name: /^Data/ })).toHaveValue('08/11/2026')
    // The calendar of the end starts on the day the period does
    expect(group(/Regresso/).querySelector('input[type=date]')).toHaveAttribute('min', '2026-11-08')
  })

  it('goes to the date when the browser cannot open its calendar', async () => {
    await atTheDates()

    await userEvent.click(within(group(/Partida/)).getByRole('button', { name: /calendário/ }))

    expect(within(group(/Partida/)).getByRole('textbox', { name: /^Data/ })).toHaveFocus()
  })

  it('sums up each screen, with one «Alterar» that comes back to the summary', async () => {
    await atTheDates()
    await type(/Partida/, '08112026', '0730')
    await type(/Regresso/, '10112026', '1940')
    await proceed()
    await proceed()
    await proceed()

    // Enter does not submit the request, so it is not offered
    expect(screen.queryByText(/ou carregue em/)).not.toBeInTheDocument()
    const parts = within(screen.getByRole('list', { name: 'O pedido' })).getAllByRole('listitem')
    expect(parts.map((p) => within(p).getByRole('heading').textContent)).toEqual(['Os seus dados', 'Deslocação', 'Datas', 'Despesas', 'Outros documentos'])
    expect(within(parts[0]).getByText('Rui Matos')).toBeInTheDocument()
    expect(within(parts[0]).getByText('234 567 414')).toBeInTheDocument()
    expect(within(parts[2]).getByText('Regresso')).toBeInTheDocument()
    expect(within(parts[2]).getByText('10/11/2026 19:40')).toBeInTheDocument()

    await userEvent.click(within(parts[2]).getByRole('button', { name: 'Alterar Datas' }))
    expect(title()).toHaveAccessibleName('Passo 3 de 6: Datas')
    await userEvent.click(button('Guardar e voltar à revisão'))
    expect(title()).toHaveTextContent('Confira o pedido antes de submeter')
  })

  it('takes a note of the return to its field, among the others of its screen (UC20)', async () => {
    vi.mocked(corrections.openCorrection).mockResolvedValue({
      reference: 'AC-2026-0147',
      workflow: 'Ajudas de custo',
      requester: form.requester,
      fields: form.fields,
      answers: { nif: '234567414', motivo: 'Formação', partida: '2026-11-08T07:30', regresso: '2026-11-10T19:40' },
      files: [],
      attached: [],
      returned: { by: 'Rui Matos, Chefe de Divisão', reasons: ['Preenchido incorretamente'], message: null },
      notes: [{ field: 'regresso', label: 'Regresso', text: 'Foi a 9 de novembro.', author: 'Rui Matos, Chefe de Divisão' }],
    } as unknown as corrections.Correction)
    render(
      <MemoryRouter initialEntries={['/corrigir/AC-2026-0147']}>
        <Routes>
          <Route path="/corrigir/:reference" element={<RequestFormPage correcting />} />
        </Routes>
      </MemoryRouter>,
    )
    const datas = (await screen.findByRole('heading', { level: 3, name: 'Datas' })).closest('li')!
    expect(within(datas).getByText('Foi a 9 de novembro.')).toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: /^Ir para o campo/ })).toHaveLength(1)

    await userEvent.click(within(datas).getByRole('button', { name: 'Ir para o campo Regresso' }))

    expect(title()).toHaveAccessibleName('Passo 3 de 6: Datas')
    expect(screen.getByText('Foi a 9 de novembro.')).toBeInTheDocument()
    await waitFor(() => expect(within(group(/Regresso/)).getByRole('textbox', { name: /^Data/ })).toHaveFocus())
  })
})
