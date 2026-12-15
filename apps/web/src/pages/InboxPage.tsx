import { useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { listInbox, take, undoDecision, type InboxItem } from '../api/engine'
import { Button } from '../components/Button'
import { Chip } from '../components/Chip'
import { DocumentDialog } from '../components/DocumentDialog'
import { Flash, type Notice } from '../components/Flash'
import { Icon } from '../components/Icon'
import { AppShell } from '../components/layout/AppShell'
import { cx } from '../lib/cx'
import { useFocusOnArrival } from '../lib/useFocusOnArrival'
import { useProfile } from '../lib/useProfile'
import { refusedNotice, savedNotice, takeFailed, undoFailed, undoneNotice, type ReviewState } from '../review/notices'
import { useArrival } from '../review/useArrival'
import { paths } from '../routes'
import { MyRequests } from './MyRequests'

const lisbonDay = new Intl.DateTimeFormat('pt-PT', { timeZone: 'Europe/Lisbon' })

/**
 * The task inbox (UC27), the first screen after signing in: the requests waiting for this person,
 * the most urgent first as the Engine gives them, each with its requester, workflow, step and due
 * date. A request to review opens with «Rever»; one of theirs returned to correct (UC20), with who
 * returned it and why, opens its correction with «Corrigir».
 * Every deadline and state has its text and an icon, never colour alone. After a decision it shows
 * its notice with «Desfazer».
 */
export function InboxPage() {
  const profile = useProfile()
  const navigate = useNavigate()
  const headingRef = useRef<HTMLHeadingElement>(null)
  useFocusOnArrival(headingRef)
  const arrived = useArrival()
  const [notice, setShown] = useState<Notice | null>(arrived.notice ?? null)
  const [undo, setUndo] = useState(arrived.undo)
  // The document «Ver documento» in the notice opens, after closing a procedure
  const [noticeDocument, setNoticeDocument] = useState(arrived.document)
  // A notice replaces the one before it, and with it the document that one offered
  const setNotice = (next: Notice | null) => {
    setShown(next)
    setNoticeDocument(undefined)
  }
  const undoing = useRef(false)
  const [items, setItems] = useState<InboxItem[] | null | 'failed'>(null)
  // The request whose document is open on screen
  const [documentOf, setDocumentOf] = useState<string | null>(null)

  useEffect(() => {
    const hour = 3_600_000
    const margin = 2 * 60_000
    let requested: { day: string; provisional: boolean } | undefined
    let timer: number

    function refresh() {
      const now = Date.now()
      const day = lisbonDay.format(now)
      // The browser can be ahead of the engine. Recheck any midnight reading at 00:02 in Lisbon.
      const provisional = day !== lisbonDay.format(now - margin)
      // Lisbon midnight always falls on a UTC hour boundary, including on clock-change weekends.
      window.clearTimeout(timer)
      timer = window.setTimeout(refresh, (provisional ? margin : hour) - (now % hour))

      if (requested?.day === day && requested.provisional === provisional) return
      const request = { day, provisional }
      requested = request
      listInbox().then(
        (list) => request === requested && setItems(list),
        () => {
          if (request !== requested) return
          requested = undefined
          setItems((previous) => previous ?? 'failed')
        },
      )
    }

    refresh()
    document.addEventListener('visibilitychange', refresh)
    window.addEventListener('focus', refresh)
    return () => {
      requested = undefined
      window.clearTimeout(timer)
      document.removeEventListener('visibilitychange', refresh)
      window.removeEventListener('focus', refresh)
    }
  }, [])

  async function undoIt() {
    // A second click while the first is on its way undoes nothing more
    if (!undo || undoing.current) return
    undoing.current = true
    let outcome
    try {
      outcome = await undoDecision(undo.task)
    } catch {
      undoing.current = false
      setNotice(undoFailed)
      return
    }
    if (outcome.done) {
      const state: ReviewState = { notice: undoneNotice(outcome.result.decision) }
      navigate(paths.request(undo.reference), { state })
    } else {
      setUndo(undefined)
      setNotice(refusedNotice(outcome.reason))
    }
  }

  // «Rever» takes the task and opens the request. If another candidate took it first, the request
  // opens to look only, and says who has it.
  async function review(item: InboxItem) {
    if (item.task === null) return
    try {
      await take(item.task)
    } catch {
      setNotice(takeFailed)
      return
    }
    navigate(paths.request(item.reference))
  }

  const n = Array.isArray(items) ? items.length : 0

  return (
    <AppShell profile={profile} active="inbox" mainClassName="max-w-content gap-7">
      <Flash
        notice={notice}
        onClose={() => {
          setNotice(null)
          setUndo(undefined)
        }}
        onUndo={undo ? undoIt : undefined}
        onDoc={noticeDocument ? () => setDocumentOf(noticeDocument) : undefined}
      />
      <h1 ref={headingRef} tabIndex={-1} className="m-0 text-headline-lg outline-none">
        Caixa de tarefas
      </h1>
      {items === null && (
        <p role="status" className="m-0 text-ink-2">
          A carregar…
        </p>
      )}
      {items === 'failed' && (
        <p role="alert" className="m-0 font-semibold text-error">
          Não foi possível ler as tarefas. Recarregue a página daqui a pouco.
        </p>
      )}
      {Array.isArray(items) && (
        <section aria-labelledby="titulo-tarefas" className="flex flex-col gap-4">
          <h2 id="titulo-tarefas" className="m-0 text-title-lg font-semibold">
            Tarefas à sua espera · {n}
          </h2>
          {n === 0 ? (
            <div className="edge flex flex-wrap items-center gap-x-5 gap-y-3 rounded-md bg-soft p-6">
              <Icon name="check" size={24} className="text-success" />
              <span className="flex-[1_1_280px] text-[15px] leading-[23px] text-ink-2">
                Não tem tarefas à sua espera. Quando um pedido precisar de si, aparece aqui.
              </span>
            </div>
          ) : (
            <ul className="m-0 list-none overflow-hidden rounded-md border border-line bg-panel p-0">
              {items.map((item, i) => (
                <InboxTask key={item.task ?? item.reference} item={item} first={i === 0} onReview={() => review(item)} />
              ))}
            </ul>
          )}
        </section>
      )}
      <MyRequests onDocument={setDocumentOf} />
      <DocumentDialog
        reference={documentOf}
        onClose={() => setDocumentOf(null)}
        onSaved={(filename) => {
          // «PDF guardado» says nothing about an approval, so it offers no «Desfazer» for one
          setNotice(savedNotice(filename))
          setUndo(undefined)
        }}
      />
    </AppShell>
  )
}

/** A task of the inbox: what it is about, its due date and state, and how to open it. */
function InboxTask({ item, first, onReview }: { item: InboxItem; first: boolean; onReview: () => void }) {
  const toCorrect = item.kind === 'correct'
  const requester = item.requesterJobTitle ? `${item.requester}, ${item.requesterJobTitle}` : item.requester
  return (
    <li className={cx('flex flex-wrap items-center gap-x-4.5 gap-y-3 px-5 py-4.5', !first && 'border-t border-line')}>
      <span aria-hidden="true" className="grid size-12 shrink-0 place-items-center rounded-md bg-soft text-accent-ink">
        <Icon name={toCorrect ? 'pen' : 'fileText'} size={22} />
      </span>
      <div className="flex min-w-0 flex-[1_1_300px] flex-col gap-1">
        <span className="text-[16px] leading-6 font-semibold">{toCorrect ? `Corrigir pedido · ${item.workflow}` : requester}</span>
        <span className="text-[14px] leading-[21px] text-ink-3 tabular-nums">
          {item.reference}
          {toCorrect ? item.returnedBy && ` · devolvido por ${item.returnedBy}` : ` · ${item.step}`}
        </span>
        <span className="text-[14px] leading-[21px] text-ink-3">{toCorrect ? `${requester} · Passo de origem: ${item.step}` : item.workflow}</span>
        {toCorrect && item.reasons.length > 0 && <span className="text-[14px] leading-[21px] text-ink-2">Motivos: {item.reasons.join('; ')}.</span>}
      </div>
      {item.dueOn && <DueDate on={item.dueOn} state={item.deadlineState} />}
      {toCorrect ? (
        <>
          <Chip tone="warn" icon="reset">
            Devolvido para correção
          </Chip>
          <Button to={paths.correction(item.reference)} variant={first ? 'primary' : 'secondary'} size="s" icon="pen" iconSize={18}>
            Corrigir <span className="sr-only">o pedido {item.reference}</span>
          </Button>
        </>
      ) : item.reviewer && !item.mine ? (
        <>
          <Chip tone="info" icon="user">
            Em revisão por {item.reviewer}
          </Chip>
          <Button to={paths.request(item.reference)} variant="secondary" size="s" icon="eye" iconSize={18}>
            Ver
            <span className="sr-only">
              {' '}
              o pedido {item.reference} de {item.requester}
            </span>
          </Button>
        </>
      ) : (
        <Button variant={first ? 'primary' : 'secondary'} size="s" iconRight="arrowRight" iconSize={18} onClick={onReview}>
          Rever
          <span className="sr-only">
            {' '}
            o pedido {item.reference} de {item.requester}
          </span>
        </Button>
      )}
    </li>
  )
}

const deadlines = {
  UPCOMING: { label: 'Prazo', icon: 'clock', tone: 'neutro' },
  SOON: { label: 'Vence em breve', icon: 'calendar', tone: 'warn' },
  TODAY: { label: 'Vence hoje', icon: 'alertCircle', tone: 'warn' },
  OVERDUE: { label: 'Prazo ultrapassado', icon: 'alertTriangle', tone: 'bad' },
} as const

function DueDate({ on, state }: { on: string; state: InboxItem['deadlineState'] }) {
  const { label, icon, tone } = deadlines[state ?? 'UPCOMING']
  return (
    <Chip tone={tone} icon={icon}>
      {label}: {day(on)}
    </Chip>
  )
}

// An ISO 8601 date, «2026-04-09», as the screen shows it, «09/04/2026»
function day(iso: string): string {
  const [year, month, dayOfMonth] = iso.split('-')
  return `${dayOfMonth}/${month}/${year}`
}
