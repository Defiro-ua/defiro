import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Outlet, Route, Routes, useLocation } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import * as corrections from '../api/corrections'
import * as api from '../api/engine'
import type { Profile } from '../api/session'
import { InboxPage } from './InboxPage'

vi.mock('../api/corrections')
vi.mock('../api/engine', async (original) => ({
  ...(await original<typeof import('../api/engine')>()),
  listInbox: vi.fn(),
}))

const ana: Profile = {
  name: 'Ana Ferreira',
  unit: 'Divisão de Obras Municipais',
  jobTitle: 'Técnica Superior',
  manager: 'Rui Matos',
  menu: ['new-request', 'inbox'],
}

function Address() {
  return <p>Chegou a {useLocation().pathname}</p>
}

function open() {
  render(
    <MemoryRouter initialEntries={['/caixa-de-tarefas']}>
      <Routes>
        <Route element={<Outlet context={ana} />}>
          <Route path="/caixa-de-tarefas" element={<InboxPage />} />
        </Route>
        <Route path="*" element={<Address />} />
      </Routes>
    </MemoryRouter>,
  )
}

afterEach(() => vi.resetAllMocks())

describe('the inbox of a requester whose request came back (UC20)', () => {
  it('shows the request to correct, marked as returned, with who returned it and why', async () => {
    vi.mocked(api.listInbox).mockResolvedValue([])
    vi.mocked(corrections.listReturned).mockResolvedValue([
      {
        reference: 'AC-2026-0147',
        workflow: 'Ajudas de custo',
        by: 'Rui Matos, Chefe de Divisão',
        reasons: ['Preenchido incorretamente', 'Falta documento comprovativo'],
        at: '2026-11-12T10:00:00Z',
      },
    ])
    open()

    expect(await screen.findByRole('heading', { level: 2, name: 'Tarefas à sua espera · 1' })).toBeInTheDocument()
    const item = within(screen.getByRole('region', { name: /Tarefas à sua espera/ })).getByRole('listitem')
    expect(within(item).getByText('Corrigir pedido · Ajudas de custo')).toBeInTheDocument()
    expect(within(item).getByText('Devolvido para correção')).toBeInTheDocument()
    expect(
      within(item).getByText('AC-2026-0147 · devolvido por Rui Matos, Chefe de Divisão · Preenchido incorretamente, Falta documento comprovativo'),
    ).toBeInTheDocument()
  })

  it('«Corrigir» opens the request to correct it', async () => {
    vi.mocked(api.listInbox).mockResolvedValue([])
    vi.mocked(corrections.listReturned).mockResolvedValue([
      {
        reference: 'AC-2026-0147',
        workflow: 'Ajudas de custo',
        by: 'Rui Matos, Chefe de Divisão',
        reasons: ['Preenchido incorretamente'],
        at: '2026-11-12T10:00:00Z',
      },
    ])
    open()

    await userEvent.click(await screen.findByRole('link', { name: 'Corrigir o pedido AC-2026-0147' }))

    expect(screen.getByText('Chegou a /pedidos/AC-2026-0147/corrigir')).toBeInTheDocument()
  })

  it('still shows the tasks when the requests to correct could not be read, and says so', async () => {
    vi.mocked(api.listInbox).mockResolvedValue([
      { task: 't1', reference: 'AC-2026-0150', requester: 'Carla Sousa', step: 'Validação da chefia', reviewer: null, mine: false },
    ])
    vi.mocked(corrections.listReturned).mockRejectedValue(new Error('GET /api/engine/returned answered 500'))
    open()

    expect(await screen.findByRole('alert')).toHaveTextContent('Não foi possível ler os pedidos devolvidos para corrigir.')
    expect(screen.getByRole('heading', { level: 2, name: /Tarefas à sua espera · 1/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /^Rever.*AC-2026-0150/ })).toBeInTheDocument()
  })

  it('still shows the requests to correct when the tasks could not be read, and says so', async () => {
    vi.mocked(api.listInbox).mockRejectedValue(new Error('GET /api/engine/inbox answered 500'))
    vi.mocked(corrections.listReturned).mockResolvedValue([
      {
        reference: 'AC-2026-0147',
        workflow: 'Ajudas de custo',
        by: 'Rui Matos, Chefe de Divisão',
        reasons: ['Preenchido incorretamente'],
        at: '2026-11-12T10:00:00Z',
      },
    ])
    open()

    expect(await screen.findByRole('alert')).toHaveTextContent('Não foi possível ler as tarefas.')
    expect(screen.getByRole('link', { name: /Corrigir/ })).toBeInTheDocument()
    expect(screen.queryByText(/Não tem tarefas à sua espera/)).not.toBeInTheDocument()
  })
})
