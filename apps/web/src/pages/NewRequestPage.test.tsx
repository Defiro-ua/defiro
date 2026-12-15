import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Outlet, Route, Routes, useLocation } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import * as api from '../api/newRequests'
import type { Profile } from '../api/session'
import { NewRequestPage } from './NewRequestPage'

vi.mock('../api/newRequests')

const ana: Profile = {
  name: 'Ana Ferreira',
  unit: 'Divisão de Obras Municipais',
  jobTitle: 'Técnica Superior',
  manager: 'Rui Matos',
  menu: ['new-request', 'inbox'],
}

const ajudas: api.Startable = {
  workflow: 'w1',
  name: 'Ajudas de custo',
  path: ['Pedido', 'Validação da chefia', 'Verificação financeira', 'Validação final'],
  days: 15,
}
const material: api.Startable = { workflow: 'w2', name: 'Requisição de material', path: ['Pedido', 'Validação da chefia'], days: 0 }

function Address() {
  const { pathname } = useLocation()
  return <p>Chegou a {pathname}</p>
}

function open() {
  render(
    <MemoryRouter initialEntries={['/novo-pedido']}>
      <Routes>
        <Route element={<Outlet context={ana} />}>
          <Route path="/novo-pedido" element={<NewRequestPage />} />
        </Route>
        <Route path="*" element={<Address />} />
      </Routes>
    </MemoryRouter>,
  )
}

afterEach(() => vi.resetAllMocks())

describe('«Novo pedido»', () => {
  it('lists the workflows the person may start, with their path and how long they take', async () => {
    vi.mocked(api.listStartable).mockResolvedValue([ajudas, material])
    open()

    expect(await screen.findByRole('heading', { level: 2, name: 'Procedimentos que pode iniciar · 2' })).toBeInTheDocument()
    const card = screen.getByRole('article', { name: 'Ajudas de custo' })
    expect(card).toHaveTextContent('Percurso:Pedido → Validação da chefia → Verificação financeira → Validação final · até 15 dias úteis no total')
    expect(screen.getByRole('article', { name: 'Requisição de material' })).toHaveTextContent('Percurso:Pedido → Validação da chefia')
    expect(screen.getByRole('article', { name: 'Requisição de material' })).not.toHaveTextContent('dias úteis')
  })

  it('shows a total of one working day in the singular', async () => {
    vi.mocked(api.listStartable).mockResolvedValue([{ ...material, days: 1 }])
    open()

    expect(await screen.findByRole('article', { name: material.name })).toHaveTextContent('até 1 dia útil no total')
  })

  it('starts a request and opens its form', async () => {
    vi.mocked(api.listStartable).mockResolvedValue([ajudas])
    vi.mocked(api.startRequest).mockResolvedValue({ started: true, reference: 'AC-2026-0147' })
    open()

    const card = await screen.findByRole('article', { name: 'Ajudas de custo' })
    await userEvent.click(within(card).getByRole('button', { name: 'Iniciar pedido de Ajudas de custo' }))

    expect(api.startRequest).toHaveBeenCalledWith('w1')
    expect(await screen.findByText('Chegou a /novo-pedido/AC-2026-0147')).toBeInTheDocument()
  })

  it('says so when the person may no longer start it', async () => {
    vi.mocked(api.listStartable).mockResolvedValue([ajudas])
    vi.mocked(api.startRequest).mockResolvedValue({ started: false, status: 403 })
    open()

    await userEvent.click(await screen.findByRole('button', { name: 'Iniciar pedido de Ajudas de custo' }))

    expect(await screen.findByText('Não pode iniciar este pedido')).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 1, name: 'Novo pedido' })).toBeInTheDocument()
  })

  it('says when there is nothing the person may start', async () => {
    vi.mocked(api.listStartable).mockResolvedValue([])
    open()

    expect(await screen.findByText('Ainda não há procedimentos que possa iniciar.')).toBeInTheDocument()
  })

  it('says so when the list cannot be read', async () => {
    vi.mocked(api.listStartable).mockRejectedValue(new Error('GET /api/engine/workflows answered 500'))
    open()

    expect(await screen.findByRole('alert')).toHaveTextContent('Não foi possível ler os procedimentos')
  })
})
