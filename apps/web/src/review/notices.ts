import type { Destination } from '../api/engine'
import type { Notice, Tone } from '../components/Flash'
import { withJobTitle } from './people'

type Requester = { name: string; jobTitle: string | null }

/**
 * What a page passes to the next one in the router's state: the notice to show there and, after a
 * decision, the task whose decision «Desfazer» reverses.
 */
export type ReviewState = { notice?: Notice; undo?: { task: string; reference: string } }

const decided: Record<string, { tom: Tone; titulo: string; end?: string }> = {
  // Closing the procedure is UC22's
  approved: { tom: 'ok', titulo: 'Pedido aprovado' },
  returned: { tom: 'warn', titulo: 'Pedido devolvido para correção', end: 'foi encerrado.' },
  rejected: { tom: 'bad', titulo: 'Pedido rejeitado', end: 'foi encerrado.' },
}

function where(destination: Destination | undefined, requester: Requester, end?: string) {
  if (destination?.kind === 'review') return `seguiu para o passo «${destination.step}», com ${destination.handledBy}.`
  if (destination?.kind === 'requester') return `voltou para ${withJobTitle(requester)}.`
  return end
}

/**
 * The prototype's text of any decision: where the request went is read out to screen readers, and
 * the reasons are shown too (UC18 #8)
 */
export function decidedNotice(outcome: string, reference: string, destination: Destination | undefined, requester: Requester, reasons: string[] = []): Notice {
  const { tom, titulo, end } = decided[outcome]
  const went = where(destination, requester, end)
  return {
    tom,
    titulo,
    texto: went && `${reference} ${went}`,
    detalhe: reasons.length > 0 ? `${reasons.length === 1 ? 'Motivo' : 'Motivos'}: ${reasons.join('; ')}.` : undefined,
  }
}

const undone: Record<string, string> = { approved: 'Aprovação desfeita', returned: 'Devolução desfeita', rejected: 'Rejeição desfeita' }

export const undoneNotice = (decision: string): Notice => ({ tom: 'ok', titulo: undone[decision] })

/** The server's refusal, as the person is shown it: someone acted first, or it is too late to undo */
export const refusedNotice = (reason: string): Notice => ({ tom: 'warn', titulo: reason })

/** When the server cannot be reached; worded as the sign-out failure (AppShell). */
export const failed = (titulo: string): Notice => ({ tom: 'bad', titulo, texto: 'Tente outra vez daqui a pouco.' })

export const undoFailed = failed('Não foi possível desfazer')
export const takeFailed = failed('Não foi possível abrir a tarefa')
export const releaseFailed = failed('Não foi possível libertar a tarefa')

const decisionFailed: Record<string, Notice> = {
  approved: failed('Não foi possível aprovar'),
  returned: failed('Não foi possível devolver o pedido'),
  rejected: failed('Não foi possível rejeitar o pedido'),
}

export const failedNotice = (outcome: string) => decisionFailed[outcome]

export const releasedNotice: Notice = { tom: 'ok', titulo: 'Tarefa libertada' }

/** «22/11/2026 18:32», in the organization's time, as the prototype shows dates (fmtDateTime) */
export function dateTime(iso: string) {
  const at = new Date(iso)
  const zone = { timeZone: 'Europe/Lisbon' } as const
  const day = at.toLocaleDateString('pt-PT', { ...zone, day: '2-digit', month: '2-digit', year: 'numeric' })
  const time = at.toLocaleTimeString('pt-PT', { ...zone, hour: '2-digit', minute: '2-digit' })
  return `${day} ${time}`
}
