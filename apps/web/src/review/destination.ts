import type { Destination } from '../api/engine'

/** What the reviewer is told before deciding: where the workflow takes the request */
export function goesTo(destination: Destination | undefined, requesterFirstName: string, whenItEnds: string): string {
  if (!destination) return ''
  if (destination.kind === 'review') return `Segue para o passo «${destination.step}», com ${destination.handledBy}.`
  return destination.kind === 'requester' ? `O pedido volta para ${requesterFirstName} corrigir.` : whenItEnds
}
