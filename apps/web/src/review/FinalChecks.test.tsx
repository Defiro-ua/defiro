import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import type { Check } from '../api/engine'
import { DatesConfirmation, FinalChecks } from './FinalChecks'

const passed: Check[] = [
  { name: 'certificate-dates', passed: true, message: 'As datas do certificado coincidem com a deslocação.', detail: null, fields: [] },
  { name: 'receipts', passed: true, message: '1 comprovativo junto.', detail: null, fields: [] },
  { name: 'previous-steps', passed: true, message: 'Aprovado em todos os passos anteriores.', detail: null, fields: [] },
]

const failed: Check = {
  name: 'certificate-dates',
  passed: false,
  message: 'As datas do certificado não coincidem com a deslocação.',
  detail: 'O certificado indica 09/11/2026 a 11/11/2026 e a deslocação foi de 09/11/2026 a 10/11/2026.',
  fields: ['certFim'],
}

describe('the final validation checks', () => {
  it('says «Confirmado:» before each passed check', () => {
    render(<FinalChecks checks={passed} />)
    const items = screen.getAllByRole('listitem')
    expect(items).toHaveLength(3)
    expect(items[1]).toHaveTextContent('Confirmado: 1 comprovativo junto.')
    expect(screen.queryByText(/Atenção:/)).not.toBeInTheDocument()
  })

  it('shows a failed check in bold red with «Atenção:» and its detail', () => {
    render(<FinalChecks checks={[failed, ...passed.slice(1)]} />)
    const item = screen.getAllByRole('listitem')[0]
    expect(item).toHaveTextContent('Atenção: As datas do certificado não coincidem com a deslocação.')
    expect(item).toHaveTextContent('O certificado indica 09/11/2026 a 11/11/2026 e a deslocação foi de 09/11/2026 a 10/11/2026.')
    const message = screen.getByText('As datas do certificado não coincidem com a deslocação.', { exact: false }).closest('span.font-bold')
    expect(message).toHaveClass('text-error', 'font-bold')
    expect(screen.getAllByText(/Confirmado:/)).toHaveLength(2)
  })
})

describe('the dates confirmation', () => {
  it('is required, has its help, and reports the change', async () => {
    const onChange = vi.fn()
    render(<DatesConfirmation checked={false} onChange={onChange} error={null} />)
    const box = screen.getByRole('checkbox', { name: /Verifiquei o certificado e aceito as datas como estão/ })
    expect(box).toBeRequired()
    expect(box).toHaveAccessibleDescription(/Obrigatório para validar e fechar\. Se não aceita as datas, use «Devolver para correção», em baixo\./)
    await userEvent.click(box)
    expect(onChange).toHaveBeenCalledWith(true)
  })

  it('ties its error to the checkbox', () => {
    render(<DatesConfirmation checked={false} onChange={() => {}} error="Para fechar, confirme as datas ou devolva o pedido." />)
    const box = screen.getByRole('checkbox')
    expect(box).toBeInvalid()
    expect(box).toHaveAccessibleDescription(/Para fechar, confirme as datas ou devolva o pedido\./)
  })
})
