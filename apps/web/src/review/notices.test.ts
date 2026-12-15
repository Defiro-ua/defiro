import { describe, expect, it } from 'vitest'
import { closedNotice, closedState, closeFailed, dateTime, decidedNotice } from './notices'

describe('the review notices and dates', () => {
  it('shows a date and time as the prototype does, in the organization’s time', () => {
    expect(dateTime('2026-11-22T18:32:00Z')).toBe('22/11/2026 18:32')
    // Summer time in Lisbon is an hour ahead of UTC
    expect(dateTime('2026-07-01T08:05:00Z')).toBe('01/07/2026 09:05')
  })

  const requester = { name: 'Ana Ferreira', jobTitle: 'Técnica Superior' }
  const review = { kind: 'review' as const, step: 'Verificação financeira', handledBy: 'Divisão Financeira' }
  const back = { kind: 'requester' as const, step: 'Pedido', handledBy: null }
  const end = { kind: 'end' as const, step: null, handledBy: null }

  it('tells screen readers where the approved request went', () => {
    expect(decidedNotice('approved', 'AC-2026-0147', review, requester)).toEqual({
      tom: 'ok',
      titulo: 'Pedido aprovado',
      texto: 'AC-2026-0147 seguiu para o passo «Verificação financeira», com Divisão Financeira.',
      detalhe: undefined,
    })
    expect(decidedNotice('approved', 'AC-2026-0147', end, requester).texto).toBeUndefined()
  })

  it('tells where a returned or rejected request went, and shows the reasons', () => {
    expect(decidedNotice('returned', 'AC-2026-0147', back, requester, ['Preenchido incorretamente', 'Falta documento comprovativo'])).toEqual({
      tom: 'warn',
      titulo: 'Pedido devolvido para correção',
      texto: 'AC-2026-0147 voltou para Ana Ferreira, Técnica Superior.',
      detalhe: 'Motivos: Preenchido incorretamente; Falta documento comprovativo.',
    })
    expect(decidedNotice('rejected', 'AC-2026-0147', end, requester, ['Fora do prazo legal'])).toEqual({
      tom: 'bad',
      titulo: 'Pedido rejeitado',
      texto: 'AC-2026-0147 foi encerrado.',
      detalhe: 'Motivo: Fora do prazo legal.',
    })
  })

  it('tells the same way where any decision went', () => {
    expect(decidedNotice('returned', 'AC-2026-0147', review, requester).texto).toMatch(/seguiu para o passo «Verificação financeira»/)
    expect(decidedNotice('approved', 'AC-2026-0147', back, requester).texto).toBe('AC-2026-0147 voltou para Ana Ferreira, Técnica Superior.')
  })

  describe('closing the procedure', () => {
    const closed = {
      task: 't1',
      reference: 'AC-2026-0147',
      filename: 'ordem_reembolso_AC-2026-0147.pdf',
      requesterName: 'Pedro Sousa',
      requesterJobTitle: 'Técnico Superior',
    }

    it('says the document was made, and who may download it', () => {
      expect(closedNotice(closed)).toEqual({
        tom: 'ok',
        titulo: 'Procedimento fechado',
        texto: 'AC-2026-0147: foi gerado o documento final. Pedro Sousa (Técnico Superior) já o pode transferir.',
      })
    })

    it('leaves out the parentheses when the requester has no job title', () => {
      expect(closedNotice({ ...closed, requesterJobTitle: null }).texto).toBe('AC-2026-0147: foi gerado o documento final. Pedro Sousa já o pode transferir.')
    })

    it('offers the document and never «Desfazer»', () => {
      const state = closedState(closed)
      expect(state.notice).toEqual(closedNotice(closed))
      expect(state.document).toBe('AC-2026-0147')
      expect(state).not.toHaveProperty('undo')
    })

    it('words the failure', () => {
      expect(closeFailed).toEqual({ tom: 'bad', titulo: 'Não foi possível fechar o pedido', texto: 'Tente outra vez daqui a pouco.' })
    })
  })
})
