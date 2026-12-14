import type { ReactNode } from 'react'
import type { Question } from '../api/newRequests'
import { IconButton } from '../components/Button'
import { FieldError, FileDrop, Req } from '../components/form'
import { Icon } from '../components/Icon'
import { cx } from '../lib/cx'
import { cardClass, describedBy, inputClass, radioClass, textareaClass } from '../lib/formStyles'
import { maskDate, maskIban, maskNif, maskTime, takesFiles, timeKey } from '../request/answers'
import { errorId, inputId, type StepAnswers } from './useStepAnswers'

/**
 * The step's questions in «A sua decisão», above «Aprovar» (#102), with the request form's fields
 * and messages (UC13): what she types is kept as she types it.
 */
export function StepQuestions({ answers: a }: { answers: StepAnswers }) {
  return (
    <fieldset className="m-0 flex flex-col gap-4 border-0 border-t border-line-strong p-0 pt-4">
      <legend className="float-left mb-1 p-0 text-[16px] leading-[22px] font-semibold">Para aprovar</legend>
      <p id="ajuda-respostas" className="m-0 text-label-sm leading-[19px] text-ink-2">
        O que escrever fica guardado até aprovar.
      </p>
      {a.questions.map((q) => (
        <Answer key={q.id} q={q} a={a} />
      ))}
      <p role="status" className="m-0 text-label-sm leading-[19px] text-ink-3 empty:hidden">
        {a.kept === 'kept' ? 'Rascunho guardado.' : a.kept === 'failed' ? 'Não foi possível guardar o rascunho. Continue: tenta outra vez.' : ''}
      </p>
    </fieldset>
  )
}

function Answer({ q, a }: { q: Question; a: StepAnswers }) {
  const error = a.errors[q.id]
  const label = (
    <>
      {q.label}
      {q.required && (
        <>
          {' '}
          <Req />
          <span className="sr-only"> (obrigatório)</span>
        </>
      )}
    </>
  )
  const props = {
    'aria-invalid': error ? true : undefined,
    'aria-describedby': describedBy('ajuda-respostas', error && errorId(q.id)),
  }
  const text = (key: string, mask?: (v: string) => string) => ({
    value: a.typed[key] ?? '',
    onChange: (e: { target: { value: string } }) => a.change(key, mask ? mask(e.target.value) : e.target.value, q.id),
  })
  let input: ReactNode
  if (takesFiles(q)) {
    const mine = a.files.filter((f) => f.field === q.id)
    input = (
      <>
        <FileDrop
          inputId={inputId(q.id)}
          labelledBy={'rotulo-' + q.id}
          describedBy={describedBy(error && errorId(q.id), a.notAttached[q.id] && 'nao-junto-' + q.id)}
          required={q.required}
          wrong={!!error || !!a.notAttached[q.id]}
          multiple
          onFiles={(chosen) => void a.attach(q, chosen)}
          className="flex flex-col items-center gap-1.5 bg-bg px-4 py-4 text-center"
        >
          <Icon name="upload" size={20} className="text-accent-ink" />
          <span className="text-[14px] font-semibold">
            Arraste os ficheiros ou <span className="text-accent-ink underline underline-offset-4">escolha do computador</span>
          </span>
        </FileDrop>
        {a.notAttached[q.id] && (
          <span role="alert">
            <FieldError id={'nao-junto-' + q.id}>{a.notAttached[q.id]}</FieldError>
          </span>
        )}
        {mine.length > 0 && (
          <ul aria-label={`Ficheiros de «${q.label}»`} className="m-0 flex list-none flex-col p-0">
            {mine.map((f) => (
              <li key={f.id} className="flex items-center gap-2 py-1 text-[14px]">
                <Icon name="fileText" size={16} className="text-accent-ink" />
                <span className="min-w-0 flex-1 font-semibold [overflow-wrap:anywhere]">{f.filename}</span>
                <IconButton icon="trash" danger label={`Remover ${f.filename}`} onClick={() => void a.remove(q, f)} />
              </li>
            ))}
          </ul>
        )}
      </>
    )
  } else if (q.type === 'long-text') {
    input = <textarea id={inputId(q.id)} rows={3} className={textareaClass(!!error)} {...props} {...text(q.id)} />
  } else if (q.type === 'single-choice' || q.type === 'yes-no') {
    const options = q.type === 'yes-no' ? ['sim', 'não'] : q.options
    input = (
      <div id={inputId(q.id)} tabIndex={-1} role="radiogroup" aria-labelledby={'rotulo-' + q.id} className="flex flex-col gap-2 outline-none" {...props}>
        {options.map((option) => (
          <label key={option} className={cardClass(a.typed[q.id] === option, 'min-h-12')}>
            <input
              type="radio"
              name={'resposta-' + q.id}
              value={option}
              checked={a.typed[q.id] === option}
              onChange={() => a.change(q.id, option, q.id)}
              className={cx(radioClass, 'mt-0.5')}
            />
            <span className="text-[15px] font-semibold">{q.type === 'yes-no' ? (option === 'sim' ? 'Sim' : 'Não') : option}</span>
          </label>
        ))}
      </div>
    )
  } else if (q.type === 'date' || q.type === 'date-time') {
    input = (
      <div role="group" aria-labelledby={'rotulo-' + q.id} className="flex flex-wrap gap-3">
        <label className="flex flex-col gap-1 text-[14px] font-semibold">
          Data <span className="font-normal text-ink-3">dd/mm/aaaa</span>
          <input id={inputId(q.id)} inputMode="numeric" autoComplete="off" className={inputClass(!!error, 'w-40')} {...props} {...text(q.id, maskDate)} />
        </label>
        {q.type === 'date-time' && (
          <label className="flex flex-col gap-1 text-[14px] font-semibold">
            Hora <span className="font-normal text-ink-3">hh:mm</span>
            <input
              id={inputId(timeKey(q.id))}
              inputMode="numeric"
              autoComplete="off"
              className={inputClass(!!error, 'w-24')}
              {...props}
              {...text(timeKey(q.id), maskTime)}
            />
          </label>
        )}
      </div>
    )
  } else {
    const mask = q.type === 'nif' ? maskNif : q.type === 'iban' ? maskIban : undefined
    input = (
      <input
        id={inputId(q.id)}
        inputMode={q.type === 'number' ? 'decimal' : q.type === 'nif' ? 'numeric' : undefined}
        autoComplete="off"
        className={inputClass(!!error, 'w-full')}
        {...props}
        {...text(q.id, mask)}
      />
    )
  }
  return (
    <div className="flex flex-col gap-1.5">
      {takesFiles(q) || q.type === 'single-choice' || q.type === 'yes-no' || q.type === 'date' || q.type === 'date-time' ? (
        <span id={'rotulo-' + q.id} className="text-[15px] leading-[21px] font-semibold">
          {label}
        </span>
      ) : (
        <label id={'rotulo-' + q.id} htmlFor={inputId(q.id)} className="text-[15px] leading-[21px] font-semibold">
          {label}
        </label>
      )}
      {input}
      {error && <FieldError id={errorId(q.id)}>{error}</FieldError>}
    </div>
  )
}
