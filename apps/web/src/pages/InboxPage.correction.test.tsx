import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Outlet, Route, Routes, useLocation } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import * as api from '../api/engine'
import type { Profile } from '../api/session'
import { InboxPage } from './InboxPage'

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

// The inbox lists the requests to correct with the tasks, from one list (UC27's GET /api/engine/inbox)
function returnedBy(by: string, reasons: string[]): api.InboxItem {
  return {
    task: null,
    reference: 'AC-2026-0147',
    requester: 'Ana Ferreira',
    requesterJobTitle: 'Técnica Superior',
    workflow: 'Ajudas de custo',
    step: 'Validação da chefia',
    dueOn: null,
    deadlineState: null,
    overdue: false,
    kind: 'correct',
    reasons,
    returnedBy: by,
    reviewer: null,
    mine: true,
  }
}

describe('the inbox of a requester whose request came back (UC20)', () => {
  it('shows the request to correct, marked as returned, with who returned it and why', async () => {
    vi.mocked(api.listInbox).mockResolvedValue([returnedBy('Rui Matos, Chefe de Divisão', ['Preenchido incorretamente', 'Falta documento comprovativo'])])
    open()

    expect(await screen.findByRole('heading', { level: 2, name: 'Tarefas à sua espera · 1' })).toBeInTheDocument()
    const item = within(screen.getByRole('region', { name: /Tarefas à sua espera/ })).getByRole('listitem')
    expect(within(item).getByText('Corrigir pedido · Ajudas de custo')).toBeInTheDocument()
    expect(within(item).getByText('Devolvido para correção')).toBeInTheDocument()
    expect(within(item).getByText('AC-2026-0147 · devolvido por Rui Matos, Chefe de Divisão')).toBeInTheDocument()
    expect(within(item).getByText('Motivos: Preenchido incorretamente; Falta documento comprovativo.')).toBeInTheDocument()
  })

  it('«Corrigir» opens the request to correct it', async () => {
    vi.mocked(api.listInbox).mockResolvedValue([returnedBy('Rui Matos, Chefe de Divisão', ['Preenchido incorretamente'])])
    open()

    await userEvent.click(await screen.findByRole('link', { name: 'Corrigir o pedido AC-2026-0147' }))

    expect(screen.getByText('Chegou a /pedidos/AC-2026-0147/corrigir')).toBeInTheDocument()
  })

  it('says so when the inbox could not be read', async () => {
    vi.mocked(api.listInbox).mockRejectedValue(new Error('GET /api/engine/inbox answered 500'))
    open()

    expect(await screen.findByText(/Não foi possível ler as tarefas\./)).toHaveAttribute('role', 'alert')
    expect(screen.queryByText(/Não tem tarefas à sua espera/)).not.toBeInTheDocument()
  })
})
