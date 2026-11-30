import { useState } from 'react'
import type { Destination } from '../api/engine'
import { Button, type ButtonVariant } from '../components/Button'
import { FieldError, Req } from '../components/form'
import { Icon, type IconName } from '../components/Icon'
import { cx } from '../lib/cx'
import { focusSoon } from '../lib/focus'
import { describedBy } from '../lib/formStyles'
import { CountedText } from './CountedText'
import { goesTo } from './destination'
import { firstName, withJobTitle } from './people'

export type EndOutcome = 'returned' | 'rejected'
export type Why = { reasons: string[]; message: string }

type Kind = {
  outcome: EndOutcome
  label: string
  question: string
  icon: IconName
  confirm: ButtonVariant
  border: string
  /** Whether the reviewer's notes may stand for the message */
  notesExplain: boolean
  help: (notes: number) => string
  missing: (requester: string) => string
}

/** What each decision asks; where it takes the request is the workflow's */
const kinds: Kind[] = [
  {
    outcome: 'returned',
    label: 'Devolver para correção',
    question: 'Porque devolve o pedido?',
    icon: 'reset',
    confirm: 'primary',
    border: 'border-orange',
    notesExplain: true,
    help: (notes) =>
      notes > 0
        ? 'As notas que deixou nos campos já explicam o que corrigir. Pode acrescentar uma mensagem.'
        : 'Obrigatória: não deixou notas nos campos, por isso diga aqui o que tem de ser corrigido.',
    missing: (requester) => `Diga a ${requester} o que tem de corrigir: escreva a mensagem ou deixe uma nota no campo.`,
  },
  {
    outcome: 'rejected',
    label: 'Rejeitar o pedido',
    question: 'Porque rejeita o pedido?',
    icon: 'x',
    confirm: 'danger',
    border: 'border-error',
    // The notes do not go with a rejection (Pedro, 2026-11-23)
    notesExplain: false,
    help: () => 'Explique a razão da rejeição.',
    missing: (requester) => `Diga a ${requester} a razão da rejeição: escreva a mensagem.`,
  },
]

type Props = {
  requester: { name: string; jobTitle: string | null }
  /** The reasons of the step for each decision, as the workflow has them */
  reasons: Record<EndOutcome, string[]>
  /** Where the workflow takes the request with each decision */
  outcomes: Record<string, Destination>
  /** How many notes the reviewer left */
  notes: number
  /** What choosing a reason writes in the message, or nothing */
  suggest: (reason: string) => string
  busy: boolean
  onDecide: (outcome: EndOutcome, why: Why) => void
}

/**
 * Returning and rejecting (UC18), as in the prototype: two buttons, each opening its own list of
 * reasons and the message. Each is there only where the workflow offers it: a transition, and
 * reasons of the step for it (Pedro, 2026-11-29).
 */
export function EndMenus({ reasons, outcomes, ...common }: Props) {
  const [open, setOpen] = useState<EndOutcome | null>(null)
  return kinds
    .filter((kind) => outcomes[kind.outcome])
    .map((kind) => (
      <EndMenu
        key={kind.outcome}
        kind={kind}
        reasons={reasons[kind.outcome]}
        destination={outcomes[kind.outcome]}
        open={open === kind.outcome}
        onToggle={() => setOpen((now) => (now === kind.outcome ? null : kind.outcome))}
        {...common}
      />
    ))
}

type MenuProps = {
  kind: Kind
  reasons: string[]
  destination: Destination | undefined
  open: boolean
  onToggle: () => void
} & Omit<Props, 'reasons' | 'outcomes'>

// What is chosen and written stays while the menu is closed
function EndMenu({ kind, reasons, destination, open, onToggle, requester, notes, suggest, busy, onDecide }: MenuProps) {
  const [chosen, setChosen] = useState<string[]>([])
  const [message, setMessage] = useState('')
  const [wrong, setWrong] = useState<'reasons' | 'message' | null>(null)
  const first = firstName(requester.name)
  const messageRequired = !kind.notesExplain || notes === 0
  const goes = goesTo(destination, first, 'O pedido é encerrado e não pode ser corrigido.')
  const id = (part: string) => `${part}-${kind.outcome}`

  function close() {
    onToggle()
    setWrong(null)
    focusSoon(id('btn'))
  }

  function confirm() {
    const picked = reasons.filter((reason) => chosen.includes(reason))
    if (picked.length === 0) {
      setWrong('reasons')
      focusSoon(id('motivos'))
      return
    }
    const text = message.trim()
    if (messageRequired && !text) {
      setWrong('message')
      focusSoon(id('msg'))
      return
    }
    onDecide(kind.outcome, { reasons: picked, message: text })
  }

  return (
    <div className="flex flex-col gap-2.5">
      <button
        type="button"
        id={id('btn')}
        aria-expanded={open}
        aria-controls={id('menu')}
        disabled={busy}
        onClick={() => {
          onToggle()
          setWrong(null)
        }}
        className={cx(
          'box-border inline-flex min-h-13 w-full items-center justify-start gap-2 rounded-pill border-emph px-4.5 text-[15px] font-semibold text-ink',
          open ? 'border-orange bg-accent-soft' : 'border-field bg-bg hover:bg-soft',
        )}
      >
        <Icon name={kind.icon} size={18} />
        <span className="flex-1 text-left">{kind.label}</span>
        <Icon name={open ? 'chevronUp' : 'chevronDown'} size={18} />
      </button>
      {open && (
        <div
          id={id('menu')}
          role="region"
          aria-labelledby={id('btn')}
          onKeyDown={(e) => {
            if (e.key === 'Escape') {
              e.stopPropagation()
              close()
            }
          }}
          className={cx('flex animate-surge flex-col gap-4 rounded-lg border-2 bg-bg p-4.5', kind.border)}
        >
          <fieldset
            id={id('motivos')}
            tabIndex={-1}
            aria-describedby={describedBy(id('ajuda'), wrong === 'reasons' && id('erro'))}
            className="m-0 flex flex-col gap-2 border-0 p-0 outline-none"
          >
            <legend className="mb-1 p-0 text-[15px] leading-[22px] font-semibold">
              {kind.question} <Req />
              <span className="sr-only"> (obrigatório)</span>
            </legend>
            <span id={id('ajuda')} className="-mt-0.5 text-label-sm leading-[19px] text-ink-3">
              {goes} Escolha um ou mais motivos.
            </span>
            {wrong === 'reasons' && <FieldError id={id('erro')}>Escolha pelo menos um motivo.</FieldError>}
            {reasons.map((reason) => {
              const on = chosen.includes(reason)
              return (
                <label
                  key={reason}
                  className={cx(
                    'choice-card box-border flex min-h-13 cursor-pointer items-center gap-3 rounded-item px-3.5 py-2.5',
                    on ? 'border-2 border-orange bg-accent-soft' : 'border border-line-strong bg-panel',
                  )}
                >
                  <input
                    type="checkbox"
                    value={reason}
                    checked={on}
                    onChange={() => {
                      setChosen((all) => (on ? all.filter((x) => x !== reason) : [...all, reason]))
                      if (!on && !message.trim()) setMessage(suggest(reason))
                      setWrong(null)
                    }}
                    className="m-0 size-5.5 shrink-0 accent-orange"
                  />
                  <span className="flex-1 text-[15px] leading-[21px] font-semibold">{reason}</span>
                </label>
              )
            })}
          </fieldset>
          <div className="flex flex-col gap-1.5">
            <label htmlFor={id('msg')} className="text-[15px] leading-[22px] font-semibold">
              Mensagem para {withJobTitle(requester)}{' '}
              {messageRequired ? (
                <>
                  <Req />
                  <span className="sr-only"> (obrigatório)</span>
                </>
              ) : (
                <span className="font-normal text-ink-3">(opcional)</span>
              )}
            </label>
            <span id={id('msg-ajuda')} className="text-label-sm leading-[19px] text-ink-3">
              {kind.help(notes)}
            </span>
            <CountedText
              id={id('msg')}
              rows={3}
              required={messageRequired}
              value={message}
              onChange={(text) => {
                setMessage(text)
                setWrong(null)
              }}
              help={id('msg-ajuda')}
              error={wrong === 'message' ? kind.missing(first) : ''}
              className="min-h-24"
            />
          </div>
          {kind.notesExplain && (
            <p className="m-0 flex items-start gap-2 text-[14px] leading-[21px] text-ink-2">
              <Icon name="message" size={16} className="mt-px text-accent-ink" />
              <span>{notesThatGo(notes)}</span>
            </p>
          )}
          <div className="flex flex-col gap-2.5">
            <Button variant="secondary" className="w-full" onClick={close}>
              Cancelar
            </Button>
            <Button id={id('confirmar')} variant={kind.confirm} className="w-full" disabled={busy} onClick={confirm}>
              {kind.label}
            </Button>
          </div>
        </div>
      )}
    </div>
  )
}

function notesThatGo(notes: number) {
  if (notes === 0) return 'Não deixou notas nos campos. Pode acrescentá-las com «Nota», junto de cada campo.'
  return notes === 1 ? 'Vai também a nota que deixou num campo.' : `Vão também as ${notes} notas que deixou nos campos.`
}
