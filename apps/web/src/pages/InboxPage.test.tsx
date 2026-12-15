import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Outlet, Route, Routes, useParams } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import * as api from '../api/engine'
import type { ReviewRequest } from '../api/engine'
import type { Profile } from '../api/session'
import { InboxPage } from './InboxPage'
import { RequestPage } from './RequestPage'

// UC27: the task inbox. The contract, which the server's UC27 feature checks too:
// GET /api/engine/inbox gives, for each task, what UC17's inbox gave (task, reference, requester,
// step, reviewer, mine) and, new with UC27:
//   requesterJobTitle  «Técnica Superior»
//   workflow           «Ajudas de custo»
//   dueOn              «2026-04-09», ISO 8601, or null when the step has no deadline
//   overdue            true when the due date has passed (the server says so, by its clock)
//   kind               'review' (a task to decide) or 'correct' (a returned request, to correct; task is null)
//   reasons            the reasons of the return, for 'correct'
//
// What the screen shows, for each task, in an item of a list (role listitem):
//   - the reference, the step, the workflow, and the requester as «Ana Ferreira, Técnica Superior»;
//   - the due date as «Prazo: 09/04/2026», or «Prazo ultrapassado: 09/04/2026» once it has passed,
//     and no «Prazo» at all when the task has no due date;
//   - a requester with no job title by their name alone, «Ana Ferreira», with no comma after it;
//   - a returned request: «Devolvido para correção», «Motivos: one; another.» and the link
//     «Corrigir» (accessible name «Corrigir o pedido AC-2026-0147»), which opens its correction (UC20);
//   - every deadline and state («Prazo: …», «Prazo ultrapassado: …», «Devolvido para correção»,
//     «Em revisão por …») with an icon next to its text: an svg or an element hidden from screen
//     readers (aria-hidden), in the same element as the text. Overdue has an icon of its own, so the
//     state never rests on colour alone (criterion 7).

vi.mock('../api/engine', async (original) => ({
  ...(await original<typeof import('../api/engine')>()),
  listInbox: vi.fn(),
  openRequest: vi.fn(),
  take: vi.fn(),
}))

// The inbox items as UC27 gives them
type Task = api.InboxItem & {
  requesterJobTitle: string | null
  workflow: string
  dueOn: string | null
  overdue: boolean
  kind: 'review' | 'correct'
  reasons: string[]
}

// The mockup's people and request AC-2026-0147
const rui: Profile = {
  name: 'Rui Matos',
  unit: 'Divisão de Obras Municipais',
  jobTitle: 'Chefe de Divisão',
  manager: 'Helena Costa',
  menu: ['new-request', 'inbox'],
}
const ana: Profile = { ...rui, name: 'Ana Ferreira', jobTitle: 'Técnica Superior', manager: 'Rui Matos' }

const toReview: Task = {
  task: 't1',
  reference: 'AC-2026-0147',
  requester: 'Ana Ferreira',
  requesterJobTitle: 'Técnica Superior',
  workflow: 'Ajudas de custo',
  step: 'Validação da chefia',
  dueOn: '2026-04-09',
  deadlineState: 'UPCOMING',
  overdue: false,
  kind: 'review',
  reasons: [],
  returnedBy: null,
  reviewer: null,
  mine: false,
}

const reasons = ['Preenchido incorretamente', 'Falta documento comprovativo']

// A returned request has no task: the Engine finds it by its state
const toCorrect: api.InboxItem = {
  ...toReview,
  task: null,
  step: 'Validação da chefia',
  dueOn: null,
  deadlineState: null,
  kind: 'correct',
  reasons,
  returnedBy: 'Rui Matos, Chefe de Divisão',
  mine: true,
}

const message = 'Corrija a data de regresso e junte o certificado, por favor.'
const returned: ReviewRequest = {
  reference: 'AC-2026-0147',
  workflow: 'Ajudas de custo',
  status: 'returned',
  currentStep: 's1',
  path: [
    { id: 's1', name: 'Pedido', handledBy: 'Todos os trabalhadores', returnReasons: [], rejectReasons: [] },
    { id: 's2', name: 'Validação da chefia', handledBy: 'Chefias da unidade do requerente', returnReasons: reasons, rejectReasons: [] },
  ],
  version: 1,
  finalValidation: false,
  checks: [],
  requester: { name: 'Ana Ferreira', jobTitle: 'Técnica Superior', unit: 'Divisão de Obras Municipais', manager: 'Rui Matos' },
  answers: [{ field: 'destino', label: 'Destino', type: 'short-text', value: 'Lisboa', changed: false, previous: null }],
  files: [],
  history: [{ at: '2026-04-01T10:00:00Z', text: 'Ana Ferreira, Técnica Superior, submeteu o pedido', message: null, answers: [], continues: false }],
  task: null,
  reviewer: null,
  waiting: null,
  notes: [],
  notesFrom: [],
  decision: { by: 'Rui Matos, Chefe de Divisão', reasons, message },
  mine: true,
  state: null,
  stateChanges: [],
  outcomes: {},
  stepAnswers: [],
  stepForm: null,
}

// Where «Corrigir» leads: the correction is UC20's screen (RequestFormPage.correction.test.tsx)
function Correcting() {
  return <p>A corrigir {useParams().reference}</p>
}

function openInboxOf(person: Profile, state?: unknown) {
  render(
    <MemoryRouter initialEntries={[{ pathname: '/caixa-de-tarefas', state }]}>
      <Routes>
        <Route element={<Outlet context={person} />}>
          <Route path="/caixa-de-tarefas" element={<InboxPage />} />
          <Route path="/pedidos/:reference" element={<RequestPage />} />
          <Route path="/pedidos/:reference/corrigir" element={<Correcting />} />
        </Route>
      </Routes>
    </MemoryRouter>,
  )
}

const listed = () => screen.findByRole('heading', { level: 2, name: /^Tarefas à sua espera/ })

// The text a sighted reader sees, without what is hidden from screen readers (the icons)
function visibleText(node: Element): string {
  const copy = node.cloneNode(true) as Element
  copy.querySelectorAll('[aria-hidden="true"]').forEach((hidden) => hidden.remove())
  return (copy.textContent ?? '').replace(/\s+/g, ' ').trim()
}

// The item of the list with this request's task
function taskItem(reference: string): HTMLElement {
  const items = screen.getAllByRole('listitem').filter((item) => item.textContent?.includes(reference))
  const innermost = items.filter((item) => !items.some((other) => other !== item && item.contains(other)))
  expect(innermost, `one item of the list for ${reference}`).toHaveLength(1)
  return innermost[0]
}

// The element that shows exactly this text, with whatever icon sits with it
function shown(container: HTMLElement, text: string): HTMLElement {
  const all = [container, ...Array.from(container.querySelectorAll<HTMLElement>('*'))]
  const matching = all.filter((element) => visibleText(element) === text)
  const deepest = matching.filter((element) => !matching.some((other) => other !== element && element.contains(other)))
  if (deepest.length === 0) {
    throw new Error(`«${text}» is not shown; the task reads «${visibleText(container)}»`)
  }
  let holder = deepest[0]
  while (holder !== container && holder.parentElement && visibleText(holder.parentElement) === text) {
    holder = holder.parentElement
  }
  return holder
}

function iconOf(holder: HTMLElement): Element {
  const icon = holder.querySelector('svg, [aria-hidden="true"]')
  if (icon === null) {
    throw new Error(`«${visibleText(holder)}» has no icon next to its text`)
  }
  return icon
}

// What tells one icon from another, whatever colour it is given
const shapeOf = (icon: Element) => (icon.tagName.toLowerCase() === 'svg' ? icon.innerHTML : icon.textContent)

afterEach(() => vi.resetAllMocks())

describe('the task inbox (UC27)', () => {
  describe('when the day changes in Lisbon', () => {
    afterEach(() => {
      vi.useRealTimers()
    })

    async function openBeforeMidnight() {
      vi.useFakeTimers()
      vi.setSystemTime(new Date('2026-04-09T22:59:30Z'))
      vi.mocked(api.listInbox)
        .mockResolvedValueOnce([{ ...toReview, deadlineState: 'TODAY' }])
        .mockResolvedValue([{ ...toReview, deadlineState: 'OVERDUE', overdue: true }])
      await act(async () => openInboxOf(rui))
      expect(taskItem(toReview.reference)).toHaveTextContent('Vence hoje: 09/04/2026')
    }

    it('updates the visible inbox at midnight, before UTC midnight in summer time', async () => {
      await openBeforeMidnight()
      await act(async () => vi.advanceTimersByTimeAsync(29_999))
      expect(taskItem(toReview.reference)).toHaveTextContent('Vence hoje')
      await act(async () => vi.advanceTimersByTimeAsync(1))
      expect(taskItem(toReview.reference)).toHaveTextContent('Prazo ultrapassado: 09/04/2026')
    })

    it('checks again shortly after midnight if the server still had yesterday’s date', async () => {
      await openBeforeMidnight()
      vi.mocked(api.listInbox).mockResolvedValueOnce([{ ...toReview, deadlineState: 'TODAY' }])
      await act(async () => vi.advanceTimersByTimeAsync(30_000))
      expect(taskItem(toReview.reference)).toHaveTextContent('Vence hoje')
      await act(async () => vi.advanceTimersByTimeAsync(2 * 60_000))
      expect(taskItem(toReview.reference)).toHaveTextContent('Prazo ultrapassado')
    })

    it('ignores a late response from a tab waking up just after midnight', async () => {
      await openBeforeMidnight()
      vi.setSystemTime(new Date('2026-04-09T23:00:01Z'))
      let finish!: (items: api.InboxItem[]) => void
      vi.mocked(api.listInbox).mockReturnValueOnce(
        new Promise((resolve) => {
          finish = resolve
        }),
      )
      await act(async () => {
        window.dispatchEvent(new Event('focus'))
        document.dispatchEvent(new Event('visibilitychange'))
      })
      expect(api.listInbox).toHaveBeenCalledTimes(2)
      await act(async () => vi.advanceTimersByTimeAsync(2 * 60_000))
      expect(taskItem(toReview.reference)).toHaveTextContent('Prazo ultrapassado')
      await act(async () => finish([{ ...toReview, deadlineState: 'TODAY' }]))
      expect(taskItem(toReview.reference)).toHaveTextContent('Prazo ultrapassado')
    })

    it('catches up once when a suspended tab becomes visible and focused', async () => {
      await openBeforeMidnight()
      vi.setSystemTime(new Date('2026-04-10T07:00:00Z'))
      await act(async () => {
        document.dispatchEvent(new Event('visibilitychange'))
        window.dispatchEvent(new Event('focus'))
      })
      expect(taskItem(toReview.reference)).toHaveTextContent('Prazo ultrapassado: 09/04/2026')
      expect(api.listInbox).toHaveBeenCalledTimes(2)
    })

    it('keeps the previous tasks when waking offline and retries on focus the same day', async () => {
      await openBeforeMidnight()
      vi.setSystemTime(new Date('2026-04-10T07:00:00Z'))
      vi.mocked(api.listInbox).mockRejectedValueOnce(new Error('offline'))
      await act(async () => {
        document.dispatchEvent(new Event('visibilitychange'))
      })
      expect(taskItem(toReview.reference)).toHaveTextContent('Vence hoje')
      await act(async () => {
        window.dispatchEvent(new Event('focus'))
      })
      expect(taskItem(toReview.reference)).toHaveTextContent('Prazo ultrapassado')
    })

    it('retries a failed first load at the next hour', async () => {
      vi.useFakeTimers()
      vi.setSystemTime(new Date('2026-04-09T08:59:30Z'))
      vi.mocked(api.listInbox).mockRejectedValueOnce(new Error('offline')).mockResolvedValue([toReview])
      await act(async () => openInboxOf(rui))
      expect(screen.getByText(/Não foi possível ler as tarefas/)).toHaveAttribute('role', 'alert')
      await act(async () => vi.advanceTimersByTimeAsync(30_000))
      expect(taskItem(toReview.reference)).toHaveTextContent('Prazo: 09/04/2026')
    })
  })

  it('shows each task’s reference, requester with their job title, workflow, step and due date', async () => {
    vi.mocked(api.listInbox).mockResolvedValue([toReview])
    openInboxOf(rui)
    await listed()

    const item = taskItem('AC-2026-0147')
    const text = visibleText(item)
    expect(text).toContain('AC-2026-0147')
    expect(text).toContain('Ana Ferreira, Técnica Superior')
    expect(text).toContain('Ajudas de custo')
    expect(text).toContain('Validação da chefia')
    expect(shown(item, 'Prazo: 09/04/2026')).toBeInTheDocument()
  })

  it('shows each task with its own requester, workflow and due date, in the order the server gives', async () => {
    const other: Task = {
      ...toReview,
      task: 't2',
      reference: 'HE-2026-0003',
      requester: 'Paulo Reis',
      requesterJobTitle: 'Assistente Técnico',
      workflow: 'Horas extraordinárias',
      dueOn: '2026-04-08',
    }
    vi.mocked(api.listInbox).mockResolvedValue([other, toReview])
    openInboxOf(rui)
    await listed()

    const first = taskItem('HE-2026-0003')
    expect(visibleText(first)).toContain('Paulo Reis, Assistente Técnico')
    expect(visibleText(first)).toContain('Horas extraordinárias')
    expect(shown(first, 'Prazo: 08/04/2026')).toBeInTheDocument()
    expect(first.compareDocumentPosition(taskItem('AC-2026-0147')) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })

  it.each([
    ['SOON', 'Vence em breve'],
    ['TODAY', 'Vence hoje'],
  ] as const)('shows %s with a date and icon', async (deadlineState, label) => {
    vi.mocked(api.listInbox).mockResolvedValue([{ ...toReview, deadlineState }])
    openInboxOf(rui)
    await listed()
    expect(iconOf(shown(taskItem('AC-2026-0147'), `${label}: 09/04/2026`))).toBeInTheDocument()
  })

  it('shows no deadline for a task with no due date', async () => {
    const noDueDate: Task = { ...toReview, dueOn: null, deadlineState: null }
    vi.mocked(api.listInbox).mockResolvedValue([noDueDate])
    openInboxOf(rui)
    await listed()

    const item = taskItem('AC-2026-0147')
    expect(visibleText(item)).toContain('Validação da chefia')
    expect(visibleText(item)).not.toMatch(/Prazo/)
  })

  it('shows a requester with no job title by their name alone', async () => {
    const noJobTitle: Task = { ...toReview, requesterJobTitle: null }
    vi.mocked(api.listInbox).mockResolvedValue([noJobTitle])
    openInboxOf(rui)
    await listed()

    const text = visibleText(taskItem('AC-2026-0147'))
    expect(text).toContain('Ana Ferreira')
    expect(text).not.toMatch(/Ana Ferreira\s*,/)
    expect(text).not.toContain('null')
    expect(text).not.toContain('undefined')
  })

  it('opens a task to review in one click', async () => {
    vi.mocked(api.listInbox).mockResolvedValue([toReview])
    vi.mocked(api.take).mockResolvedValue({ done: true, result: { task: 't1', reference: 'AC-2026-0147' } })
    vi.mocked(api.openRequest).mockResolvedValue({ found: true, request: { ...returned, status: 'in-progress', currentStep: 's2', task: 't1', mine: false } })
    openInboxOf(rui)
    await listed()

    await userEvent.click(screen.getByRole('button', { name: /^Rever\s*o pedido AC-2026-0147 de Ana Ferreira$/ }))

    expect(api.take).toHaveBeenCalledWith('t1')
    expect(await screen.findByRole('heading', { level: 1, name: 'Ajudas de custo · Ana Ferreira' })).toBeInTheDocument()
  })

  describe('a returned request (UC20)', () => {
    it('is in the requester’s inbox as a task to correct, marked as returned, with the reasons', async () => {
      vi.mocked(api.listInbox).mockResolvedValue([toCorrect])
      openInboxOf(ana)
      await listed()

      const item = taskItem('AC-2026-0147')
      expect(shown(item, 'Devolvido para correção')).toBeInTheDocument()
      expect(shown(item, 'Ana Ferreira, Técnica Superior · Passo de origem: Validação da chefia')).toBeInTheDocument()
      expect(shown(item, 'Motivos: Preenchido incorretamente; Falta documento comprovativo.')).toBeInTheDocument()
      expect(visibleText(item)).toContain('Ajudas de custo')
      expect(screen.queryByRole('button', { name: /^Rever/ })).not.toBeInTheDocument()
    })

    it('shows the return step even when the requester has no job title', async () => {
      vi.mocked(api.listInbox).mockResolvedValue([{ ...toCorrect, requesterJobTitle: null, step: 'Requerimento' }])
      openInboxOf(ana)
      await listed()

      expect(shown(taskItem('AC-2026-0147'), 'Ana Ferreira · Passo de origem: Requerimento')).toBeInTheDocument()
    })

    it('opens its correction in one click with «Corrigir», taking no task', async () => {
      vi.mocked(api.listInbox).mockResolvedValue([toCorrect])
      openInboxOf(ana)
      await listed()

      const correct = screen.getByRole('link', { name: /^Corrigir\s*o pedido AC-2026-0147$/ })
      expect(correct).toHaveAttribute('href', '/pedidos/AC-2026-0147/corrigir')
      await userEvent.click(correct)

      expect(await screen.findByText('A corrigir AC-2026-0147')).toBeInTheDocument()
      expect(api.take).not.toHaveBeenCalled()
    })

    it('says who returned it', async () => {
      vi.mocked(api.listInbox).mockResolvedValue([toCorrect])
      openInboxOf(ana)
      await listed()

      expect(visibleText(taskItem('AC-2026-0147'))).toContain('Corrigir pedido · Ajudas de custo')
      expect(visibleText(taskItem('AC-2026-0147'))).toContain('AC-2026-0147 · devolvido por Rui Matos, Chefe de Divisão')
    })
  })

  it('says so when there are no tasks', async () => {
    vi.mocked(api.listInbox).mockResolvedValue([])
    openInboxOf(rui)

    expect(await screen.findByText(/Não tem tarefas à sua espera/)).toBeInTheDocument()
  })

  it('after a decision, shows the notice of what was done above the tasks still waiting', async () => {
    vi.mocked(api.listInbox).mockResolvedValue([{ ...toReview, task: 't2', reference: 'AC-2026-0150' }])
    openInboxOf(rui, { notice: { titulo: 'Pedido aprovado' }, undo: { task: 't1', reference: 'AC-2026-0147' } })
    await listed()

    const notice = await screen.findByText('Pedido aprovado')
    expect(notice.compareDocumentPosition(taskItem('AC-2026-0150')) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Desfazer' })).toBeInTheDocument()
  })

  describe('deadlines and states, with text and an icon, not colour alone', () => {
    it('shows the due date with an icon', async () => {
      vi.mocked(api.listInbox).mockResolvedValue([toReview])
      openInboxOf(rui)
      await listed()

      expect(iconOf(shown(taskItem('AC-2026-0147'), 'Prazo: 09/04/2026'))).toBeInTheDocument()
    })

    it('says in words that a task is overdue, with an icon of its own', async () => {
      const late: Task = { ...toReview, task: 't2', reference: 'AC-2026-0140', dueOn: '2026-04-02', deadlineState: 'OVERDUE', overdue: true }
      vi.mocked(api.listInbox).mockResolvedValue([late, toReview])
      openInboxOf(rui)
      await listed()

      const overdue = iconOf(shown(taskItem('AC-2026-0140'), 'Prazo ultrapassado: 02/04/2026'))
      const onTime = iconOf(shown(taskItem('AC-2026-0147'), 'Prazo: 09/04/2026'))
      expect(shapeOf(overdue)).not.toEqual(shapeOf(onTime))
      expect(visibleText(taskItem('AC-2026-0147'))).not.toContain('Prazo ultrapassado')
    })

    it('marks a returned request with an icon', async () => {
      vi.mocked(api.listInbox).mockResolvedValue([toCorrect])
      openInboxOf(ana)
      await listed()

      expect(iconOf(shown(taskItem('AC-2026-0147'), 'Devolvido para correção'))).toBeInTheDocument()
    })

    it('marks a request another candidate is reviewing with an icon', async () => {
      vi.mocked(api.listInbox).mockResolvedValue([{ ...toReview, reviewer: 'Segunda Chefia, Chefe de Divisão' }])
      openInboxOf(rui)
      await listed()

      expect(iconOf(shown(taskItem('AC-2026-0147'), 'Em revisão por Segunda Chefia, Chefe de Divisão'))).toBeInTheDocument()
    })
  })
})
