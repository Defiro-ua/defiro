import type { Closed, Destination } from '../api/engine'
import type { Notice, Tone } from '../components/Flash'
import { withJobTitle } from './people'

type Requester = { name: string; jobTitle: string | null }

/**
 * What a page passes to the next one in the router's state: the notice to show there and, after a
 * decision, the task whose decision «Desfazer» reverses and, after closing the procedure, the reference whose
 * document «Ver documento» opens.
 */
export type ReviewState = { notice?: Notice; undo?: { task: string; reference: string }; document?: string }

const decided: Record<string, { tom: Tone; titulo: string; end?: string }> = {
  // Closing the procedure is `closedNotice`
  approved: { tom: 'ok', titulo: 'Pedido aprovado' },
  returned: { tom: 'warn', titulo: 'Pedido devolvido para correção', end: 'foi encerrado.' },
  rejected: { tom: 'bad', titulo: 'Pedido rejeitado', end: 'foi encerrado.' },
}

function where(destination: Destination | undefined, requester: Requester, end?: string) {
  if (destination?.kind === 'review') return `seguiu para o passo «${destination.step}», com ${destination.handledBy}.`
  if (destination?.kind === 'requester') return `voltou para ${withJobTitle(requester)}.`
  return end
}

/** After the last step: the document is made, and `requester` is «Nome (Cargo)» */
export const closingNotice = (reference: string, requester: string): Notice => ({
  tom: 'ok',
  titulo: 'Procedimento fechado',
  texto: `${reference}: foi gerado o documento final. ${requester} já o pode transferir.`,
})

/** The notice of a procedure closed at the final validation (UC22) */
export const closedNotice = (closed: Closed): Notice =>
  closingNotice(closed.reference, closed.requesterJobTitle ? `${closed.requesterName} (${closed.requesterJobTitle})` : closed.requesterName)

/** What the inbox gets after closing: the notice and «Ver documento», never «Desfazer» (closing is final) */
export const closedState = (closed: Closed): ReviewState => ({ notice: closedNotice(closed), document: closed.reference })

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
export const closeFailed = failed('Não foi possível fechar o pedido')
export const takeFailed = failed('Não foi possível abrir a tarefa')
export const releaseFailed = failed('Não foi possível libertar a tarefa')

const decisionFailed: Record<string, Notice> = {
  approved: failed('Não foi possível aprovar'),
  returned: failed('Não foi possível devolver o pedido'),
  rejected: failed('Não foi possível rejeitar o pedido'),
}

export const failedNotice = (outcome: string) => decisionFailed[outcome]

export const documentFailed = failed('Não foi possível abrir o documento')

export const savedNotice = (filename: string): Notice => ({ tom: 'ok', titulo: 'PDF guardado', texto: `${filename} foi guardado.` })

export const releasedNotice: Notice = { tom: 'ok', titulo: 'Tarefa libertada' }

/** «22/11/2026», in the organization's time */
export function date(iso: string) {
  return new Date(iso).toLocaleDateString('pt-PT', { timeZone: 'Europe/Lisbon', day: '2-digit', month: '2-digit', year: 'numeric' })
}

/** «22/11/2026 18:32», in the organization's time, as the prototype shows dates (fmtDateTime) */
export function dateTime(iso: string) {
  const at = new Date(iso)
  const time = at.toLocaleTimeString('pt-PT', { timeZone: 'Europe/Lisbon', hour: '2-digit', minute: '2-digit' })
  return `${date(iso)} ${time}`
}
