import type { KeyboardEvent } from 'react'
import { cx } from './cx'

/** Text inputs: 48px high, 2px red border when wrong */
export const inputClass = (wrong?: boolean, extra?: string) =>
  cx('box-border h-12 w-full rounded-md bg-panel px-4 text-[16px] text-ink', wrong ? 'border-2 border-error' : 'border border-field', extra)

/** Text areas, as the prototype's: the same border as text inputs */
export const textareaClass = (wrong?: boolean, extra?: string) =>
  cx('box-border w-full rounded-md bg-panel px-3.5 py-2.5 text-[16px] leading-[23px] text-ink', wrong ? 'border-2 border-error' : 'border border-field', extra)

/** Joins the ids of a field's help and error for aria-describedby */
export const describedBy = (...ids: Array<string | false | undefined>) => ids.filter(Boolean).join(' ') || undefined

/** A radio button or checkbox as a selectable card */
export const cardClass = (on: boolean, extra?: string) =>
  cx(
    'choice-card box-border flex cursor-pointer items-start gap-3 rounded-item px-4 py-3',
    on ? 'border-2 border-orange bg-accent-soft' : 'border border-line-strong bg-panel',
    extra,
  )

export const radioClass = 'm-0 size-5.5 shrink-0 accent-orange'

/** Enter moves on from anywhere in the step (as in Typeform), except where Enter already does something */
export function enterMovesOn(e: KeyboardEvent, next: () => void, blockInputs = false) {
  if (e.key !== 'Enter' || e.defaultPrevented || e.shiftKey || e.altKey || e.ctrlKey || e.metaKey) return
  const tag = (e.target as HTMLElement).tagName
  if (tag === 'BUTTON' || tag === 'A' || tag === 'TEXTAREA' || tag === 'SELECT' || tag === 'SUMMARY') return
  e.preventDefault()
  if (blockInputs && tag === 'INPUT') return
  next()
}

/** The small and medium buttons of the designer's lists */
export const secondarySmall =
  'box-border inline-flex min-h-11 shrink-0 items-center justify-center gap-2 rounded-pill border-emph border-field bg-bg px-4 text-[14px] font-semibold text-ink hover:bg-soft'
export const primarySmall =
  'box-border inline-flex min-h-11 shrink-0 items-center justify-center gap-2 rounded-pill border-0 bg-brand px-4 text-[14px] font-semibold text-on-brand hover:brightness-107'
export const secondaryMedium =
  'box-border inline-flex min-h-12 items-center justify-center gap-2 rounded-pill border-emph border-field bg-bg px-5.5 text-[15px] font-semibold text-ink hover:bg-soft'
