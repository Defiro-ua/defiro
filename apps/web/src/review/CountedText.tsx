import type { KeyboardEvent } from 'react'
import { FieldError } from '../components/form'
import { describedBy, textareaClass } from '../lib/formStyles'

/** The longest note or message, as the server takes it */
export const LONGEST = 1000

type Props = {
  id: string
  value: string
  onChange: (value: string) => void
  rows: number
  required: boolean
  /** The id of the help text above it */
  help: string
  /** What is wrong with it, if anything */
  error: string
  className: string
  onKeyDown?: (e: KeyboardEvent) => void
}

/** The text box of a note and of a decision's message: it counts, stops at the limit and shows its error */
export function CountedText({ id, value, onChange, rows, required, help, error, className, onKeyDown }: Props) {
  return (
    <>
      <textarea
        id={id}
        rows={rows}
        required={required}
        maxLength={LONGEST}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        onKeyDown={onKeyDown}
        aria-invalid={!!error || undefined}
        aria-describedby={describedBy(help, `${id}-contador`, error && `${id}-erro`)}
        className={textareaClass(!!error, `${className} text-[15px] leading-[22px]`)}
      />
      <span id={`${id}-contador`} className="text-label-sm leading-[19px] text-ink-3 tabular-nums">
        {value.length} de {LONGEST} caracteres
      </span>
      {error && (
        <span role="alert">
          <FieldError id={`${id}-erro`}>{error}</FieldError>
        </span>
      )}
    </>
  )
}
