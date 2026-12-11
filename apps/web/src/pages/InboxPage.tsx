import { useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { listReturned, type ReturnedRequest } from '../api/corrections'
import { listInbox, take, undoDecision, type InboxItem } from '../api/engine'
import { Button } from '../components/Button'
import { Chip } from '../components/Chip'
import { Flash, type Notice } from '../components/Flash'
import { Icon } from '../components/Icon'
import { AppShell } from '../components/layout/AppShell'
import { cx } from '../lib/cx'
import { useFocusOnArrival } from '../lib/useFocusOnArrival'
import { useProfile } from '../lib/useProfile'
import { refusedNotice, takeFailed, undoFailed, undoneNotice, type ReviewState } from '../review/notices'
import { useArrival } from '../review/useArrival'
import { paths } from '../routes'

/**
 * TEMPORARY, for UC27 (Daniel): the least of the task inbox that UC17 needs, the requests waiting
 * for this person, each with «Rever». After a decision it shows its notice with «Desfazer».
 * UC27 builds the real inbox, with deadlines and the person's own requests.
 *
 * The requests that came back to this person to be corrected (UC20) come first, each with
 * «Corrigir», marked «Devolvido para correção» and with why, as the prototype shows them.
 */
export function InboxPage() {
  const profile = useProfile()
  const navigate = useNavigate()
  const headingRef = useRef<HTMLHeadingElement>(null)
  useFocusOnArrival(headingRef)
  const arrived = useArrival()
  const [notice, setNotice] = useState<Notice | null>(arrived.notice ?? null)
  const [undo, setUndo] = useState(arrived.undo)
  const undoing = useRef(false)
  const [items, setItems] = useState<InboxItem[] | null | 'failed'>(null)
  const [toCorrect, setToCorrect] = useState<ReturnedRequest[] | null | 'failed'>(null)

  useEffect(() => {
    let current = true
    // Apart: one list that cannot be read does not hide the other
    listInbox().then(
      (list) => current && setItems(list),
      () => current && setItems('failed'),
    )
    listReturned().then(
      (list) => current && setToCorrect(list),
      () => current && setToCorrect('failed'),
    )
    return () => {
      current = false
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
    try {
      await take(item.task)
    } catch {
      setNotice(takeFailed)
      return
    }
    navigate(paths.request(item.reference))
  }

  const tasks = Array.isArray(items) ? items : []
  const returned = Array.isArray(toCorrect) ? toCorrect : []
  const n = returned.length + tasks.length

  return (
    <AppShell profile={profile} active="inbox" mainClassName="max-w-content gap-7">
      <Flash
        notice={notice}
        onClose={() => {
          setNotice(null)
          setUndo(undefined)
        }}
        onUndo={undo ? undoIt : undefined}
      />
      <h1 ref={headingRef} tabIndex={-1} className="m-0 text-headline-lg outline-none">
        Caixa de tarefas
      </h1>
      {(items === null || toCorrect === null) && (
        <p role="status" className="m-0 text-ink-2">
          A carregar…
        </p>
      )}
      {items === 'failed' && (
        <p role="alert" className="m-0 font-semibold text-error">
          Não foi possível ler as tarefas. Recarregue a página daqui a pouco.
        </p>
      )}
      {toCorrect === 'failed' && (
        <p role="alert" className="m-0 font-semibold text-error">
          Não foi possível ler os pedidos devolvidos para corrigir. Recarregue a página daqui a pouco.
        </p>
      )}
      {items !== null && toCorrect !== null && (Array.isArray(items) || Array.isArray(toCorrect)) && (
        <section aria-labelledby="titulo-tarefas" className="flex flex-col gap-4">
          <h2 id="titulo-tarefas" className="m-0 text-title-lg font-semibold">
            Tarefas à sua espera · {n}
          </h2>
          {n === 0 && Array.isArray(items) && Array.isArray(toCorrect) ? (
            <div className="edge flex flex-wrap items-center gap-x-5 gap-y-3 rounded-md bg-soft p-6">
              <Icon name="check" size={24} className="text-success" />
              <span className="flex-[1_1_280px] text-[15px] leading-[23px] text-ink-2">
                Não tem tarefas à sua espera. Quando um pedido precisar de si, aparece aqui.
              </span>
            </div>
          ) : (
            <ul className="m-0 list-none overflow-hidden rounded-md border border-line bg-panel p-0">
              {returned.map((request, i) => (
                <li key={request.reference} className={cx('flex flex-wrap items-center gap-x-4.5 gap-y-3 px-5 py-4.5', i > 0 && 'border-t border-line')}>
                  <span aria-hidden="true" className="grid size-12 shrink-0 place-items-center rounded-md bg-soft text-accent-ink">
                    <Icon name="pen" size={22} />
                  </span>
                  <div className="flex min-w-0 flex-[1_1_300px] flex-col gap-1">
                    <span className="flex flex-wrap items-center gap-x-2.5 gap-y-1">
                      <span className="text-[16px] leading-6 font-semibold">Corrigir pedido · {request.workflow}</span>
                      <Chip tone="warn" icon="reset">
                        Devolvido para correção
                      </Chip>
                    </span>
                    <span className="text-[14px] leading-[21px] text-ink-3 tabular-nums">
                      {request.reference} · devolvido por {request.by} · {request.reasons.join(', ')}
                    </span>
                  </div>
                  <Button to={paths.correction(request.reference)} variant={i === 0 ? 'primary' : 'secondary'} size="s" iconRight="arrowRight" iconSize={18}>
                    Corrigir <span className="sr-only">o pedido {request.reference}</span>
                  </Button>
                </li>
              ))}
              {tasks.map((item, i) => (
                <li
                  key={item.task}
                  className={
                    i > 0 || returned.length
                      ? 'flex flex-wrap items-center gap-x-4.5 gap-y-3 border-t border-line px-5 py-4.5'
                      : 'flex flex-wrap items-center gap-x-4.5 gap-y-3 px-5 py-4.5'
                  }
                >
                  <span aria-hidden="true" className="grid size-12 shrink-0 place-items-center rounded-md bg-soft text-accent-ink">
                    <Icon name="fileText" size={22} />
                  </span>
                  <div className="flex min-w-0 flex-[1_1_300px] flex-col gap-1">
                    <span className="text-[16px] leading-6 font-semibold">{item.requester}</span>
                    <span className="text-[14px] leading-[21px] text-ink-3 tabular-nums">
                      {item.reference} · {item.step}
                    </span>
                  </div>
                  {item.reviewer && !item.mine ? (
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
                    <Button
                      variant={i === 0 && !returned.length ? 'primary' : 'secondary'}
                      size="s"
                      iconRight="arrowRight"
                      iconSize={18}
                      onClick={() => review(item)}
                    >
                      Rever
                      <span className="sr-only">
                        {' '}
                        o pedido {item.reference} de {item.requester}
                      </span>
                    </Button>
                  )}
                </li>
              ))}
            </ul>
          )}
        </section>
      )}
    </AppShell>
  )
}
