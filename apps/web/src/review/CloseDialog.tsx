import { useEffect, useRef } from 'react'
import { Button } from '../components/Button'

type Props = {
  reference: string
  /** While the server closes the procedure: nothing can be chosen */
  busy: boolean
  /** The id of the button that opened the dialog, which gets the focus back (a click does not focus a button in every browser) */
  returnFocusTo: string
  onCancel: () => void
  onConfirm: () => void
}

/**
 * Asks before closing the procedure (UC22), since closing cannot be undone. It is open while it is
 * rendered, starts on «Cancelar», and gives the focus back to whatever opened it when it goes.
 */
export function CloseDialog({ reference, busy, returnFocusTo, onCancel, onConfirm }: Props) {
  const ref = useRef<HTMLDialogElement>(null)

  useEffect(() => {
    const d = ref.current
    if (d && !d.open) d.showModal()
    document.getElementById('fechar-cancelar')?.focus()
    return () => {
      if (d?.open) d.close()
      document.getElementById(returnFocusTo)?.focus()
    }
  }, [returnFocusTo])

  const cancel = () => {
    if (!busy) onCancel()
  }

  return (
    <dialog
      ref={ref}
      aria-labelledby="fechar-titulo"
      aria-describedby="fechar-texto"
      // The browser's own Escape would close the dialog behind React's back
      onCancel={(e) => {
        e.preventDefault()
        cancel()
      }}
      onKeyDown={(e) => {
        if (e.key === 'Escape') {
          e.preventDefault()
          cancel()
        }
      }}
      className="m-auto w-[min(480px,calc(100vw-32px))] rounded-menu border border-edge bg-bg p-0 font-sans text-ink"
    >
      <div className="flex flex-col gap-4 p-6">
        <h2 id="fechar-titulo" className="m-0 text-title-lg font-semibold">
          Validar e fechar o procedimento?
        </h2>
        <p id="fechar-texto" className="m-0 text-[15px] leading-[23px]">
          {reference} fica fechado e é gerada a ordem de reembolso. Um procedimento fechado não pode ser reaberto.
        </p>
        <div className="flex flex-wrap justify-end gap-2.5">
          <Button id="fechar-cancelar" variant="secondary" disabled={busy} onClick={cancel}>
            Cancelar
          </Button>
          <Button icon="check" disabled={busy} onClick={onConfirm}>
            Validar e fechar
          </Button>
        </div>
      </div>
    </dialog>
  )
}
