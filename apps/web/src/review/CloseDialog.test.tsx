import { fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { CloseDialog } from './CloseDialog'

// jsdom has no modal <dialog>
beforeEach(() => {
  HTMLDialogElement.prototype.showModal = function (this: HTMLDialogElement) {
    this.setAttribute('open', '')
  }
  HTMLDialogElement.prototype.close = function (this: HTMLDialogElement) {
    this.removeAttribute('open')
    this.dispatchEvent(new Event('close'))
  }
})

describe('CloseDialog', () => {
  it('asks the question, says it cannot be undone, and starts on «Cancelar»', async () => {
    render(<CloseDialog reference="AC-2026-0147" busy={false} returnFocusTo="opener" onCancel={vi.fn()} onConfirm={vi.fn()} />)

    const dialog = await screen.findByRole('dialog', { name: 'Validar e fechar o procedimento?' })
    expect(dialog).toHaveTextContent('AC-2026-0147 fica fechado e é gerada a ordem de reembolso. Um procedimento fechado não pode ser reaberto.')
    expect(screen.getByRole('button', { name: 'Cancelar' })).toHaveFocus()
  })

  it('cancels with the button and with Escape, and confirms with the other button', async () => {
    const onCancel = vi.fn()
    const onConfirm = vi.fn()
    render(<CloseDialog reference="AC-2026-0147" busy={false} returnFocusTo="opener" onCancel={onCancel} onConfirm={onConfirm} />)

    await userEvent.click(screen.getByRole('button', { name: 'Cancelar' }))
    await userEvent.keyboard('{Escape}')
    expect(onCancel).toHaveBeenCalledTimes(2)
    expect(onConfirm).not.toHaveBeenCalled()

    await userEvent.click(screen.getByRole('button', { name: 'Validar e fechar' }))
    expect(onConfirm).toHaveBeenCalledTimes(1)
  })

  it("disables both buttons and ignores Escape and the browser's cancel while it is closing", () => {
    const onCancel = vi.fn()
    render(<CloseDialog reference="AC-2026-0147" busy returnFocusTo="opener" onCancel={onCancel} onConfirm={vi.fn()} />)

    expect(screen.getByRole('button', { name: 'Cancelar' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Validar e fechar' })).toBeDisabled()
    const dialog = screen.getByRole('dialog')
    fireEvent.keyDown(dialog, { key: 'Escape' })
    const notPrevented = fireEvent(dialog, new Event('cancel', { cancelable: true }))
    expect(notPrevented).toBe(false)
    expect(onCancel).not.toHaveBeenCalled()
  })

  it('gives the focus back to the button that opened it, even when a click did not focus that button', () => {
    function Page({ open }: { open: boolean }) {
      return (
        <>
          <button id="opener">Validar e fechar</button>
          {open && <CloseDialog reference="AC-2026-0147" busy={false} returnFocusTo="opener" onCancel={vi.fn()} onConfirm={vi.fn()} />}
        </>
      )
    }
    const { rerender } = render(<Page open />)
    expect(document.getElementById('opener')).not.toHaveFocus()

    rerender(<Page open={false} />)

    expect(document.getElementById('opener')).toHaveFocus()
  })
})
