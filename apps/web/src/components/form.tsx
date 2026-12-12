import { useRef, type ChangeEvent, type ReactNode } from 'react'
import { cx } from '../lib/cx'
import { inputClass } from '../lib/formStyles'
import { Icon } from './Icon'

/** The asterisk of a required field (the label says «obrigatório» to screen readers where needed) */
export const Req = () => (
  <span aria-hidden="true" className="text-accent-ink">
    *
  </span>
)

/** `alert` is for an error that appears while typing: one that appears when moving on is announced by StepError */
export function FieldError({ id, children, className, alert }: { id?: string; children: ReactNode; className?: string; alert?: boolean }) {
  return (
    <span
      id={id}
      role={alert ? 'alert' : undefined}
      className={cx('error-line flex items-center gap-1.5 text-[14px] leading-5 font-semibold text-error', className)}
    >
      <Icon name="alertCircle" size={16} />
      {children}
    </span>
  )
}

/** A note someone left on a field, as the prototype shows it: «Nota de Rui Matos, Chefe de Divisão: …» */
export function NoteFrom({ quem, texto, sobre }: { quem: string; texto: string; sobre?: string }) {
  return (
    <p className="edge m-0 flex items-start gap-2 rounded-md bg-warning-soft px-3 py-2.5 text-[14px] leading-[21px] text-ink">
      <Icon name="message" size={16} className="mt-0.5" />
      <span>
        <strong className="font-semibold">
          Nota de {quem}
          {sobre && `, sobre «${sobre}»`}:
        </strong>{' '}
        {texto}
      </span>
    </p>
  )
}

/** What stops the person from moving on, at the top of the step */
export function StepError({ children, extra }: { children: ReactNode; extra?: ReactNode }) {
  return (
    <div
      id="passo-erro"
      tabIndex={-1}
      role="alert"
      className="flex flex-col gap-2.5 rounded-md border-2 border-error bg-error-soft px-4 py-3.5 text-error outline-none"
    >
      <p className="error-line m-0 flex gap-2.5 text-[15px] leading-[22px] font-semibold">
        <Icon name="alertCircle" size={20} />
        <span>{children}</span>
      </p>
      {extra}
    </div>
  )
}

/** Shown while a radio button has the keyboard focus */
export const ArrowHint = () => (
  <p className="arrow-hint m-0 items-center gap-1.5 text-label-sm leading-[18px] font-semibold text-accent-ink" aria-hidden="true">
    Use as setas ↑ ↓ para escolher outra opção
  </p>
)

/** «Anterior», the Enter hint and «Continuar» at the bottom of a form step */
export function WizardFooter({
  previous,
  previousText = 'Anterior',
  next,
  nextText,
  last,
  enterHint = true,
}: {
  previous?: () => void
  previousText?: string
  next: () => void
  nextText: string
  last?: boolean
  enterHint?: boolean
}) {
  return (
    <div className="mt-2 flex flex-wrap items-center gap-x-4 gap-y-3 border-t border-line pt-6">
      {previous && (
        <button
          type="button"
          id="btn-anterior"
          onClick={previous}
          className="box-border inline-flex min-h-13 items-center justify-center gap-2 rounded-pill border-emph border-field bg-bg px-6.5 text-[16px] font-semibold text-ink hover:bg-soft"
        >
          <Icon name="arrowLeft" size={18} />
          {previousText}
        </button>
      )}
      <span className="flex-1" />
      {enterHint && (
        <span aria-hidden="true" className="text-[14px] text-ink-3">
          ou carregue em <kbd className="rounded-doc border border-line-strong bg-panel px-2 py-0.5 font-sans text-label-sm font-semibold">Enter ↵</kbd>
        </span>
      )}
      <button
        type="button"
        id="btn-continuar"
        onClick={next}
        className="box-border inline-flex min-h-13 items-center justify-center gap-2 rounded-pill border-0 bg-brand px-6.5 text-[16px] font-semibold text-on-brand hover:brightness-107"
      >
        {nextText}
        <Icon name={last ? 'check' : 'arrowRight'} size={18} />
      </button>
    </div>
  )
}

type DateInputProps = {
  id: string
  /** What the calendar button says: «Escolher a data de partida no calendário» */
  calendarLabel: string
  text: string
  /** The day typed, as aaaa-mm-dd, or '' while it is not one */
  iso: string
  /** The first day the calendar offers */
  min?: string
  wrong?: boolean
  describedBy?: string
  onChange: (e: ChangeEvent<HTMLInputElement>) => void
  onPick: (iso: string) => void
}

/** A date typed as dd/mm/aaaa, with a calendar button next to it, as the prototype has it */
export function DateInput({ id, calendarLabel, text, iso, min, wrong, describedBy, onChange, onPick }: DateInputProps) {
  const picker = useRef<HTMLInputElement>(null)
  return (
    <span className="flex gap-2">
      <input
        id={id}
        type="text"
        inputMode="numeric"
        autoComplete="off"
        value={text}
        onChange={onChange}
        aria-invalid={wrong || undefined}
        aria-describedby={describedBy}
        className={inputClass(!!wrong)}
      />
      <span
        className="calendar relative box-border grid size-12 shrink-0 place-items-center rounded-md border border-field bg-panel text-accent-ink"
        title={calendarLabel}
      >
        <Icon name="calendar" size={20} />
        <button
          type="button"
          aria-label={calendarLabel}
          onClick={() => {
            try {
              picker.current?.showPicker()
            } catch {
              // a browser that cannot open it: the date is typed
              document.getElementById(id)?.focus()
            }
          }}
        />
        <input
          ref={picker}
          type="date"
          tabIndex={-1}
          aria-hidden="true"
          min={min || undefined}
          value={iso}
          onChange={(e) => e.target.value && onPick(e.target.value)}
        />
      </span>
    </span>
  )
}

type FileDropProps = {
  inputId: string
  labelledBy?: string
  describedBy?: string
  required?: boolean
  wrong?: boolean
  multiple?: boolean
  onFiles: (files: File[]) => void
  className?: string
  children: ReactNode
}

/** Drop files here or choose them from the computer (UC15): PDF, JPG or PNG, as the prototype has it */
export function FileDrop({ inputId, labelledBy, describedBy, required, wrong, multiple, onFiles, className, children }: FileDropProps) {
  return (
    <label
      className={cx('dropzone relative box-border cursor-pointer rounded-md border-2 border-dashed', wrong ? 'border-error' : 'border-line-strong', className)}
      onDragOver={(e) => e.preventDefault()}
      onDrop={(e) => {
        e.preventDefault()
        const files = Array.from(e.dataTransfer?.files || [])
        if (files.length) onFiles(multiple ? files : files.slice(0, 1))
      }}
    >
      {children}
      <input
        id={inputId}
        className="sr-only"
        type="file"
        multiple={multiple}
        accept=".pdf,.jpg,.jpeg,.png,application/pdf,image/jpeg,image/png"
        aria-labelledby={labelledBy}
        aria-describedby={describedBy}
        aria-required={required || undefined}
        aria-invalid={wrong || undefined}
        onChange={(e) => {
          const files = Array.from(e.target.files || [])
          if (files.length) onFiles(files)
          e.target.value = ''
        }}
      />
    </label>
  )
}
