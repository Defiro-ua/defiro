import type { Ref } from 'react'
import type { Check } from '../api/engine'
import { FieldError, Req } from '../components/form'
import { Icon } from '../components/Icon'
import { cx } from '../lib/cx'

/** The automatic checks of the final validation: each with its icon and, for screen readers, its result in words */
export function FinalChecks({ checks }: { checks: Check[] }) {
  return (
    <ul aria-label="Verificações automáticas" className="m-0 flex list-none flex-col gap-2 p-0">
      {checks.map((c) => (
        <li key={c.name} className="flex flex-col gap-0.5">
          <span className={cx('flex items-start gap-2 text-[15px] leading-[22px]', c.passed ? 'text-ink' : 'font-bold text-error')}>
            <Icon name={c.passed ? 'check' : 'alertTriangle'} size={18} className="mt-0.5 shrink-0" />
            <span>
              <span className="sr-only">{c.passed ? 'Confirmado: ' : 'Atenção: '}</span>
              {c.message}
            </span>
          </span>
          {!c.passed && c.detail && <span className="pl-7 text-[14px] leading-5 text-ink-2">{c.detail}</span>}
        </li>
      ))}
    </ul>
  )
}

/** The solid red label next to a field that does not match the trip */
export function MismatchLabel() {
  return (
    <span className="box-border inline-flex min-h-7.5 items-center gap-1.5 rounded-pill bg-error py-0.5 pr-3 pl-2.5 text-[14px] leading-5 font-bold whitespace-nowrap text-on-status shadow-[0_0_0_3px_var(--color-error-soft)]">
      <Icon name="alertTriangle" size={14} />
      Não coincide com a deslocação
    </span>
  )
}

/** The reviewer's confirmation that the certificate's dates are accepted as they are */
export function DatesConfirmation({
  checked,
  onChange,
  error,
  inputRef,
}: {
  checked: boolean
  onChange: (checked: boolean) => void
  error: string | null
  inputRef?: Ref<HTMLInputElement>
}) {
  return (
    <div className="flex flex-col gap-2">
      <label className="flex cursor-pointer items-start gap-2.5 text-[14px] leading-[21px] font-semibold">
        <input
          ref={inputRef}
          id="conf-datas"
          type="checkbox"
          required
          checked={checked}
          onChange={(e) => onChange(e.target.checked)}
          aria-invalid={error ? true : undefined}
          aria-describedby={error ? 'conf-ajuda conf-erro' : 'conf-ajuda'}
          className="m-0 size-5.5 shrink-0 accent-orange"
        />
        <span>
          Verifiquei o certificado e aceito as datas como estão <Req />
        </span>
      </label>
      <span id="conf-ajuda" className="pl-8 text-label-sm leading-[19px] text-ink-3">
        Obrigatório para validar e fechar. Se não aceita as datas, use «Devolver para correção», em baixo.
      </span>
      {error && (
        <FieldError id="conf-erro" className="pl-8">
          {error}
        </FieldError>
      )}
    </div>
  )
}
