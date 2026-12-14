import { cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Outlet, Route, Routes, useLocation } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as api from '../api/designer'
import type { StoredDraft } from '../api/designer'
import type { Profile } from '../api/session'
import type { Field, Step } from '../designer/draft'
import { DesignerPage } from './DesignerPage'
import { WorkflowsPage } from './WorkflowsPage'

vi.mock('../api/designer')

const submission = { name: 'submission', version: '0.1.0' }
const review = { name: 'review', version: '0.1.0' }
const finalValidation = { name: 'final-validation', version: '0.1.0' }
const decisions = ['approved', 'returned', 'rejected']

const material: Field = { id: 'material', label: 'Material pedido', type: 'short-text', required: true, options: [] }

const request: Step = {
  id: 'pedido',
  plugin: submission,
  name: 'Pedido',
  handledBy: 'Todos os trabalhadores',
  deadline: null,
  returnReasons: [],
  rejectReasons: [],
  fields: [material],
}

const reviewStep = (id: string, name: string): Step => ({
  id,
  plugin: review,
  name,
  handledBy: 'Chefias da unidade do requerente',
  deadline: 5,
  returnReasons: ['Preenchido incorretamente'],
  rejectReasons: ['Pedido não autorizado'],
  fields: [],
})

const stored = (name: string, ...steps: Step[]): StoredDraft => ({
  id: 'd1',
  revision: 1,
  name,
  steps: [request, ...steps],
  publishedVersion: null,
  publishedBy: null,
  publishedAt: null,
})

const sofia: Profile = {
  name: 'Sofia Almeida',
  unit: 'Modernização Administrativa',
  jobTitle: 'Gestora de workflows',
  manager: 'Rui Matos',
  menu: ['create-workflow', 'new-request', 'inbox', 'workflows'],
}

function Arrived() {
  const location = useLocation()
  const notice = (location.state as { notice?: { titulo: string } } | null)?.notice
  return <p>Chegou a {location.pathname + (notice ? ` com «${notice.titulo}»` : '')}</p>
}

function open(at: string, profile: Profile = sofia) {
  render(
    <MemoryRouter initialEntries={[at]}>
      <Routes>
        <Route element={<Outlet context={profile} />}>
          <Route path="/workflows/criar" element={<DesignerPage />} />
          <Route path="/workflows/criar/:id" element={<DesignerPage />} />
        </Route>
        <Route path="*" element={<Arrived />} />
      </Routes>
    </MemoryRouter>,
  )
  return userEvent.setup()
}

const question = () => screen.findByRole('heading', { level: 2 })
const goOn = (user: ReturnType<typeof userEvent.setup>) =>
  user.click(screen.getByRole('button', { name: /^(Continuar|Rever o workflow|Guardar o passo|Guardar e voltar)/ }))

// Not the prototype's list: the cards must be the Designer's, from the organization's directory (UC05)
const organization = [
  { name: 'Divisão de Urbanismo', note: 'Grupo da organização' },
  { name: 'Divisão Financeira', note: 'Grupo da organização' },
]

beforeEach(() => {
  vi.mocked(api.listGroups).mockResolvedValue({
    requesters: [{ name: 'Todos os trabalhadores', note: 'Todas as pessoas da organização' }, ...organization],
    handlers: [{ name: 'Chefias da unidade do requerente', note: 'Calculado a partir da unidade de quem faz o pedido' }, ...organization],
  })
  vi.mocked(api.listStepTypes).mockResolvedValue([
    { ...submission, outcomes: ['submitted'] },
    { ...review, outcomes: decisions },
    { ...finalValidation, outcomes: decisions },
  ])
  vi.mocked(api.saveDraft).mockImplementation(async (id, draft) => ({ ...stored(''), ...draft, id }))
  vi.mocked(api.listDrafts).mockResolvedValue([])
})

// Unmount before the mocks are reset: a page still mounted can load the other drafts after the reset, and fail
afterEach(() => {
  cleanup()
  vi.resetAllMocks()
})

describe('creating a workflow', () => {
  it('explains why the request deadline was removed when opening an old file for review', async () => {
    const draft = stored('Ajudas de custo', reviewStep('a', 'Validação da chefia'))
    vi.mocked(api.importDraft).mockResolvedValue({ loaded: true, draft, requestDeadlineRemoved: true, requestMarkRemoved: false })
    vi.mocked(api.loadDraft).mockResolvedValue(draft)
    const user = userEvent.setup()
    render(
      <MemoryRouter initialEntries={['/workflows']}>
        <Routes>
          <Route element={<Outlet context={sofia} />}>
            <Route path="/workflows" element={<WorkflowsPage />} />
            <Route path="/workflows/criar/:id" element={<DesignerPage />} />
          </Route>
        </Routes>
      </MemoryRouter>,
    )

    await user.upload(await screen.findByLabelText('Carregar ficheiro'), new File(['{}'], 'antigo.json', { type: 'application/json' }))

    expect(await screen.findByText('O prazo do passo «Pedido» foi removido.')).toBeVisible()
    expect(screen.getByText(/Prazo total: 5 dias úteis/)).toBeVisible()
  })

  /** Loads a file in «Workflows», as the server answered it, and opens its draft on «Rever e criar» */
  async function loadFile(removed: { requestDeadlineRemoved: boolean; requestMarkRemoved: boolean }) {
    const draft = stored('Ajudas de custo', reviewStep('a', 'Verificação financeira'))
    vi.mocked(api.importDraft).mockResolvedValue({ loaded: true, draft, ...removed })
    vi.mocked(api.loadDraft).mockResolvedValue(draft)
    const user = userEvent.setup()
    render(
      <MemoryRouter initialEntries={['/workflows']}>
        <Routes>
          <Route element={<Outlet context={sofia} />}>
            <Route path="/workflows" element={<WorkflowsPage />} />
            <Route path="/workflows/criar/:id" element={<DesignerPage />} />
          </Route>
        </Routes>
      </MemoryRouter>,
    )
    await user.upload(await screen.findByLabelText('Carregar ficheiro'), new File(['{}'], 'editado.json', { type: 'application/json' }))
  }

  it('explains why the request lost its mark when opening a file for review', async () => {
    await loadFile({ requestDeadlineRemoved: false, requestMarkRemoved: true })

    expect(await screen.findByText('A marca «Vê o NIF e o IBAN por inteiro» foi removida do passo «Pedido».')).toBeVisible()
    expect(screen.getByText('Quem faz o pedido vê sempre o NIF e o IBAN por inteiro. Só se marca um passo que trata o pedido.')).toBeVisible()
  })

  it('explains both when the request lost its deadline and its mark', async () => {
    await loadFile({ requestDeadlineRemoved: true, requestMarkRemoved: true })

    expect(await screen.findByText('O prazo e a marca «Vê o NIF e o IBAN por inteiro» foram removidos do passo «Pedido».')).toBeVisible()
    expect(screen.getByText('Só os passos de revisão e validação têm prazo, e quem faz o pedido vê sempre o NIF e o IBAN por inteiro.')).toBeVisible()
  })

  it('starts a draft and opens it on the name, the first of five screens', async () => {
    vi.mocked(api.startDraft).mockResolvedValue(stored(''))
    vi.mocked(api.loadDraft).mockResolvedValue(stored(''))
    open('/workflows/criar')

    expect(await question()).toHaveTextContent('Como se chama o workflow?')
    expect(screen.getByText('Passo 1 de 5')).toBeInTheDocument()
    expect(api.startDraft).toHaveBeenCalledWith('')
    expect(api.loadDraft).toHaveBeenCalledWith('d1')
  })

  it('does not move on without a name, and says why next to the field', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored(''))
    const user = open('/workflows/criar/d1')
    await question()

    await goOn(user)

    expect(screen.getByLabelText(/Nome do workflow/)).toHaveAccessibleDescription(/Dê um nome ao workflow\./)
    expect(screen.getByRole('alert')).toHaveTextContent('Para continuar, corrija o que está assinalado.')
    expect(api.saveDraft).not.toHaveBeenCalled()
  })

  it('saves each answer on the way, and «Anterior» goes back without losing it', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored(''))
    const user = open('/workflows/criar/d1')
    await user.type(await screen.findByLabelText(/Nome do workflow/), 'Ajudas de custo')

    await goOn(user)

    expect(await question()).toHaveTextContent('Quem pode fazer este pedido?')
    expect(screen.getByText('Passo 2 de 5')).toBeInTheDocument()
    expect(api.saveDraft).toHaveBeenCalledWith('d1', expect.objectContaining({ name: 'Ajudas de custo' }))
    await user.click(screen.getByRole('button', { name: 'Anterior' }))
    expect(await screen.findByLabelText(/Nome do workflow/)).toHaveValue('Ajudas de custo')
  })

  it('asks the questions of a new review step, then goes back to the path', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo'))
    const user = open('/workflows/criar/d1?ecra=percurso')
    expect(await question()).toHaveTextContent('O percurso está completo?')

    await user.click(screen.getByRole('button', { name: /^Revisão/ }))
    expect(await question()).toHaveTextContent('Como se chama o passo 2 e quem o trata?')
    expect(screen.getByText('Passo 3 de 5')).toBeInTheDocument()
    const name = screen.getByLabelText(/Nome do passo/)
    await user.clear(name)
    await user.type(name, 'Validação da chefia')
    await user.click(screen.getByLabelText(/Chefias da unidade do requerente/))
    await goOn(user)

    expect(await question()).toHaveTextContent('Em quanto tempo tem de ser tratado «Validação da chefia»?')
    await user.type(screen.getByLabelText(/Prazo legal/), '200')
    await goOn(user)
    expect(screen.getByLabelText(/Prazo legal/)).toHaveAccessibleDescription(/o prazo legal tem de ser de 1 a 90 dias úteis/)
    await user.clear(screen.getByLabelText(/Prazo legal/))
    await user.type(screen.getByLabelText(/Prazo legal/), '5')
    await goOn(user)

    expect(await question()).toHaveTextContent('Porque pode «Validação da chefia» devolver ou rejeitar o pedido?')
    await goOn(user)

    expect(await question()).toHaveTextContent('O que pede «Validação da chefia» a quem revê?')
    await goOn(user)

    expect(await question()).toHaveTextContent('O percurso está completo?')
    const path = screen.getByRole('list', { name: 'Passos do percurso' })
    expect(
      within(path)
        .getAllByRole('heading')
        .map((h) => h.textContent),
    ).toEqual(['Passo 1: Pedido', 'Passo 2: Validação da chefia'])
    expect(screen.getByText(/Prazo total: 5 dias úteis/)).toBeInTheDocument()
  })

  it('keeps return and reject reasons in their own lists, and asks each a name', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo', reviewStep('a', 'Validação da chefia')))
    const user = open('/workflows/criar/d1?ecra=pm:a')
    await question()

    await user.click(screen.getByRole('button', { name: 'Acrescentar motivo para rejeitar' }))
    await user.click(screen.getByRole('button', { name: 'Remover o motivo «Preenchido incorretamente»' }))
    await goOn(user)

    expect(screen.getByLabelText('Motivo para rejeitar 2')).toHaveAccessibleDescription(/dê um nome ao motivo de rejeição 2/)
    expect(screen.getByText('Sem motivos para devolver: neste passo não se pode devolver o pedido.')).toBeInTheDocument()
    await user.type(screen.getByLabelText('Motivo para rejeitar 2'), 'Fora de prazo')
    await goOn(user)

    expect(api.saveDraft).toHaveBeenLastCalledWith(
      'd1',
      expect.objectContaining({ steps: [request, expect.objectContaining({ returnReasons: [], rejectReasons: ['Pedido não autorizado', 'Fora de prazo'] })] }),
    )
  })

  it('moves and removes review steps, and keeps one final validation, last', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo', reviewStep('a', 'Validação da chefia'), reviewStep('b', 'Verificação financeira')))
    const user = open('/workflows/criar/d1?ecra=percurso')
    await question()
    const path = () =>
      within(screen.getByRole('list', { name: 'Passos do percurso' }))
        .getAllByRole('heading')
        .map((h) => h.textContent?.replace(/^Passo \d+: /, ''))

    expect(screen.getByRole('button', { name: 'Mover «Validação da chefia» para cima' })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: 'Mover «Verificação financeira» para cima' }))
    expect(path()).toEqual(['Pedido', 'Verificação financeira', 'Validação da chefia'])
    await user.click(screen.getByRole('button', { name: 'Mover «Verificação financeira» para baixo' }))
    expect(path()).toEqual(['Pedido', 'Validação da chefia', 'Verificação financeira'])
    await user.click(screen.getByRole('button', { name: 'Remover o passo «Verificação financeira»' }))
    expect(path()).toEqual(['Pedido', 'Validação da chefia'])

    await user.click(screen.getByRole('button', { name: /^Validação final/ }))
    expect(await question()).toHaveTextContent('Como se chama o passo 3 e quem o trata?')
    const sofar = screen.getByRole('complementary', { name: 'O percurso até agora' })
    expect(within(sofar).getAllByRole('listitem').at(-1)).toHaveTextContent('Validação final')
    await user.click(screen.getByRole('button', { name: 'Anterior' }))
    expect(await question()).toHaveTextContent('O percurso está completo?')
    expect(screen.queryByRole('button', { name: /^Validação final/ })).not.toBeInTheDocument()
    expect(screen.getByText('Acrescentar uma revisão antes da validação final')).toBeInTheDocument()
  })

  it('does not leave the path while a step is incomplete', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo', { ...reviewStep('a', 'Validação da chefia'), deadline: null }))
    const user = open('/workflows/criar/d1?ecra=percurso')
    await question()

    await goOn(user)

    expect(screen.getByRole('alert')).toHaveTextContent('Para continuar, complete este passo:')
    await user.click(within(screen.getByRole('alert')).getByRole('button', { name: /Completar/ }))
    expect(await question()).toHaveTextContent('Como se chama o passo 2 e quem o trata?')
  })

  it('creates the workflow from the review and shows «Workflow criado» in «Workflows»', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo', reviewStep('a', 'Validação da chefia')))
    vi.mocked(api.publishDraft).mockResolvedValue({ published: true, version: 1 })
    const user = open('/workflows/criar/d1?ecra=rever')
    expect(await question()).toHaveTextContent('Confira o workflow antes de o criar')
    expect(screen.getByText('Passo 5 de 5')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Criar workflow' }))

    expect(await screen.findByText('Chegou a /workflows com «Workflow criado»')).toBeInTheDocument()
    expect(api.saveDraft).toHaveBeenCalled()
    expect(api.publishDraft).toHaveBeenCalledWith('d1')
  })

  it('shows what the Designer refused when publishing', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo', reviewStep('a', 'Validação da chefia')))
    vi.mocked(api.publishDraft).mockResolvedValue({
      published: false,
      problems: [{ field: 'steps', message: 'O caminho começa pelo pedido, e só tem um pedido.' }],
    })
    const user = open('/workflows/criar/d1?ecra=rever')
    await question()

    await user.click(screen.getByRole('button', { name: 'Criar workflow' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Ainda não pode criar o workflow: falta corrigir 1 coisa, assinalada abaixo.')
    expect(screen.getByText('O caminho começa pelo pedido, e só tem um pedido.')).toBeInTheDocument()
  })

  it('goes back to the review after changing a part of it', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo', reviewStep('a', 'Validação da chefia')))
    const user = open('/workflows/criar/d1?ecra=rever')
    await question()

    await user.click(screen.getByRole('button', { name: 'Alterar Nome' }))
    expect(await question()).toHaveTextContent('Como se chama o workflow?')
    await user.click(screen.getByRole('button', { name: 'Guardar e voltar à revisão' }))

    expect(await question()).toHaveTextContent('Confira o workflow antes de o criar')
  })

  it('moves on with Enter, as the screen says, but not from a button', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored(''))
    const user = open('/workflows/criar/d1')
    await user.type(await screen.findByLabelText(/Nome do workflow/), 'Ajudas de custo{Enter}')

    expect(await question()).toHaveTextContent('Quem pode fazer este pedido?')
    screen.getByRole('button', { name: 'Anterior' }).focus()
    await user.keyboard('{Enter}')
    expect(await question()).toHaveTextContent('Como se chama o workflow?')
  })

  it('jumps to the question from the top of the page', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo'))
    const user = open('/workflows/criar/d1')
    await question()

    await user.click(screen.getByRole('link', { name: 'Saltar para a pergunta' }))

    expect(screen.getByRole('heading', { level: 2 })).toHaveFocus()
  })

  it('says so when an answer cannot be saved', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo'))
    vi.mocked(api.saveDraft).mockRejectedValue(new Error('PUT answered 500'))
    const user = open('/workflows/criar/d1')
    await question()

    await goOn(user)

    expect(await screen.findByRole('alert')).toHaveTextContent('Não foi possível guardar o rascunho. Tente outra vez.')
    expect(screen.getByRole('heading', { level: 2 })).toHaveTextContent('Como se chama o workflow?')
  })

  it('says so when the workflow cannot be created, and stays on the review', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo', reviewStep('a', 'Validação da chefia')))
    vi.mocked(api.publishDraft).mockRejectedValue(new Error('POST answered 500'))
    const user = open('/workflows/criar/d1?ecra=rever')
    await question()

    await user.click(screen.getByRole('button', { name: 'Criar workflow' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('Não foi possível criar o workflow. Tente outra vez.')
    await waitFor(() => expect(document.activeElement).toBe(alert))
    expect(screen.getByRole('heading', { level: 2 })).toHaveTextContent('Confira o workflow antes de o criar')
  })

  it('says so when the draft no longer exists', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(null)
    open('/workflows/criar/gone')

    expect(await screen.findByText('Este rascunho já não existe.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Workflows/ })).toHaveAttribute('href', '/workflows')
  })

  it('is only for Workflow Managers', async () => {
    open('/workflows/criar', { ...sofia, menu: ['new-request', 'inbox'] })

    expect(await screen.findByText('Chegou a /caixa-de-tarefas')).toBeInTheDocument()
    await waitFor(() => expect(api.startDraft).not.toHaveBeenCalled())
  })

  it('leaves with «Sair», back to «Workflows»', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo'))
    open('/workflows/criar/d1')
    await question()

    expect(screen.getByRole('link', { name: /Sair/ })).toHaveAttribute('href', '/workflows')
  })
})

const asking = (...fields: Field[]): StoredDraft => {
  const d = stored('Ajudas de custo', reviewStep('a', 'Validação da chefia'))
  return { ...d, steps: [{ ...request, fields }, ...d.steps.slice(1)] }
}
const questionRows = () =>
  within(screen.getByRole('list', { name: 'Campos do formulário' }))
    .getAllByRole('listitem')
    .filter((row) => !row.textContent?.includes('Do perfil'))
const savedFields = () => vi.mocked(api.saveDraft).mock.calls.at(-1)?.[1].steps[0].fields

describe('the request form', () => {
  it('comes after the path, the fourth of five screens', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(asking(material))
    const user = open('/workflows/criar/d1?ecra=percurso')
    await question()

    await goOn(user)

    expect(await question()).toHaveTextContent('Que dados pede ao requerente?')
    expect(screen.getByText('Passo 4 de 5')).toBeInTheDocument()
  })

  it('starts with name, unit and manager from the profile, which cannot be changed', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(asking(material))
    open('/workflows/criar/d1?ecra=campos')
    await question()

    const rows = within(screen.getByRole('list', { name: 'Campos do formulário' })).getAllByRole('listitem')
    expect(rows.slice(0, 3).map((r) => r.textContent)).toEqual([
      expect.stringMatching(/^1Nome.*Do perfil$/),
      expect.stringMatching(/^2Unidade orgânica.*Do perfil$/),
      expect.stringMatching(/^3Chefia direta.*Do perfil$/),
    ])
    rows.slice(0, 3).forEach((row) => expect(within(row).queryByRole('button')).not.toBeInTheDocument())
    expect(rows[3]).toHaveTextContent('Material pedido · obrigatório')
    expect(rows[3]).toHaveTextContent('Texto curto')
    expect(screen.getByText(/vêm do perfil de quem pede, guardado na defiro\./)).toBeInTheDocument()
  })

  it('adds a question on its own screen: its label, its answer type from the cards and whether it is mandatory', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(asking(material))
    const user = open('/workflows/criar/d1?ecra=campos')
    await question()

    await user.click(screen.getByRole('button', { name: 'Acrescentar campo' }))
    expect(await question()).toHaveTextContent('Como é o novo campo?')
    expect(within(screen.getByRole('group', { name: /^Tipo de resposta/ })).getAllByRole('radio')).toHaveLength(10)
    expect(screen.getByRole('radio', { name: /^NIF/ })).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: /^IBAN/ })).toBeInTheDocument()
    await user.type(screen.getByLabelText(/^Rótulo/), 'Transporte')
    await user.click(screen.getByRole('radio', { name: /^Escolha única/ }))
    await user.type(screen.getByLabelText(/^Opções de resposta/), 'Carro próprio{enter}Comboio')
    await user.click(screen.getByRole('checkbox', { name: /^Resposta obrigatória/ }))
    await user.click(screen.getByRole('button', { name: 'Guardar o campo' }))

    expect(await question()).toHaveTextContent('Que dados pede ao requerente?')
    expect(questionRows()[1]).toHaveTextContent('Transporte · obrigatório')
    expect(savedFields()?.[1]).toMatchObject({ label: 'Transporte', type: 'single-choice', required: true, options: ['Carro próprio', 'Comboio'] })
  })

  it('does not save a question with no label or a single choice with one option, and says why', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(asking({ ...material, label: '', type: 'single-choice', options: ['Carro'] }))
    const user = open('/workflows/criar/d1?ecra=campo:material')
    await question()

    await user.click(screen.getByRole('button', { name: 'Guardar o campo' }))

    expect(screen.getByRole('alert')).toHaveTextContent('Para continuar, corrija as 2 coisas assinaladas.')
    expect(screen.getByLabelText(/^Rótulo/)).toHaveAccessibleDescription(/falta o rótulo/)
    expect(screen.getByLabelText(/^Opções de resposta/)).toHaveAccessibleDescription(/faltam opções de resposta/)
    expect(await question()).toHaveTextContent('Como é o novo campo?')
    expect(api.saveDraft).not.toHaveBeenCalled()
  })

  it('flags a question with no label in the list', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(asking(material, { ...material, id: 'q2', label: '' }))
    open('/workflows/criar/d1?ecra=campos')
    await question()

    expect(questionRows()[1]).toHaveTextContent('Campo sem rótulo')
    expect(questionRows()[1]).toHaveTextContent('Falta o rótulo')
  })

  it('moves a question up and removes one', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(asking({ ...material, id: 'a', label: 'Local da deslocação' }, { ...material, id: 'b', label: 'Transporte' }))
    const user = open('/workflows/criar/d1?ecra=campos')
    await question()
    expect(screen.getByRole('button', { name: 'Mover «Local da deslocação» para cima' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Mover «Transporte» para baixo' })).toBeDisabled()

    await user.click(screen.getByRole('button', { name: 'Mover «Transporte» para cima' }))
    expect(questionRows().map((r) => r.textContent)).toEqual([expect.stringContaining('Transporte'), expect.stringContaining('Local da deslocação')])
    await user.click(screen.getByRole('button', { name: 'Mover «Local da deslocação» para cima' }))
    await user.click(screen.getByRole('button', { name: 'Remover o campo «Transporte»' }))

    expect(questionRows()).toHaveLength(1)
    expect(questionRows()[0]).toHaveTextContent('Local da deslocação')
  })

  it('opens a question to change it, and «Anterior» goes back to the list', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(asking(material))
    const user = open('/workflows/criar/d1?ecra=campos')
    await question()

    await user.click(screen.getByRole('button', { name: 'Alterar Material pedido' }))
    expect(await question()).toHaveTextContent('Como é o campo «Material pedido»?')
    await user.click(screen.getByRole('button', { name: 'Anterior' }))

    expect(await question()).toHaveTextContent('Que dados pede ao requerente?')
  })

  it('does not move on without a question for the requester', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(asking())
    const user = open('/workflows/criar/d1?ecra=campos')
    await question()

    await goOn(user)

    expect(screen.getByRole('alert')).toHaveTextContent('Formulário do pedido: ainda não tem perguntas para quem faz o pedido')
    expect(await question()).toHaveTextContent('Que dados pede ao requerente?')
  })

  it('is part of the review', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(asking(material, { ...material, id: 'q2', label: 'Justificação', type: 'long-text', required: false }))
    const user = open('/workflows/criar/d1?ecra=rever')
    await question()

    const form = screen.getByRole('region', { name: 'Formulário do pedido' })
    expect(form).toHaveTextContent('Material pedidoTexto curto · obrigatório')
    expect(form).toHaveTextContent('JustificaçãoTexto longo · opcional')
    await user.click(within(form).getByRole('button', { name: 'Alterar Formulário do pedido' }))
    expect(await question()).toHaveTextContent('Que dados pede ao requerente?')
  })
})

const on = (screen: string | null, id: string, more: Partial<Field> = {}): Field => ({ ...material, id, label: id, screen, ...more })
const formList = () => screen.getByRole('list', { name: 'Campos do formulário' })
const screenTitles = () =>
  within(formList())
    .queryAllByRole('heading')
    .map((h) => h.textContent)
const rowsOn = (title: string) => questionRows().filter((row) => row.dataset.screen === title)
const travel = () => asking(on('Dados', 'NIF', { type: 'nif' }), on('Dados', 'IBAN', { type: 'iban' }), on('Datas', 'Partida', { type: 'date-time' }))

describe('the screens of the request form (#95)', () => {
  it('shows the questions in screens, each under its title, with the profile on the first', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(travel())
    open('/workflows/criar/d1?ecra=campos')
    await question()

    expect(screenTitles()).toEqual(['Ecrã 1: Dados', 'Ecrã 2: Datas'])
    expect(rowsOn('Dados').map((r) => r.textContent)).toEqual([expect.stringContaining('NIF'), expect.stringContaining('IBAN')])
    expect(rowsOn('Datas')).toHaveLength(1)
    const rows = within(formList()).getAllByRole('listitem')
    expect(rows[0]).toHaveTextContent('Nome')
    expect(rows[0].dataset.screen).toBe('Dados')
  })

  it('moves a screen up with its questions', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(travel())
    const user = open('/workflows/criar/d1?ecra=campos')
    await question()
    expect(screen.getByRole('button', { name: 'Mover o ecrã «Dados» para cima' })).toBeDisabled()

    await user.click(screen.getByRole('button', { name: 'Mover o ecrã «Datas» para cima' }))

    expect(screenTitles()).toEqual(['Ecrã 1: Datas', 'Ecrã 2: Dados'])
    expect(questionRows().map((r) => r.dataset.screen)).toEqual(['Datas', 'Dados', 'Dados'])
  })

  it('renames a screen', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(travel())
    const user = open('/workflows/criar/d1?ecra=campos')
    await question()

    await user.click(screen.getByRole('button', { name: 'Mudar o nome do ecrã «Datas»' }))
    const title = screen.getByLabelText('Título do ecrã «Datas»')
    await user.clear(title)
    await user.type(title, 'Datas da deslocação')
    await user.click(screen.getByRole('button', { name: 'Guardar o título' }))

    expect(screenTitles()).toEqual(['Ecrã 1: Dados', 'Ecrã 2: Datas da deslocação'])
  })

  it('does not rename a screen to nothing', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(travel())
    const user = open('/workflows/criar/d1?ecra=campos')
    await question()

    await user.click(screen.getByRole('button', { name: 'Mudar o nome do ecrã «Datas»' }))
    await user.clear(screen.getByLabelText('Título do ecrã «Datas»'))
    await user.click(screen.getByRole('button', { name: 'Guardar o título' }))

    expect(screen.getByLabelText('Título do ecrã «Datas»')).toHaveAccessibleDescription(/Escreva o título do ecrã/)
    await user.click(screen.getByRole('button', { name: 'Cancelar' }))
    expect(screenTitles()).toEqual(['Ecrã 1: Dados', 'Ecrã 2: Datas'])
  })

  it('chooses the screen of a question on its own screen', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(travel())
    const user = open('/workflows/criar/d1?ecra=campo:Partida')
    await question()
    const where = screen.getByLabelText(/^Ecrã/)
    expect(where).toHaveValue('Datas')

    await user.clear(where)
    await user.type(where, 'Dados')
    await user.click(screen.getByRole('button', { name: 'Guardar o campo' }))

    expect(await question()).toHaveTextContent('Que dados pede ao requerente?')
    expect(savedFields()?.map((f) => [f.label, f.screen])).toEqual([
      ['NIF', 'Dados'],
      ['IBAN', 'Dados'],
      ['Partida', 'Dados'],
    ])
  })

  it('moves a question to the screen typed only once she leaves the field, not while she types', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(
      asking(on('Dados', 'NIF', { type: 'nif' }), on('Datas', 'Partida', { type: 'date' }), on('Transporte', 'Meio'), on(null, 'Nota')),
    )
    const user = open('/workflows/criar/d1?ecra=campo:Nota')
    await question()

    await user.type(screen.getByLabelText(/^Ecrã/), 'Dados bancários')
    expect(screen.getByLabelText(/^Ecrã/)).toHaveValue('Dados bancários')
    await user.tab()
    await user.click(screen.getByRole('button', { name: 'Guardar o campo' }))

    expect(await question()).toHaveTextContent('Que dados pede ao requerente?')
    expect(savedFields()?.map((f) => [f.label, f.screen])).toEqual([
      ['NIF', 'Dados'],
      ['Partida', 'Datas'],
      ['Meio', 'Transporte'],
      ['Nota', 'Dados bancários'],
    ])
  })

  it('confirms the screen typed with Enter, and moves on with the next one', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(travel())
    const user = open('/workflows/criar/d1?ecra=campo:Partida')
    await question()

    await user.clear(screen.getByLabelText(/^Ecrã/))
    await user.type(screen.getByLabelText(/^Ecrã/), 'Dados{Enter}')
    expect(screen.getByLabelText(/^Ecrã/)).toHaveValue('Dados')
    expect(api.saveDraft).not.toHaveBeenCalled()
    await user.keyboard('{Enter}')

    expect(await question()).toHaveTextContent('Que dados pede ao requerente?')
    expect(savedFields()?.map((f) => f.screen)).toEqual(['Dados', 'Dados', 'Dados'])
  })

  it('shows the screen of each question in the review', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(travel())
    open('/workflows/criar/d1?ecra=rever')
    await question()

    expect(screen.getByRole('region', { name: 'Formulário do pedido' })).toHaveTextContent('PartidaData e hora · obrigatório · ecrã «Datas»')
  })
})

describe('a period (#95)', () => {
  it('adds two dates on the last screen, the end not before the start', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(travel())
    const user = open('/workflows/criar/d1?ecra=campos')
    await question()

    await user.click(screen.getByRole('button', { name: 'Acrescentar período' }))

    expect(rowsOn('Datas').map((r) => r.textContent)).toEqual([
      expect.stringContaining('Partida'),
      expect.stringMatching(/Início.*Data/),
      expect.stringMatching(/Fim.*Data.*Não pode ser antes de «Início»/),
    ])
  })

  it('offers only dates to a date of a period, and flags a period that is not right', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(asking(on('Ida', 'Partida', { type: 'date' }), on('Volta', 'Regresso', { type: 'date', after: 'Partida' })))
    const user = open('/workflows/criar/d1?ecra=campos')
    await question()
    expect(questionRows()[1]).toHaveTextContent('O período não está certo')

    await user.click(screen.getByRole('button', { name: 'Alterar Regresso' }))

    expect(within(screen.getByRole('group', { name: /^Tipo de resposta/ })).getAllByRole('radio')).toHaveLength(2)
    expect(screen.getByText(/^É o fim de um período: não pode ser antes de «Partida»/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Guardar o campo' }))
    expect(screen.getByText(/o período tem de começar numa data do mesmo tipo/)).toBeInTheDocument()
  })
})

describe('the code of the workflow (#95)', () => {
  it('is on the name screen, from the initials of the name until it is changed', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored(''))
    const user = open('/workflows/criar/d1')
    await question()

    await user.type(screen.getByLabelText(/^Nome do workflow/), 'Ajudas de custo')
    const code = screen.getByLabelText(/^Código/)
    expect(code).toHaveValue('AC')

    await user.clear(code)
    await user.type(code, 'ajc')
    expect(code).toHaveValue('AJC')
  })

  it('is 2 to 4 capital letters, or the name screen says why', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue({ ...stored('Ajudas de custo'), code: 'A' })
    const user = open('/workflows/criar/d1')
    await question()

    await goOn(user)

    expect(screen.getByLabelText(/^Código/)).toHaveAccessibleDescription(/tem de ter de 2 a 4 letras maiúsculas/)
    expect(api.saveDraft).not.toHaveBeenCalled()
  })

  it('says when another workflow already has it, without stopping her', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue({ ...stored('Ajudas de custo'), code: 'AC' })
    vi.mocked(api.listDrafts).mockResolvedValue([
      { ...stored('Apoio ao cidadão'), id: 'd2', code: 'AC', publishedVersion: 1 },
      { ...stored('Ajudas de custo'), code: 'AC', publishedVersion: 1 },
      { ...stored('Arquivo central'), id: 'd3', code: 'AC' },
      { ...stored('Horas extraordinárias'), id: 'd4', code: 'HE', publishedVersion: 2 },
    ])
    const user = open('/workflows/criar/d1')
    await question()

    expect(await screen.findByText(/^O código AC já é de «Apoio ao cidadão»/)).toBeInTheDocument()
    expect(screen.getByLabelText(/^Código/)).toHaveAccessibleDescription(/partilham a numeração/)
    await user.clear(screen.getByLabelText(/^Código/))
    await user.type(screen.getByLabelText(/^Código/), 'AJC')
    expect(screen.queryByText(/^O código .* já é de/)).not.toBeInTheDocument()
    await user.clear(screen.getByLabelText(/^Código/))
    await user.type(screen.getByLabelText(/^Código/), 'HE')
    await goOn(user)
    expect(await question()).toHaveTextContent('Quem pode fazer este pedido?')
  })

  it('is part of the review', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue({ ...asking(material), code: 'AJC' })
    open('/workflows/criar/d1?ecra=rever')
    await question()

    expect(screen.getByRole('region', { name: 'Nome' })).toHaveTextContent('CódigoAJC')
  })
})

const amount: Field = { id: 'amount', label: 'Valor a reembolsar', type: 'number', required: true, options: [] }
const financial = (...fields: Field[]) => stored('Ajudas de custo', { ...reviewStep('a', 'Verificação financeira'), fields })
const reviewerRows = () => within(screen.getByRole('list', { name: 'Campos de «Verificação financeira»' })).getAllByRole('listitem')

describe('the fields of a review step (#92)', () => {
  it('come after its reasons, ask nothing of the profile and can be left empty', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(financial())
    const user = open('/workflows/criar/d1?ecra=pm:a')
    await question()

    await goOn(user)

    expect(await question()).toHaveTextContent('O que pede «Verificação financeira» a quem revê?')
    expect(screen.getByText('Passo 3 de 5')).toBeInTheDocument()
    expect(screen.queryByText('Do perfil')).not.toBeInTheDocument()
    await goOn(user)
    expect(await question()).toHaveTextContent('O percurso está completo?')
  })

  it('adds a field on its own screen and keeps it in the step', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(financial())
    const user = open('/workflows/criar/d1?ecra=pf:a')
    await question()

    await user.click(screen.getByRole('button', { name: 'Acrescentar campo' }))
    expect(await question()).toHaveTextContent('Como é o novo campo?')
    expect(screen.getByText('«Verificação financeira»: campos')).toBeInTheDocument()
    await user.type(screen.getByLabelText(/^Rótulo/), 'Valor a reembolsar')
    await user.click(screen.getByRole('radio', { name: /^Número/ }))
    await user.click(screen.getByRole('checkbox', { name: /^Resposta obrigatória/ }))
    await user.click(screen.getByRole('button', { name: 'Guardar o campo' }))

    expect(await question()).toHaveTextContent('O que pede «Verificação financeira» a quem revê?')
    expect(reviewerRows()[0]).toHaveTextContent('Valor a reembolsar · obrigatório')
    const saved = vi.mocked(api.saveDraft).mock.calls.at(-1)?.[1]
    expect(saved?.steps[1].fields).toEqual([expect.objectContaining({ label: 'Valor a reembolsar', type: 'number', required: true })])
    expect(saved?.steps[0].fields).toEqual([material])
  })

  it('opens a field to change it, and «Anterior» goes back to the step', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(financial(amount))
    const user = open('/workflows/criar/d1?ecra=pf:a')
    await question()

    await user.click(screen.getByRole('button', { name: 'Alterar Valor a reembolsar' }))
    expect(await question()).toHaveTextContent('Como é o campo «Valor a reembolsar»?')
    await user.click(screen.getByRole('button', { name: 'Anterior' }))

    expect(await question()).toHaveTextContent('O que pede «Verificação financeira» a quem revê?')
  })

  it('do not move on with a field with no label, and say why', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(financial({ ...amount, label: '' }))
    const user = open('/workflows/criar/d1?ecra=pf:a')
    await question()

    expect(reviewerRows()[0]).toHaveTextContent('Falta o rótulo')
    await goOn(user)

    expect(screen.getByRole('alert')).toHaveTextContent('Passo 2 («Verificação financeira»), campo 1: falta o rótulo.')
    expect(await question()).toHaveTextContent('O que pede «Verificação financeira» a quem revê?')
    expect(api.saveDraft).not.toHaveBeenCalled()
  })

  it('leave the step incomplete in the path while a field is wrong', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(financial({ ...amount, label: '' }))
    open('/workflows/criar/d1?ecra=percurso')
    await question()

    expect(screen.getByRole('article', { name: /Verificação financeira$/ })).toHaveTextContent('Por completar')
  })

  it('are shown in the path and in the review', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(financial(amount))
    const user = open('/workflows/criar/d1?ecra=percurso')
    await question()

    expect(screen.getByRole('article', { name: /Verificação financeira$/ })).toHaveTextContent('CamposValor a reembolsar')
    await goOn(user)
    expect(await question()).toHaveTextContent('Que dados pede ao requerente?')
    await goOn(user)
    expect(await question()).toHaveTextContent('Confira o workflow antes de o criar')
    expect(screen.getByRole('region', { name: 'Percurso' })).toHaveTextContent('campos: Valor a reembolsar')
  })

  it('go back to the path when changing a step from it', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(financial(amount))
    const user = open('/workflows/criar/d1?ecra=percurso')
    await question()

    await user.click(screen.getByRole('button', { name: 'Alterar o passo Verificação financeira' }))
    await goOn(user)
    await goOn(user)
    await goOn(user)
    expect(await question()).toHaveTextContent('O que pede «Verificação financeira» a quem revê?')
    expect(screen.getByRole('button', { name: 'Guardar o passo' })).toBeInTheDocument()
    await goOn(user)

    expect(await question()).toHaveTextContent('O percurso está completo?')
  })
})

describe('who handles each step', () => {
  const cards = (group: RegExp) => within(screen.getByRole('group', { name: group })).getAllByRole('radio')
  const names = (radios: HTMLElement[]) => radios.map((r) => r.closest('label')?.textContent)

  it('offers everyone, or the groups and units of the organization, to make the request', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo'))
    open('/workflows/criar/d1?ecra=quem')
    await question()

    expect(names(cards(/^Quem pode fazer o pedido/))).toEqual([
      'Todos os trabalhadores Todas as pessoas da organização',
      'Divisão de Urbanismo Grupo da organização',
      'Divisão Financeira Grupo da organização',
    ])
  })

  it("offers the requester's managers, or the groups and units of the organization, to handle a step", async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo', reviewStep('a', 'Validação da chefia')))
    open('/workflows/criar/d1?ecra=pn:a')
    await question()

    expect(names(cards(/^Quem trata este passo/))).toEqual([
      'Chefias da unidade do requerente Calculado a partir da unidade de quem faz o pedido',
      'Divisão de Urbanismo Grupo da organização',
      'Divisão Financeira Grupo da organização',
    ])
    expect(screen.getByRole('radio', { name: /^Chefias da unidade do requerente/ })).toBeChecked()
    expect(screen.getByText('Os grupos são os da organização, guardados na defiro.')).toBeInTheDocument()
  })

  it('asks whether the step sees the NIF and the IBAN in full, unmarked to start with, and saves the answer on moving on', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo', reviewStep('a', 'Verificação financeira')))
    const user = open('/workflows/criar/d1?ecra=pn:a')
    await question()
    const inFull = screen.getByRole('checkbox', { name: /^Vê o NIF e o IBAN por inteiro/ })
    expect(inFull).not.toBeChecked()
    expect(inFull).toHaveAccessibleDescription(/Nos outros passos aparecem escondidos, por exemplo PT50 •••• 9015 4\. Quem faz o pedido vê sempre os seus\./)

    await user.click(inFull)
    expect(inFull).toBeChecked()
    await goOn(user)

    expect(await question()).toHaveTextContent('Em quanto tempo tem de ser tratado «Verificação financeira»?')
    expect(vi.mocked(api.saveDraft).mock.calls.at(-1)?.[1].steps[1].seesProtectedFields).toBe(true)
  })

  it('says in the review which steps see the NIF and the IBAN in full', async () => {
    const steps = [reviewStep('a', 'Validação da chefia'), { ...reviewStep('b', 'Verificação financeira'), seesProtectedFields: true }]
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo', ...steps))
    open('/workflows/criar/d1?ecra=rever')
    await question()

    const said = screen.getAllByText(/vê o NIF e o IBAN por inteiro/)
    expect(said).toHaveLength(1)
    expect(said[0].previousElementSibling).toHaveTextContent('3. Verificação financeira')
  })

  it('says so when the groups cannot be read', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo'))
    vi.mocked(api.listGroups).mockRejectedValue(new Error('GET answered 500'))
    open('/workflows/criar/d1')

    expect(await screen.findByRole('alert')).toHaveTextContent('Não foi possível abrir o rascunho.')
  })
})

describe('the legal deadline of a step', () => {
  const help = /De 1 a 90 dias úteis/
  const missing = 'Passo 2 («Validação da chefia»): indique o prazo legal, de 1 a 90 dias úteis.'
  const outOfRange = 'Passo 2 («Validação da chefia»): o prazo legal tem de ser de 1 a 90 dias úteis.'
  const anyError = /indique o prazo legal|o prazo legal tem de ser/
  const wholePath = /o percurso todo pode demorar/

  async function openDeadline(deadline: number | null = null) {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo', { ...reviewStep('a', 'Validação da chefia'), deadline }))
    const user = open('/workflows/criar/d1?ecra=pp:a')
    return { user, field: await screen.findByLabelText(/Prazo legal/) }
  }

  it('says what it takes before anything is typed', async () => {
    const { field } = await openDeadline()

    expect(field).toHaveAccessibleDescription(help)
  })

  it('has no error while it is empty and nobody tried to move on', async () => {
    const { field } = await openDeadline()

    expect(field).not.toHaveAccessibleDescription(anyError)
  })

  it.each(['0', '91', '200'])('says %s is out of range while typing, before leaving the field or moving on', async (days) => {
    const { user, field } = await openDeadline()

    await user.type(field, days)

    expect(field).toHaveAccessibleDescription(expect.stringContaining(outOfRange))
    expect(field).toHaveFocus()
  })

  it.each(['-5', '1,5', '1.5', '1e2', '10.5', '0900'])('does not turn a pasted %s into a different deadline', async (value) => {
    const { user, field } = await openDeadline()
    await user.click(field)
    await user.paste(value)

    expect(field).toHaveValue(value)
    expect(field).toHaveAttribute('aria-invalid', 'true')
    expect(field).toHaveAccessibleDescription(/1 a 90 dias úteis/)
    expect(screen.getByRole('alert')).toHaveTextContent(/1 a 90 dias úteis/)
    expect(document.body).not.toHaveTextContent(wholePath)
    await goOn(user)
    expect(field).toBeInTheDocument()
    expect(api.saveDraft).not.toHaveBeenCalled()
  })

  it('keeps a typed decimal visible until corrected and saves only the corrected integer', async () => {
    const { user, field } = await openDeadline()
    await user.type(field, '1,5')
    expect(field).toHaveValue('1,5')
    expect(field).toHaveAccessibleDescription(/número inteiro/)
    await user.type(field, '{Backspace}{Backspace}')
    expect(field).toHaveValue('1')
    expect(field).not.toHaveAttribute('aria-invalid', 'true')
    await goOn(user)
    expect(vi.mocked(api.saveDraft).mock.calls[0][1].steps[1].deadline).toBe(1)
  })

  it.each(['1', '90'])('has no error while typing %s, an end of the range', async (days) => {
    const { user, field } = await openDeadline()

    await user.type(field, days)

    expect(field).not.toHaveAccessibleDescription(anyError)
  })

  it('takes the error away as soon as the value is corrected', async () => {
    const { user, field } = await openDeadline()
    await user.type(field, '200')
    expect(field).toHaveAccessibleDescription(expect.stringContaining(outOfRange))

    await user.type(field, '{Backspace}')

    expect(field).not.toHaveAccessibleDescription(anyError)
  })

  it('takes the error away when the value is emptied, as an empty field is not out of range', async () => {
    const { user, field } = await openDeadline()
    await user.type(field, '200')
    expect(field).toHaveAccessibleDescription(expect.stringContaining(outOfRange))

    await user.clear(field)

    expect(field).not.toHaveAccessibleDescription(anyError)
  })

  it('does not ask for a deadline that was emptied until trying to move on', async () => {
    const { user, field } = await openDeadline(5)

    await user.clear(field)

    expect(field).not.toHaveAccessibleDescription(anyError)
  })

  it('asks for the deadline when trying to move on without one, and stays', async () => {
    const { user, field } = await openDeadline()

    await goOn(user)

    expect(field).toHaveAccessibleDescription(expect.stringContaining(missing))
    expect(await question()).toHaveTextContent('Em quanto tempo tem de ser tratado «Validação da chefia»?')
    expect(api.saveDraft).not.toHaveBeenCalled()
  })

  it('says a value is out of range while typing after trying to move on without one', async () => {
    const { user, field } = await openDeadline()
    await goOn(user)

    await user.type(field, '91')

    expect(field).toHaveAccessibleDescription(expect.stringContaining(outOfRange))
  })

  it('does not move on with a value out of range', async () => {
    const { user, field } = await openDeadline()
    await user.type(field, '91')

    await goOn(user)

    expect(await question()).toHaveTextContent('Em quanto tempo tem de ser tratado «Validação da chefia»?')
    expect(api.saveDraft).not.toHaveBeenCalled()
  })

  it('announces that the value is out of range as soon as it is, and not before', async () => {
    const { user, field } = await openDeadline()
    await user.type(field, '9')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()

    await user.type(field, '1')

    expect(screen.getByRole('alert')).toHaveTextContent(outOfRange)
  })

  it('says how long the whole path can take with a valid deadline', async () => {
    const { user, field } = await openDeadline()

    await user.type(field, '5')

    expect(document.body).toHaveTextContent('Com este prazo, o percurso todo pode demorar até 5 dias úteis.')
  })

  it('uses the singular for a deadline of one working day while editing', async () => {
    const { user, field } = await openDeadline()
    await user.type(field, '1')

    expect(field).toHaveAccessibleDescription(/dia útil$/)
    expect(document.body).toHaveTextContent('Com este prazo, o percurso todo pode demorar até 1 dia útil.')
  })

  it('uses the singular for both the step and the total in the summary', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo', { ...reviewStep('a', 'Validação da chefia'), deadline: 1 }))
    open('/workflows/criar/d1?ecra=rever')

    expect(await question()).toHaveTextContent('Confira o workflow antes de o criar')
    expect(document.body).toHaveTextContent('Prazo total: 1 dia útil.')
    expect(document.body).toHaveTextContent('Chefias da unidade do requerente · 1 dia útil')
  })

  it.each(['0', '91'])('does not say how long the whole path can take with %s, out of range', async (days) => {
    const { user, field } = await openDeadline(5)
    expect(document.body).toHaveTextContent(wholePath)

    await user.clear(field)
    await user.type(field, days)

    expect(document.body).not.toHaveTextContent(wholePath)
  })

  it('says again how long the whole path can take once the value is corrected', async () => {
    const { user, field } = await openDeadline()
    await user.type(field, '200')
    expect(document.body).not.toHaveTextContent(wholePath)

    await user.type(field, '{Backspace}')

    expect(document.body).toHaveTextContent('Com este prazo, o percurso todo pode demorar até 20 dias úteis.')
  })

  it.each(['0', '91'])('marks the field invalid while typing %s, out of range', async (days) => {
    const { user, field } = await openDeadline()

    await user.type(field, days)

    expect(field).toHaveAttribute('aria-invalid', 'true')
  })

  it.each(['1', '90'])('does not mark the field invalid with %s, an end of the range', async (days) => {
    const { user, field } = await openDeadline()

    await user.type(field, days)

    expect(field).not.toHaveAttribute('aria-invalid', 'true')
  })

  it('no longer marks the field invalid once the value is corrected', async () => {
    const { user, field } = await openDeadline()
    await user.type(field, '200')
    expect(field).toHaveAttribute('aria-invalid', 'true')

    await user.type(field, '{Backspace}')

    expect(field).not.toHaveAttribute('aria-invalid', 'true')
  })

  it('no longer marks the field invalid when it is emptied before trying to move on', async () => {
    const { user, field } = await openDeadline()
    await user.type(field, '200')
    expect(field).toHaveAttribute('aria-invalid', 'true')

    await user.clear(field)

    expect(field).not.toHaveAttribute('aria-invalid', 'true')
  })

  it('is not asked for the request', async () => {
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo'))
    const user = open('/workflows/criar/d1?ecra=quem')
    await question()

    await goOn(user)

    expect(await question()).toHaveTextContent('O percurso está completo?')
  })

  it('adds up to the total deadline in the summary of the workflow', async () => {
    const steps = [reviewStep('a', 'Validação da chefia'), { ...reviewStep('b', 'Verificação financeira'), deadline: 10 }]
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo', ...steps))
    open('/workflows/criar/d1?ecra=rever')

    expect(await question()).toHaveTextContent('Confira o workflow antes de o criar')
    expect(document.body).toHaveTextContent(/Prazo total\D*15 dias úteis/)
  })
})

describe('the screens that only flag errors when trying to move on', () => {
  it('asks a new review step for its name and who handles it only then', async () => {
    const errors = /Passo 2.*: (falta o nome|escolha quem trata)\./
    vi.mocked(api.loadDraft).mockResolvedValue(stored('Ajudas de custo'))
    const user = open('/workflows/criar/d1?ecra=percurso')
    await question()
    await user.click(screen.getByRole('button', { name: /^Revisão/ }))
    expect(await question()).toHaveTextContent('Como se chama o passo 2 e quem o trata?')
    expect(document.body).not.toHaveTextContent(errors)

    await user.clear(screen.getByLabelText(/Nome do passo/))
    expect(document.body).not.toHaveTextContent(errors)
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(screen.getByLabelText(/Nome do passo/)).not.toHaveAttribute('aria-invalid', 'true')

    await goOn(user)
    expect(document.body).toHaveTextContent('Passo 2: falta o nome.')
    expect(document.body).toHaveTextContent('Passo 2: escolha quem trata.')
  })

  it('asks a new question for its label and its options only then', async () => {
    const errors = /falta o rótulo|faltam opções de resposta/i
    vi.mocked(api.loadDraft).mockResolvedValue(asking(material))
    const user = open('/workflows/criar/d1?ecra=campos')
    await question()
    await user.click(screen.getByRole('button', { name: 'Acrescentar campo' }))
    expect(await question()).toHaveTextContent('Como é o novo campo?')
    expect(document.body).not.toHaveTextContent(errors)

    await user.click(screen.getByRole('radio', { name: /^Escolha única/ }))
    expect(document.body).not.toHaveTextContent(errors)
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(screen.getByLabelText(/^Rótulo/)).not.toHaveAttribute('aria-invalid', 'true')

    await user.click(screen.getByRole('button', { name: 'Guardar o campo' }))
    expect(screen.getByLabelText(/^Rótulo/)).toHaveAccessibleDescription(/falta o rótulo/)
    expect(screen.getByLabelText(/^Opções de resposta/)).toHaveAccessibleDescription(/faltam opções de resposta/)
  })
})
