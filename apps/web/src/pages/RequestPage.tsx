import { Fragment, useEffect, useRef, useState } from 'react'
import { useNavigate, useParams } from 'react-router'
import {
  approve,
  close,
  fileField,
  fileUrl,
  openRequest,
  reject,
  release,
  sendBack,
  type Decided,
  type Decision,
  type HistoryLine,
  type Note,
  type Outcome,
  type Opened,
  type ReviewRequest,
} from '../api/engine'
import { Button } from '../components/Button'
import { Chip } from '../components/Chip'
import { Flash, type Notice } from '../components/Flash'
import { Icon } from '../components/Icon'
import { AppShell } from '../components/layout/AppShell'
import { ProcedureProgress } from '../components/ProcedureProgress'
import { cx } from '../lib/cx'
import { useFocusOnArrival } from '../lib/useFocusOnArrival'
import { useProfile } from '../lib/useProfile'
import {
  closedState,
  closeFailed,
  dateTime,
  decidedNotice,
  failedNotice,
  refusedNotice,
  releasedNotice,
  releaseFailed,
  type ReviewState,
} from '../review/notices'
import { goesTo } from '../review/destination'
import { EndMenus, type EndOutcome, type Why } from '../review/EndMenus'
import { FieldNotes } from '../review/FieldNotes'
import { datesFailed, failedFields } from '../review/checks'
import { CloseDialog } from '../review/CloseDialog'
import { DatesConfirmation, FinalChecks, MismatchLabel } from '../review/FinalChecks'
import { firstName } from '../review/people'
import { secondarySmall } from '../review/styles'
import { shown } from '../review/answers'
import { StepQuestions } from '../review/StepQuestions'
import { useStepAnswers } from '../review/useStepAnswers'
import { suggestedMessage } from '../review/suggestions'
import { useArrival } from '../review/useArrival'
import { paths } from '../routes'

const card = 'rounded-md border border-line bg-panel'

const send = { returned: sendBack, rejected: reject }

/**
 * E08 · Rever pedido (UC17): the request, its files, its path and its history, and, for a
 * candidate of the current step, the decision. The receipts of the expenses are among its files (UC15);
 * the notes are UC19, and returning and rejecting UC18. The requester sees here why it was
 * returned or rejected, and «Corrigir pedido» opens a returned one to correct it (UC20).
 */
export function RequestPage() {
  const { reference = '' } = useParams()
  const profile = useProfile()
  const [opened, setOpened] = useState<Opened | null | 'failed'>(null)
  const [notice, setNotice] = useState<Notice | null>(useArrival().notice ?? null)

  useEffect(() => {
    let current = true
    openRequest(reference).then(
      (answer) => current && setOpened(answer),
      () => current && setOpened('failed'),
    )
    return () => {
      current = false
    }
  }, [reference])

  return (
    <AppShell profile={profile} active="inbox" mainClassName="max-w-detail gap-6">
      <Flash notice={notice} onClose={() => setNotice(null)} />
      {opened === null && (
        <p role="status" className="m-0 text-ink-2">
          A carregar…
        </p>
      )}
      {opened === 'failed' && (
        <p role="alert" className="m-0 font-semibold text-error">
          Não foi possível abrir o pedido. Recarregue a página daqui a pouco.
        </p>
      )}
      {opened !== null && opened !== 'failed' && !opened.found && (
        <p role="alert" className="m-0 font-semibold text-error">
          {/* Who takes no part in it must not learn that it exists */}
          Não há nenhum pedido {reference}.
        </p>
      )}
      {opened !== null && opened !== 'failed' && opened.found && <Review request={opened.request} onRefused={setNotice} />}
    </AppShell>
  )
}

function Review({ request: r, onRefused }: { request: ReviewRequest; onRefused: (notice: Notice) => void }) {
  const navigate = useNavigate()
  const headingRef = useRef<HTMLHeadingElement>(null)
  useFocusOnArrival(headingRef)
  const [historyOpen, setHistoryOpen] = useState(false)
  // The reviewer's own notes, by field (UC19)
  const [notes, setNotes] = useState<Record<string, Note>>(() => Object.fromEntries(r.notes.map((n) => [n.field, n])))
  const noteOn = (field: string, label: string) => (
    <FieldNotes
      task={r.task}
      field={field}
      label={label}
      mine={notes[field]}
      from={r.notesFrom.filter((n) => n.field === field)}
      requester={r.requester.name}
      onChange={(changed, note) =>
        setNotes((all) => {
          const next = { ...all }
          if (note) next[changed] = note
          else delete next[changed]
          return next
        })
      }
      onNotice={onRefused}
    />
  )
  const [busy, setBusy] = useState(false)
  // The final validation (UC22): the checks, and the confirmation of the certificate's dates that «Validar e fechar» needs
  const [datesAccepted, setDatesAccepted] = useState(false)
  const [datesError, setDatesError] = useState<string | null>(null)
  const datesRef = useRef<HTMLInputElement>(null)
  const mismatched = failedFields(r.checks)
  const confirmDates = r.task !== null && r.finalValidation && datesFailed(r.checks)
  // The answers to the step's own questions, given with «Aprovar» (#102)
  const stepAnswers = useStepAnswers(r.task, r.stepForm)

  const current = r.path.findIndex((s) => s.id === r.currentStep)
  // The history by entry: a line that continues an entry goes under it (UC25)
  const history = entries(r.history)

  // «Libertar a tarefa»: back to every candidate, and to the inbox. If the step before is being changed, who is changing it.
  async function releaseIt(task: string) {
    setBusy(true)
    try {
      const outcome = await release(task)
      const state: ReviewState = { notice: outcome.done ? releasedNotice : refusedNotice(outcome.reason) }
      navigate(paths.inbox, { state })
    } catch {
      setBusy(false)
      onRefused(releaseFailed)
    }
  }

  // Decides, and goes to the inbox with the notice and «Desfazer». If someone acted first, with who.
  async function decide(decision: string, task: string, deciding: Promise<Outcome<Decided>>, reasons?: string[]) {
    setBusy(true)
    try {
      const outcome = await deciding
      const state: ReviewState = outcome.done
        ? { notice: decidedNotice(decision, r.reference, r.outcomes[decision], r.requester, reasons), undo: { task, reference: r.reference } }
        : { notice: refusedNotice(outcome.reason) }
      navigate(paths.inbox, { state })
    } catch {
      setBusy(false)
      onRefused(failedNotice(decision))
    }
  }

  // With the step's questions, «Aprovar» sends their answers, once they are right
  async function approveIt(task: string) {
    if (!r.stepForm) return decide('approved', task, approve(task))
    const answers = stepAnswers.checked()
    if (!answers) return
    setBusy(true)
    await stepAnswers.keepNow()
    let approval: Awaited<ReturnType<typeof approve>>
    try {
      approval = await approve(task, answers)
    } catch {
      setBusy(false)
      return onRefused(failedNotice('approved'))
    }
    if (!approval.done && 'fields' in approval) {
      setBusy(false)
      return stepAnswers.refuse(approval.fields)
    }
    return decide('approved', task, Promise.resolve(approval))
  }

  // «Validar e fechar»: asks first, since closing cannot be undone, and only when the dates are settled
  const [confirming, setConfirming] = useState(false)
  // The box takes the focus when it has an error, once the dialog (if any) has gone and given it back to its opener
  useEffect(() => {
    if (datesError) datesRef.current?.focus()
  }, [datesError])
  const closing = useRef(false)

  function startClosing() {
    if (confirmDates && !datesAccepted) {
      setDatesError(datesRequired)
      datesRef.current?.focus()
      return
    }
    setConfirming(true)
  }

  async function closeIt(task: string) {
    if (closing.current) return
    closing.current = true
    setBusy(true)
    try {
      const outcome = await close(task, datesAccepted)
      if (outcome.done) navigate(paths.inbox, { state: closedState(outcome.result) satisfies ReviewState })
      else if ('invalid' in outcome && outcome.invalid === datesRequired) {
        setBusy(false)
        setConfirming(false)
        setDatesError(datesRequired)
      } else if ('reason' in outcome) navigate(paths.inbox, { state: { notice: refusedNotice(outcome.reason) } satisfies ReviewState })
      else {
        setBusy(false)
        setConfirming(false)
        onRefused(closeFailed)
      }
    } catch {
      setBusy(false)
      setConfirming(false)
      onRefused(closeFailed)
    } finally {
      closing.current = false
    }
  }

  const endIt = (task: string, outcome: EndOutcome, why: Why) => decide(outcome, task, send[outcome](task, why), why.reasons)

  return (
    <>
      <header className="flex flex-col gap-3.5">
        <Button variant="secondary" size="l" icon="arrowLeft" className="self-start" to={paths.inbox}>
          Anterior<span className="sr-only">: Caixa de tarefas</span>
        </Button>
        <h1 ref={headingRef} tabIndex={-1} className="m-0 text-headline-lg outline-none">
          {r.workflow} · <span className="text-orange">{r.requester.name}</span>
        </h1>
        <div className="flex flex-wrap items-center gap-2">
          {r.version > 1 && (
            <Chip tone="info" icon="pen">
              Versão {r.version}
            </Chip>
          )}
          <span className="text-[14px] text-ink-3 tabular-nums">
            {[r.requester.jobTitle, r.requester.unit].filter(Boolean).join(', ')} · {r.reference}
          </span>
        </div>
      </header>

      {r.mine ? (
        <section aria-labelledby="titulo-estado-pedido" className={cx(card, 'flex flex-col gap-3 px-6.5 py-5')}>
          <h2 id="titulo-estado-pedido" className="m-0 flex items-center gap-2 text-title-sm font-semibold">
            <Icon name="history" size={18} className="text-accent-ink" />
            Estado do pedido
          </h2>
          <p className="m-0 text-[17px] leading-6 font-semibold">{r.state}</p>
          <ol className="m-0 flex list-none flex-col p-0">
            {r.stateChanges
              .slice()
              .reverse()
              .map((c, i) => (
                <li key={i} className="flex flex-wrap gap-x-4 gap-y-0.5 border-t border-line py-2.5 text-[14px] leading-[21px]">
                  <span className="flex-[0_0_140px] text-ink-3 tabular-nums">{dateTime(c.at)}</span>
                  <span className="flex-[1_1_260px]">{c.text}</span>
                </li>
              ))}
          </ol>
        </section>
      ) : (
        <section aria-label="Passos do procedimento" className={cx(card, 'px-6 pt-5 pb-4')}>
          <ProcedureProgress
            steps={r.path.map((s) => ({ label: s.name, meta: s.handledBy }))}
            current={Math.max(0, current)}
            estado={progress[r.status] ?? ''}
          />
        </section>
      )}

      {r.mine && r.decision && <WhyItEnded reference={r.reference} status={r.status} decision={r.decision} notes={r.notesFrom.length} />}

      <div className="flex flex-wrap items-start gap-7">
        <div className="flex min-w-0 flex-[999_1_560px] flex-col gap-6">
          <section aria-labelledby="titulo-requerente" className={cx(card, 'flex flex-col gap-2.5 px-6.5 py-5.5')}>
            <h2 id="titulo-requerente" className="m-0 text-title-sm font-semibold">
              Requerente
            </h2>
            <dl className="m-0 flex flex-wrap gap-x-6 gap-y-2.5">
              {[
                { rot: 'Nome', v: r.requester.name },
                { rot: 'Cargo', v: r.requester.jobTitle },
                { rot: 'Unidade orgânica', v: r.requester.unit },
                { rot: 'Chefia direta', v: r.requester.manager },
              ].map((row) => (
                <div key={row.rot} className="flex flex-[1_1_200px] flex-col gap-0.5">
                  <dt className="text-label-sm leading-[18px] font-semibold text-ink-3">{row.rot}</dt>
                  <dd className="m-0 text-[15px] leading-[22px]">{row.v || '—'}</dd>
                </div>
              ))}
            </dl>
          </section>

          <section aria-labelledby="titulo-dados" className={cx(card, 'flex flex-col gap-1.5 px-6.5 pt-5.5 pb-3')}>
            <h2 id="titulo-dados" className="m-0 text-title-sm font-semibold">
              Dados do pedido
            </h2>
            <dl className="m-0 flex flex-col">
              {r.answers.map((a) => (
                <div key={a.field} className="flex flex-wrap gap-x-5 gap-y-1 border-t border-line py-3">
                  <dt className="flex-[0_0_190px] pt-2 text-[14px] leading-5 font-semibold text-ink-2">{a.label}</dt>
                  <dd className="m-0 flex min-w-0 flex-[1_1_320px] flex-col gap-1">
                    <div className="flex min-h-10 flex-wrap items-center gap-x-3 gap-y-2">
                      <span className="flex-[1_1_200px] text-[16px] leading-6 tabular-nums [overflow-wrap:anywhere]">{shown(a.type, a.value)}</span>
                      {mismatched.has(a.field) && <MismatchLabel />}
                      {a.changed && (
                        <Chip tone="info" icon="pen">
                          Alterado
                        </Chip>
                      )}
                    </div>
                    {a.changed && <span className="text-[14px] leading-5 text-ink-3 tabular-nums">Antes: {shown(a.type, a.previous)}</span>}
                    {noteOn(a.field, a.label)}
                  </dd>
                </div>
              ))}
            </dl>
          </section>

          {r.stepAnswers.map((s, k) => (
            <section key={s.step} aria-labelledby={'titulo-passo-' + k} className={cx(card, 'flex flex-col gap-1.5 px-6.5 pt-5.5 pb-3')}>
              <h2 id={'titulo-passo-' + k} className="m-0 text-title-sm font-semibold">
                {s.step}
              </h2>
              <p className="m-0 text-[14px] leading-5 text-ink-3">Respondido por {s.by}</p>
              <dl className="m-0 flex flex-col">
                {s.answers.map((a) => (
                  <div key={a.label} className="flex flex-wrap gap-x-5 gap-y-1 border-t border-line py-3">
                    <dt className="flex-[0_0_190px] text-[14px] leading-5 font-semibold text-ink-2">{a.label}</dt>
                    <dd className="m-0 flex-[1_1_320px] text-[16px] leading-6 tabular-nums [overflow-wrap:anywhere]">{shown(a.type, a.value)}</dd>
                  </div>
                ))}
                {s.files.map((f) => (
                  <div key={f.id} className="flex flex-wrap items-center gap-x-3.5 gap-y-2 border-t border-line py-3">
                    <dt className="sr-only">Ficheiro</dt>
                    <dd className="m-0 flex min-w-0 flex-1 flex-wrap items-center gap-3">
                      <span className="min-w-0 flex-[1_1_200px] text-[15px] font-semibold [overflow-wrap:anywhere]">{f.filename}</span>
                      <a href={fileUrl(r.reference, f.id)} target="_blank" rel="noreferrer" className={cx(secondarySmall, 'no-underline')}>
                        <Icon name="eye" size={16} />
                        Ver<span className="sr-only"> {f.filename}</span>
                      </a>
                    </dd>
                  </div>
                ))}
              </dl>
            </section>
          ))}

          <section aria-labelledby="titulo-ficheiros" className={cx(card, 'flex flex-col gap-3.5 px-6.5 py-5.5')}>
            <h2 id="titulo-ficheiros" className="m-0 text-title-sm font-semibold">
              Ficheiros · {r.files.length}
            </h2>
            <ul className="m-0 flex list-none flex-col p-0">
              {r.files.map((f, i) => (
                <li key={f.id} className={cx('flex flex-wrap items-center gap-x-3.5 gap-y-2.5 py-3', i > 0 && 'border-t border-line')}>
                  <span aria-hidden="true" className="grid size-10 shrink-0 place-items-center rounded-tile bg-soft text-accent-ink">
                    <Icon name="fileText" size={20} />
                  </span>
                  <span className="min-w-0 flex-[1_1_200px] text-[15px] font-semibold [overflow-wrap:anywhere]">{f.filename}</span>
                  {f.version > 1 && f.version === r.version && (
                    <Chip tone="info" icon="plus">
                      Novo na versão {f.version}
                    </Chip>
                  )}
                  <a href={fileUrl(r.reference, f.id)} target="_blank" rel="noreferrer" className={cx(secondarySmall, 'no-underline')}>
                    <Icon name="eye" size={16} />
                    Ver<span className="sr-only"> {f.filename}</span>
                  </a>
                  <div className="flex basis-full flex-col gap-2">{noteOn(fileField(f.id), f.filename)}</div>
                </li>
              ))}
            </ul>
          </section>

          {!r.mine && (
            <section aria-labelledby="titulo-historico" className={cx(card, 'flex flex-col py-4 pr-5 pl-6.5')}>
              <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
                <h2 id="titulo-historico" className="m-0 flex flex-[1_1_220px] items-center gap-2 text-[16px] leading-6 font-semibold">
                  <Icon name="history" size={18} className="text-accent-ink" />
                  Histórico do pedido · {history.length === 1 ? '1 registo' : `${history.length} registos`}
                </h2>
                <button
                  type="button"
                  className={secondarySmall}
                  aria-expanded={historyOpen}
                  aria-controls="lista-historico"
                  onClick={() => setHistoryOpen((v) => !v)}
                >
                  <Icon name={historyOpen ? 'chevronUp' : 'eye'} size={16} />
                  {historyOpen ? 'Esconder histórico' : 'Ver histórico'}
                </button>
              </div>
              {historyOpen && (
                <ol id="lista-historico" className="m-0 mt-3.5 flex animate-surge list-none flex-col p-0">
                  {history
                    .slice()
                    .reverse()
                    .map((entry, i) => (
                      <li key={i} className="flex flex-wrap gap-x-4 gap-y-0.5 border-t border-line py-2.5 text-[14px] leading-[21px]">
                        <span className="flex-[0_0_140px] text-ink-3 tabular-nums">{dateTime(entry[0].at)}</span>
                        <span className="flex flex-[1_1_260px] flex-col gap-0.5">
                          {entry.map((h, j) => (
                            <Fragment key={j}>
                              <span className={cx(h.continues && 'text-ink-2')}>{h.text}</span>
                              {h.message && <span className="text-ink-2 [overflow-wrap:anywhere]">«{h.message}»</span>}
                              {h.answers.map((a) => (
                                <span key={a.label} className="text-ink-2 tabular-nums [overflow-wrap:anywhere]">
                                  {a.label}: {shown(a.type, a.value)}
                                </span>
                              ))}
                            </Fragment>
                          ))}
                        </span>
                      </li>
                    ))}
                </ol>
              )}
            </section>
          )}
        </div>

        <div className="sticky top-4 flex max-w-full flex-[1_1_340px] flex-col gap-5">
          {r.task ? (
            <section aria-labelledby="titulo-decisao" className="edge flex flex-col gap-4 rounded-md bg-soft p-6">
              <h2 id="titulo-decisao" className="m-0 text-title-lg font-semibold">
                A sua decisão
              </h2>
              <p className="m-0 flex items-start gap-2 text-[14px] leading-[21px] text-ink-2">
                <Icon name="message" size={16} className="mt-px text-accent-ink" />
                <span>{notesSummary(Object.keys(notes).length, r)}</span>
              </p>
              {r.finalValidation && r.checks.length > 0 && <FinalChecks checks={r.checks} />}
              {confirmDates && (
                <DatesConfirmation
                  checked={datesAccepted}
                  onChange={(accepted) => {
                    setDatesAccepted(accepted)
                    setDatesError(null)
                  }}
                  error={datesError}
                  inputRef={datesRef}
                />
              )}
              <div className="flex flex-col gap-2.5" role="group" aria-label="Decisão">
                <EndMenus
                  requester={r.requester}
                  reasons={{ returned: r.path[current]?.returnReasons ?? [], rejected: r.path[current]?.rejectReasons ?? [] }}
                  outcomes={r.outcomes}
                  notes={Object.keys(notes).length}
                  suggest={(reason) => suggestedMessage(reason, r.answers)}
                  busy={busy}
                  onDecide={(outcome, why) => endIt(r.task as string, outcome, why)}
                />
                {r.stepForm && !r.finalValidation && <StepQuestions answers={stepAnswers} />}
                {r.finalValidation ? (
                  <Button id="btn-fechar" size="l" icon="check" iconSize={20} disabled={busy} onClick={startClosing}>
                    Validar e fechar
                  </Button>
                ) : (
                  <Button
                    id="btn-aprovar"
                    size="l"
                    icon="check"
                    iconSize={20}
                    disabled={busy || stepAnswers.uploading}
                    onClick={() => approveIt(r.task as string)}
                  >
                    Aprovar
                  </Button>
                )}
              </div>
              <p className="-mt-1.5 mb-0 text-center text-label-sm leading-[19px] text-ink-2">
                {r.finalValidation
                  ? 'Fecha o procedimento e gera a ordem de reembolso.'
                  : goesTo(r.outcomes.approved, firstName(r.requester.name), 'Fecha o procedimento.')}
              </p>
              <Button variant="secondary" icon="reset" className="w-full" disabled={busy} onClick={() => releaseIt(r.task as string)}>
                Libertar a tarefa
              </Button>
            </section>
          ) : (
            <section aria-labelledby="titulo-estado" className="edge flex flex-col gap-3 rounded-md bg-soft p-6">
              <h2 id="titulo-estado" className="m-0 text-title-lg font-semibold">
                Estado
              </h2>
              <p className="m-0 text-[15px] leading-[23px]">{stateText(r, current)}</p>
            </section>
          )}
        </div>
      </div>
      {confirming && (
        <CloseDialog
          reference={r.reference}
          busy={busy}
          returnFocusTo="btn-fechar"
          onCancel={() => setConfirming(false)}
          onConfirm={() => closeIt(r.task as string)}
        />
      )}
    </>
  )
}

const datesRequired = 'Para fechar, confirme as datas ou devolva o pedido.'

// The progress line's name for each status of the request; none while it goes on
const progress: Record<string, 'devolvido' | 'rejeitado' | 'fechado' | undefined> = { returned: 'devolvido', rejected: 'rejeitado', closed: 'fechado' }

// For the requester: who returned or rejected the request, why, and what they wrote (UC18 #8), and
// «Corrigir pedido» on a returned one (UC20)
function WhyItEnded({ reference, status, decision, notes }: { reference: string; status: string; decision: Decision; notes: number }) {
  const rejected = status === 'rejected'
  const told = [decision.message && `«${decision.message}»`, notes > 0 && 'As notas aparecem junto dos campos.'].filter(Boolean).join(' ')
  return (
    <section
      aria-labelledby="titulo-motivo"
      className={cx('edge flex flex-col gap-2.5 rounded-md px-5.5 py-4.5', rejected ? 'bg-error-soft' : 'bg-warning-soft')}
    >
      <h2 id="titulo-motivo" className="m-0 text-[17px] leading-6 font-semibold">
        {rejected ? 'Rejeitado por' : 'Devolvido para correção por'} {decision.by}
        {decision.reasons.length > 0 && (decision.reasons.length === 1 ? ' · motivo:' : ' · motivos:')}
      </h2>
      {decision.reasons.length > 0 && (
        <ul className="m-0 flex flex-col gap-0.5 pl-5.5 text-[15px] leading-[23px] font-semibold">
          {decision.reasons.map((reason) => (
            <li key={reason}>{reason}</li>
          ))}
        </ul>
      )}
      {told && <p className="m-0 text-[15px] leading-[23px] [overflow-wrap:anywhere]">{told}</p>}
      {status === 'returned' && (
        <Button to={paths.correction(reference)} variant="primary" size="s" iconRight="arrowRight" iconSize={18} className="self-start">
          Corrigir pedido
        </Button>
      )}
    </section>
  )
}

// For whoever looks without deciding: who is changing the step before, who has the request in review, or where it is
function stateText(r: ReviewRequest, current: number) {
  // The requester sees the state, never the step or a review in progress (UC25); UC18's «Estado» still says who returned or rejected
  if (r.mine && !r.decision) return r.state ?? '—'
  if (r.waiting) return `Aguarde um momento, ${r.waiting}, está a alterar o passo anterior.`
  if (r.status === 'closed') return 'Concluído.'
  if (r.decision && r.status === 'returned') return `Devolvido para correção por ${r.decision.by}.`
  if (r.decision && r.status === 'rejected') return `Rejeitado por ${r.decision.by}: ${r.decision.reasons.join('; ')}.`
  if (r.reviewer) return `Em revisão por ${r.reviewer}.`
  return current >= 0 ? `No passo «${r.path[current].name}», com ${r.path[current].handledBy}.` : '—'
}

// The prototype's summary of the reviewer's notes, in «A sua decisão»
function notesSummary(n: number, r: ReviewRequest) {
  if (n === 0) return 'Ainda não deixou notas. Use «Nota» junto de um campo para assinalar um problema.'
  const left = n === 1 ? 'Deixou 1 nota.' : `Deixou ${n} notas.`
  return r.outcomes.returned?.kind === 'requester' ? `${left} Se devolver, as notas vão para ${firstName(r.requester.name)} junto dos campos.` : left
}

// The lines of the history, oldest first, grouped into entries: a line that continues an entry
// («Passou ao passo …») belongs to the one before it
function entries(lines: HistoryLine[]) {
  const grouped: HistoryLine[][] = []
  for (const line of lines) {
    const last = grouped.at(-1)
    if (line.continues && last) last.push(line)
    else grouped.push([line])
  }
  return grouped
}
