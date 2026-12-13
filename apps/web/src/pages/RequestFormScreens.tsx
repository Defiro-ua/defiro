import { useState } from 'react'
import { IconButton } from '../components/Button'
import { Chip } from '../components/Chip'
import { ArrowHint, FieldError, Req } from '../components/form'
import { Icon } from '../components/Icon'
import {
  answerTypeName,
  answerTypes,
  blocksOf,
  canMoveField,
  canMoveScreen,
  dateTypes,
  fieldProblem,
  fieldTitle,
  partnerIn,
  profileFields,
  screenOf,
  type Draft,
  type DraftChange,
  type Field,
} from '../designer/draft'
import { cx } from '../lib/cx'
import { focusSoon } from '../lib/focus'
import { cardClass, inputClass, radioClass, secondaryMedium, secondarySmall } from '../lib/formStyles'

/** A field's id, error and description, as the designer gives them (DesignerPage) */
export type FieldState = (field: string, help?: string) => { id: string; wrong: boolean; error: string; desc?: string }

/**
 * The title of a screen of the form, with its number, to rename it and to move it with its questions
 * (#95). Renaming happens on the spot: the new title is kept only when it is saved.
 */
function ScreenTitle({ n, title, fields, change }: { n: number; title: string; fields: Field[]; change: (c: DraftChange, focus?: string) => void }) {
  const [renaming, setRenaming] = useState(false)
  const [text, setText] = useState(title)
  const [wrong, setWrong] = useState(false)
  const input = `ecra-${n}`
  const save = () => {
    if (!text.trim()) {
      setWrong(true)
      return
    }
    setRenaming(false)
    change({ t: 'renameScreen', from: title, to: text }, 'mn-' + input)
  }
  if (renaming)
    return (
      <div className="flex basis-full flex-wrap items-center gap-2">
        <label htmlFor={input} className="sr-only">
          Título do ecrã «{title}»
        </label>
        <input
          id={input}
          type="text"
          autoComplete="off"
          value={text}
          onChange={(e) => {
            setText(e.target.value)
            setWrong(false)
          }}
          onKeyDown={(e) => {
            if (e.key === 'Enter') {
              e.preventDefault()
              save()
            }
          }}
          aria-invalid={wrong || undefined}
          aria-describedby={wrong ? input + '-erro' : undefined}
          className={inputClass(wrong, 'min-w-0 flex-[1_1_220px] px-3.5')}
        />
        <button type="button" className={secondarySmall} onClick={save}>
          Guardar o título
        </button>
        <button
          type="button"
          className={secondarySmall}
          onClick={() => {
            setRenaming(false)
            setText(title)
            setWrong(false)
          }}
        >
          Cancelar
        </button>
        {wrong && (
          <FieldError id={input + '-erro'} className="basis-full">
            Escreva o título do ecrã.
          </FieldError>
        )}
      </div>
    )
  return (
    <div className="flex basis-full flex-wrap items-center gap-2 border-b border-line pb-2.5">
      <h3 className="m-0 flex-[1_1_200px] text-[16px] leading-[22px] font-semibold">
        <span className="font-normal text-ink-3">Ecrã {n}: </span>
        {title}
      </h3>
      <button
        type="button"
        id={'mn-' + input}
        className={secondarySmall}
        onClick={() => {
          setText(title)
          setRenaming(true)
          focusSoon(input)
        }}
      >
        <Icon name="pen" size={16} />
        {'Mudar o nome '}
        <span className="sr-only">do ecrã «{title}»</span>
      </button>
      <IconButton
        icon="arrowUp"
        label={`Mover o ecrã «${title}» para cima`}
        disabled={!canMoveScreen(fields, title, -1)}
        onClick={() => change({ t: 'moveScreen', screen: title, by: -1 })}
      />
      <IconButton
        icon="arrowDown"
        label={`Mover o ecrã «${title}» para baixo`}
        disabled={!canMoveScreen(fields, title, 1)}
        onClick={() => change({ t: 'moveScreen', screen: title, by: 1 })}
      />
    </div>
  )
}

/**
 * «Formulário» (UC04): the questions of the request form, in order, in their screens (#95). Name,
 * unit and manager come first, from the profile, on the first screen, and cannot be changed; each
 * question can be opened, moved and removed, and shows what is wrong with it. The fields of a review
 * step (#92) are listed the same way, for its reviewer and without the profile.
 */
export function FieldList({
  draft,
  fields,
  reviewer,
  change,
  open,
  add,
  addPeriod,
}: {
  draft: Draft
  fields: Field[]
  /** The review step's name, when the fields are its reviewer's */
  reviewer?: string
  change: (c: DraftChange, focus?: string) => void
  open: (id: string) => void
  add: () => void
  /** Adds a period to the request form (#95) */
  addPeriod?: () => void
}) {
  const profile = reviewer ? [] : profileFields
  const first = profile.length
  const blocks = blocksOf(fields)
  /** The screen a question is on, by number, and whether it starts it */
  const where = new Map(blocks.flatMap((b, n) => b.fields.map((q, i) => [q.id, { n: n + 1, block: b, starts: i === 0 && (n > 0 || !first) }] as const)))
  const firstScreen = blocks[0]?.screen ?? undefined
  const titleOf = (n: number, title: string | null) => title && <ScreenTitle key={title} n={n} title={title} fields={fields} change={change} />
  return (
    <div className="flex flex-col gap-4">
      {reviewer && !fields.length && <p className="m-0 text-[15px] leading-[22px] text-ink-3">Este passo ainda não pede nada a quem revê.</p>}
      <ol
        aria-label={reviewer ? `Campos de «${reviewer}»` : 'Campos do formulário'}
        className={cx('m-0 list-none overflow-hidden rounded-md border border-line bg-panel p-0', !profile.length && !fields.length && 'hidden')}
      >
        {profile.map((name, i) => (
          <li
            key={name}
            data-screen={firstScreen}
            className={cx('flex flex-wrap items-center gap-x-3.5 gap-y-2.5 px-4 py-3.5', i > 0 && 'border-t border-line')}
          >
            {i === 0 && titleOf(1, blocks[0]?.screen ?? null)}
            <span aria-hidden="true" className="w-7 shrink-0 text-center text-[14px] font-extrabold text-ink-3">
              {i + 1}
            </span>
            <span className="flex min-w-0 flex-[1_1_220px] flex-col gap-1">
              <span className="text-[15px] leading-[22px] font-semibold">{name}</span>
              <span className="flex flex-wrap items-center gap-1.5 text-label-sm text-ink-2">
                <Chip icon="lock">Do perfil</Chip>
              </span>
            </span>
          </li>
        ))}
        {fields.map((q, j) => {
          const title = fieldTitle(q)
          const problem = fieldProblem(q, fields)
          const at = where.get(q.id)
          const partner = partnerIn(fields, q.id)
          return (
            <li
              key={q.id}
              data-screen={screenOf(q) ?? undefined}
              className={cx(
                'flex flex-wrap items-center gap-x-3.5 gap-y-2.5 px-4 py-3.5',
                first + j > 0 && 'border-t border-line',
                at?.starts && at.block.screen && 'pt-4.5',
              )}
            >
              {at?.starts && titleOf(at.n, at.block.screen)}
              <span aria-hidden="true" className="w-7 shrink-0 text-center text-[14px] font-extrabold text-ink-3">
                {first + j + 1}
              </span>
              <span className="flex min-w-0 flex-[1_1_220px] flex-col gap-1">
                <span className="text-[15px] leading-[22px] font-semibold">
                  {title}
                  {q.required && <span className="font-normal text-ink-3"> · obrigatório</span>}
                </span>
                <span className="flex flex-wrap items-center gap-1.5 text-label-sm text-ink-2">
                  {answerTypeName(q.type)}{' '}
                  <Chip tone="info" icon="pen">
                    {reviewer ? 'Quem revê' : 'Requerente'}
                  </Chip>
                </span>
                {partner && (
                  <span className="text-label-sm leading-[18px] text-ink-2">
                    {q.after ? `Não pode ser antes de «${fieldTitle(partner)}»` : `Início de um período que acaba em «${fieldTitle(partner)}»`}
                  </span>
                )}
                {problem && (
                  <span className="flex items-center gap-1.5 text-label-sm leading-[18px] font-semibold text-error">
                    <Icon name="alertCircle" size={14} />
                    {problem}
                  </span>
                )}
              </span>
              <span className="inline-flex gap-1">
                <button type="button" id={'ed-' + q.id} className={secondarySmall} onClick={() => open(q.id)}>
                  <Icon name="pen" size={16} />
                  {'Alterar '}
                  <span className="sr-only">{title}</span>
                </button>
                <IconButton
                  id={'cu-' + q.id}
                  icon="arrowUp"
                  label={`Mover «${title}» para cima`}
                  disabled={!canMoveField(draft, q.id, -1)}
                  onClick={() => change({ t: 'moveField', field: q.id, by: -1 }, j - 1 === 0 ? 'cd-' + q.id : 'cu-' + q.id)}
                />
                <IconButton
                  id={'cd-' + q.id}
                  icon="arrowDown"
                  label={`Mover «${title}» para baixo`}
                  disabled={!canMoveField(draft, q.id, 1)}
                  onClick={() => change({ t: 'moveField', field: q.id, by: 1 }, j + 2 === fields.length ? 'cu-' + q.id : 'cd-' + q.id)}
                />
                <IconButton icon="trash" danger label={`Remover o campo «${title}»`} onClick={() => change({ t: 'removeField', field: q.id }, 'add-campo')} />
              </span>
            </li>
          )
        })}
      </ol>
      <div className="flex flex-wrap gap-2.5">
        <button type="button" id="add-campo" className={secondaryMedium} onClick={add}>
          <Icon name="plus" size={18} />
          Acrescentar campo
        </button>
        {addPeriod && (
          <button type="button" id="add-periodo" className={secondaryMedium} onClick={addPeriod}>
            <Icon name="plus" size={18} />
            Acrescentar período
          </button>
        )}
      </div>
      {!reviewer && (
        <>
          <p className="m-0 flex items-start gap-2 text-[14px] leading-[21px] text-ink-2">
            <Icon name="lock" size={16} className="mt-px text-accent-ink" />
            <span>
              Nome, unidade orgânica e chefia vêm do perfil de quem pede, guardado na defiro. Entram sozinhos no pedido, no primeiro ecrã, e não se editam aqui.
            </span>
          </p>
          <p className="m-0 text-[14px] leading-[21px] text-ink-2">
            As perguntas com o mesmo ecrã aparecem juntas no formulário. Um período são duas datas no mesmo ecrã, e o fim não pode ser antes do início.
          </p>
        </>
      )}
    </div>
  )
}

/** A question on its own screen: its label, its answer type from the cards and whether it is mandatory */
export function FieldEditor({
  question: q,
  at,
  reviewer = false,
  screens = [],
  partner,
  fieldState,
  change,
}: {
  question: Field
  /** The question's field in the draft, steps[k].fields[j] */
  at: string
  /** Whether the question is a review step's, for its reviewer (#92) */
  reviewer?: boolean
  /** The titles of the form's screens, to choose from (#95) */
  screens?: string[]
  /** The other date of the question's period, if it is part of one (#95) */
  partner?: Field
  fieldState: FieldState
  change: (c: DraftChange) => void
}) {
  const label = fieldState(`${at}.label`, 'ajuda-cp-rot')
  const options = fieldState(`${at}.options`, 'ajuda-cp-opcoes')
  const period = fieldState(`${at}.after`)
  const types = partner ? answerTypes.filter((a) => dateTypes.includes(a.type)) : answerTypes
  // The screen typed moves the question only when she leaves the field: while she types «Dados
  // bancários», the question would pass through «Dados» and end up in the middle of the form
  const [typed, setTyped] = useState<{ field: string; v: string } | null>(null)
  const where = typed?.field === q.id ? typed.v : (q.screen ?? '')
  const applyScreen = () => {
    if (typed?.field !== q.id) return
    change({ t: 'screen', field: q.id, v: typed.v })
    setTyped(null)
  }
  return (
    <div className="flex flex-col gap-6">
      <div className="flex max-w-[560px] flex-col gap-1.5">
        <label htmlFor={label.id} className="text-[16px] font-semibold">
          Rótulo <Req />
        </label>
        <span id="ajuda-cp-rot" className="text-[14px] text-ink-3">
          {reviewer ? 'O que quem trata o passo preenche. Ex.: Valor a reembolsar' : 'A pergunta que o requerente vê. Ex.: Material pedido'}
        </span>
        <input
          id={label.id}
          type="text"
          autoComplete="off"
          required
          value={q.label}
          onChange={(e) => change({ t: 'field', field: q.id, patch: { label: e.target.value } })}
          aria-invalid={label.wrong || undefined}
          aria-describedby={label.desc}
          className={inputClass(label.wrong, 'px-3.5')}
        />
        {label.error && <FieldError id={'erro-' + label.id}>{label.error}</FieldError>}
      </div>
      {!reviewer && (
        <div className="flex max-w-[560px] flex-col gap-1.5">
          <label htmlFor="f-ecra" className="text-[16px] font-semibold">
            Ecrã <span className="font-normal text-ink-3">(opcional)</span>
          </label>
          <span id="ajuda-cp-ecra" className="text-[14px] text-ink-3">
            As perguntas com o mesmo ecrã aparecem juntas no formulário. Em branco, a pergunta fica sozinha num ecrã. Ex.: Datas
          </span>
          <input
            id="f-ecra"
            type="text"
            autoComplete="off"
            list="ecras"
            value={where}
            onChange={(e) => setTyped({ field: q.id, v: e.target.value })}
            onBlur={applyScreen}
            onKeyDown={(e) => {
              // Enter confirms the screen typed, as when choosing a suggestion; the next one moves on
              if (e.key !== 'Enter' || typed?.field !== q.id) return
              e.preventDefault()
              applyScreen()
            }}
            aria-describedby="ajuda-cp-ecra"
            className={inputClass(false, 'px-3.5')}
          />
          <datalist id="ecras">
            {screens.map((title) => (
              <option key={title} value={title} />
            ))}
          </datalist>
        </div>
      )}
      {(partner || q.after) && (
        <div id={period.id} tabIndex={-1} className="flex max-w-[560px] flex-col gap-1.5 outline-none">
          <p className="m-0 text-[15px] leading-[22px] text-ink-2">
            {!partner
              ? 'É o fim de um período, mas a data em que começa já não está no formulário.'
              : q.after
                ? `É o fim de um período: não pode ser antes de «${fieldTitle(partner)}». As duas datas têm o mesmo tipo e ficam no mesmo ecrã.`
                : `É o início de um período que acaba em «${fieldTitle(partner)}». As duas datas têm o mesmo tipo e ficam no mesmo ecrã.`}
          </p>
          {period.error && <FieldError id={'erro-' + period.id}>{period.error}</FieldError>}
        </div>
      )}
      <fieldset className="m-0 flex flex-col gap-2.5 border-0 p-0">
        <legend className="mb-1 p-0 text-[16px] leading-[22px] font-semibold">
          Tipo de resposta <Req />
          <span className="sr-only"> (obrigatório)</span>
        </legend>
        <ArrowHint />
        <div className="flex flex-wrap gap-2.5">
          {types.map((a) => (
            <label key={a.type} className={cardClass(q.type === a.type, 'min-h-16 flex-[1_1_240px]')}>
              <input
                type="radio"
                name="cp-tipo"
                value={a.type}
                checked={q.type === a.type}
                onChange={() => change({ t: 'field', field: q.id, patch: { type: a.type } })}
                className={cx(radioClass, 'mt-0.5')}
              />
              <span className="text-[15px] leading-[21px] font-semibold">
                {a.name} <span className="mt-0.5 block text-label-sm leading-[18px] font-normal text-ink-3">{a.example}</span>
              </span>
            </label>
          ))}
        </div>
      </fieldset>
      {q.type === 'single-choice' && (
        <div className="flex max-w-[560px] flex-col gap-1.5">
          <label htmlFor={options.id} className="text-[16px] font-semibold">
            Opções de resposta <Req />
          </label>
          <span id="ajuda-cp-opcoes" className="text-[14px] text-ink-3">
            Pelo menos duas, uma por linha.
          </span>
          <textarea
            id={options.id}
            rows={4}
            required
            value={q.options.join('\n')}
            onChange={(e) => change({ t: 'options', field: q.id, v: e.target.value })}
            aria-invalid={options.wrong || undefined}
            aria-describedby={options.desc}
            className={cx(
              'box-border min-h-28 w-full rounded-md bg-panel px-3.5 py-3 text-[16px] leading-6 text-ink',
              options.wrong ? 'border-2 border-error' : 'border border-field',
            )}
          />
          {options.error && <FieldError id={'erro-' + options.id}>{options.error}</FieldError>}
        </div>
      )}
      <label className={cardClass(q.required, 'max-w-[560px] items-center self-start')}>
        <input
          type="checkbox"
          checked={q.required}
          onChange={(e) => change({ t: 'field', field: q.id, patch: { required: e.target.checked } })}
          className={radioClass}
        />
        <span className="text-[15px] leading-[21px] font-semibold">
          Resposta obrigatória{' '}
          <span className="mt-0.5 block text-label-sm leading-[18px] font-normal text-ink-3">
            {reviewer ? 'Quem trata o passo não pode aprovar sem responder.' : 'O requerente não pode avançar sem responder.'}
          </span>
        </span>
      </label>
    </div>
  )
}
