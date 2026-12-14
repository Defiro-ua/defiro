import { useEffect, useRef, useState, type ChangeEvent, type ReactNode } from 'react'
import { flushSync } from 'react-dom'
import { useNavigate, useParams } from 'react-router'
import { openCorrection, resubmit, type Correction, type Waiting } from '../api/corrections'
import { attachFile, openForm, removeFile, submitRequest, type AttachedFile, type Question, type RequestForm } from '../api/newRequests'
import { IconButton } from '../components/Button'
import { Flash, type Notice } from '../components/Flash'
import { DateInput, FieldError, FileDrop, NoteFrom, Req, StepError, WizardFooter } from '../components/form'
import { Icon } from '../components/Icon'
import { WizardLayout } from '../components/layout/WizardLayout'
import { cx } from '../lib/cx'
import { focusSoon } from '../lib/focus'
import { cardClass, describedBy, enterMovesOn, inputClass, radioClass, secondarySmall, textareaClass } from '../lib/formStyles'
import {
  answersOf,
  dateFromText,
  dayOf,
  fileProblem,
  inSentence,
  isNeeded,
  maskDate,
  maskIban,
  maskNif,
  maskTime,
  problems,
  shown,
  sizeOf,
  takesFiles,
  timeKey,
  timeOk,
  typedOf,
  type Typed,
} from '../request/answers'
import { partsOf, type Part } from '../request/screens'
import type { ReviewState } from '../review/notices'
import { paths } from '../routes'

/** A screen of the form: the profile, some questions (the first ones, with the profile) or the summary */
type Screen = { key: string; name: string; q: string; help: string; part?: Part; profile?: boolean }

// A screen is told by the id of its first question, which a workflow loaded from a file chooses: its
// key has a prefix, so that no id can be taken for the profile's screen or the summary's
const PROFILE = 'dados'
const REVIEW = 'rever'
const keyOf = (part: Part) => 'pergunta:' + part.questions[0].id

const inputId = (id: string) => 'campo-' + id

// What a mask keeps of what was typed: letters and digits, without its spaces, slashes and colons
const significant = (text: string) => text.replace(/[^0-9a-zA-Z]/g, '').length

/** Where the cursor goes in a masked text: after this many letters and digits */
function caretAfter(masked: string, count: number) {
  let at = 0
  for (let seen = 0; at < masked.length && seen < count; at++) if (/[0-9a-zA-Z]/.test(masked[at])) seen++
  return at
}
const errorId = (id: string) => 'erro-' + id
const labelId = (id: string) => 'rotulo-' + id
const helpId = (id: string) => 'ajuda-' + id

// What a files question says: the kinds it takes, and to leave out other people's data that is not
// needed (pending alterations, UC15)
const FILES_HELP = 'PDF, JPG ou PNG, até 10 MB cada. Junte só o que é preciso. Evite documentos com dados de outras pessoas que não sejam necessários.'

const labelClass = 'text-[16px] leading-[22px] font-semibold'

// The key of a reviewer's note on a file, as the Engine keeps it
const FILE_NOTE = 'file:'

/** What the form starts with: the request just started (UC13), or the one that came back to be corrected (UC20) */
type Opened = { form: RequestForm; typed: Typed; correction: Correction | null }

async function open(reference: string, correcting: boolean): Promise<Opened | Waiting | null> {
  if (!correcting) {
    const form = await openForm(reference)
    return form && { form, typed: {}, correction: null }
  }
  const correction = await openCorrection(reference)
  if (!correction || 'waiting' in correction) return correction
  const { fields, answers, files, attached } = correction
  // The files of the versions already sent stay with the request; the Engine has not their size
  const sent = files.map((f) => ({ ...f, size: 0 }))
  return {
    form: { reference, workflow: correction.workflow, requester: correction.requester, fields, files: [...sent, ...attached] },
    typed: typedOf(fields, answers),
    correction,
  }
}

/**
 * E04 · The request form (UC13): the screens the Designer gave it (#95), the first with the
 * requester's profile, and then a summary with «Alterar» for each. A question with no screen has one
 * of its own. «Continuar» only moves on when the screen is right, with the
 * Engine's messages; «Submeter pedido» sends it, and the inbox says where it went. A files question
 * (UC15) attaches each file as soon as it is chosen, and says so: «Ficheiro junto».
 *
 * Correcting a request that came back (UC20), it opens on the summary with the answers already
 * given, who returned it and why, and each note of the return next to its field, with «Ir para o
 * campo». «Reenviar pedido» sends it again, as its next version.
 */
export function RequestFormPage({ correcting = false }: { correcting?: boolean }) {
  const { reference = '' } = useParams()
  const navigate = useNavigate()
  const [form, setForm] = useState<RequestForm | null | 'gone' | 'failed' | Waiting>(null)
  const [correction, setCorrection] = useState<Correction | null>(null)
  const [typed, setTyped] = useState<Typed>({})
  const [at, setAt] = useState(correcting ? REVIEW : PROFILE)
  const [fromReview, setFromReview] = useState(false)
  // where «Continuar» was tried, and the fields the person left with something typed in them
  const [tried, setTried] = useState<Record<string, boolean>>({})
  const [triedAll, setTriedAll] = useState(false)
  const [left, setLeft] = useState<Record<string, boolean>>({})
  // what the Engine refused, by field, until the field changes; or why it refused the request
  const [refused, setRefused] = useState<Record<string, string>>({})
  const [refusal, setRefusal] = useState('')
  const sending = useRef(false)
  // the files attached so far, why the last ones chosen were not, by question, and the short notice
  const [files, setFiles] = useState<AttachedFile[]>([])
  const [notAttached, setNotAttached] = useState<Record<string, string>>({})
  const [notice, setNotice] = useState<{ n: number; notice: Notice } | null>(null)
  // the files still on their way, and whether the person tried to go on meanwhile: a file still
  // uploading when the request is submitted would not go with it
  const [uploading, setUploading] = useState<Array<{ field: string; name: string; n: number }>>([])
  const [waited, setWaited] = useState(false)
  const uploads = useRef(0)

  useEffect(() => {
    let current = true
    open(reference, correcting).then(
      (opened) => {
        if (!current) return
        if (opened && 'waiting' in opened) return setForm(opened)
        setForm(opened?.form ?? 'gone')
        setFiles(opened?.form.files ?? [])
        setTyped(opened?.typed ?? {})
        setCorrection(opened?.correction ?? null)
      },
      () => current && setForm('failed'),
    )
    return () => {
      current = false
    }
  }, [reference, correcting])

  useEffect(() => {
    if (form && typeof form === 'object') focusSoon('passo-titulo')
  }, [form])

  if (form === null || form === 'gone' || form === 'failed' || 'waiting' in form) {
    return (
      <WizardLayout
        title={correcting ? 'Corrigir pedido' : 'Novo pedido'}
        pct={0}
        exitTo={correcting ? paths.inbox : paths.newRequest}
        exitSr={correcting ? 'e voltar à caixa de tarefas' : 'e voltar a «Novo pedido»'}
      >
        <div className="flex w-full max-w-[900px] flex-col gap-4">
          {form === null && (
            <p role="status" className="m-0 text-ink-2">
              A carregar…
            </p>
          )}
          {form === 'gone' && (
            <p role="alert" className="m-0 text-[17px] leading-[27px] font-semibold">
              {correcting
                ? 'Este pedido já não está à espera de correção, ou não é seu. Os pedidos a corrigir estão na sua caixa de tarefas.'
                : 'Este pedido já foi submetido, ou não é seu. Para fazer outro, escolha o procedimento em «Novo pedido».'}
            </p>
          )}
          {form === 'failed' && (
            <p role="alert" className="m-0 font-semibold text-error">
              Não foi possível abrir o formulário. Recarregue a página daqui a pouco.
            </p>
          )}
          {typeof form === 'object' && form && 'waiting' in form && (
            <p role="alert" className="m-0 text-[17px] leading-[27px] font-semibold">
              {form.waiting} Recarregue a página daqui a pouco.
            </p>
          )}
        </div>
      </WizardLayout>
    )
  }

  const fields = form.fields
  const parts = partsOf(fields)
  const needed = (q: Question) => isNeeded(q, fields)
  // The profile goes on the first screen with a title; questions with none keep it on its own
  const first = parts[0]?.titled ? parts[0] : undefined
  const others = first ? parts.slice(1) : parts
  const helpOf = (q: Question) =>
    takesFiles(q)
      ? (needed(q) ? 'Junte pelo menos um ficheiro. ' : 'Se não tiver, continue. ') + FILES_HELP
      : needed(q)
        ? 'Resposta obrigatória.'
        : 'Pode deixar em branco.'
  const helpOfAll = (part: Part) => (part.questions.some(needed) ? 'As perguntas com * são obrigatórias.' : 'Pode deixar em branco.')
  const screens: Screen[] = [
    {
      key: PROFILE,
      name: first?.title ?? 'Os seus dados',
      q: first?.title ?? 'Confirme os seus dados',
      help: first
        ? 'O nome, o cargo, a unidade e a chefia vêm do seu perfil. ' + helpOfAll(first)
        : 'Entram no pedido automaticamente, a partir do seu perfil.',
      part: first,
      profile: true,
    },
    ...others.map((part) => ({
      key: keyOf(part),
      name: part.title,
      q: part.title,
      help: part.single ? helpOf(part.questions[0]) : helpOfAll(part),
      part,
    })),
    correcting
      ? {
          key: REVIEW,
          name: 'Rever e reenviar',
          q: 'Corrija o que foi assinalado e reenvie',
          help: 'Use «Ir para o campo» nas partes assinaladas. O resto do pedido mantém-se como estava.',
        }
      : { key: REVIEW, name: 'Rever e submeter', q: 'Confira o pedido antes de submeter', help: 'Pode alterar qualquer parte antes de submeter.' },
  ]
  const idx = Math.max(
    0,
    screens.findIndex((s) => s.key === at),
  )
  const screen = screens[idx]
  const found = { ...problems(fields, typed, files), ...refused }
  const count = Object.keys(found).length
  // the files already sent, which stay with the request, and the notes of the return on a question:
  // on its answer or, for a files question, on one of its files
  const sent = correction?.files.map((f) => f.id) ?? []
  const notesOn = (q: Question) =>
    (correction?.notes ?? []).filter((n) => n.field === q.id || files.some((f) => f.field === q.id && n.field === FILE_NOTE + f.id))
  // A note on a file says which, as a files question can have several (its label is the file's name)
  const notesOf = (q: Question) =>
    notesOn(q).map((n, i) => <NoteFrom key={i} quem={n.author} texto={n.text} sobre={n.field.startsWith(FILE_NOTE) ? n.label : undefined} />)
  const verb = correcting ? 'reenviar' : 'submeter'
  // What the reviewer wrote, if anything, as RequestPage says it: a return with notes needs no message
  const told = correction
    ? [correction.returned.message && `«${correction.returned.message}»`, correction.notes.length > 0 && 'As notas estão também junto de cada campo.']
        .filter(Boolean)
        .join(' ')
    : ''

  /** Next to a label: whether the question must be answered */
  const mark = (q: Question) =>
    needed(q) ? (
      <>
        {' '}
        <Req />
        <span className="sr-only">(obrigatório)</span>
      </>
    ) : (
      <>
        {' '}
        <span className="font-normal text-ink-3">(opcional)</span>
      </>
    )

  /** The problem the person sees next to a field: after «Continuar», or once they left what they typed */
  const visible = (q: Question) =>
    found[q.id] && (tried[q.id] || triedAll || refused[q.id] || (left[q.id] && !!(typed[q.id] || typed[timeKey(q.id)]))) ? found[q.id] : ''

  function change(key: string, value: string, field: string) {
    setTyped((t) => ({ ...t, [key]: value }))
    setRefused(({ [field]: _gone, ...rest }) => rest)
    setRefusal('')
  }

  function tell(titulo: string) {
    setNotice((last) => ({ n: (last?.n ?? 0) + 1, notice: { tom: 'ok', titulo } }))
  }

  // Each file chosen is checked, then attached on its own; those that are not say why
  async function attach(q: Question, chosen: File[]) {
    const reasons = chosen.map(fileProblem).filter(Boolean)
    let attached = 0
    const good = chosen.filter((f) => !fileProblem(f)).map((file) => ({ file, n: ++uploads.current }))
    setUploading((u) => [...u, ...good.map(({ file, n }) => ({ field: q.id, name: file.name, n }))])
    for (const { file, n } of good) {
      try {
        const attachment = await attachFile(reference, q.id, file)
        if (attachment.done) {
          attached++
          setFiles((fs) => [...fs, attachment.file])
        } else reasons.push(attachment.reason)
      } catch {
        reasons.push(`Não foi possível juntar «${file.name}». Tente outra vez daqui a pouco.`)
      }
      setUploading((u) => u.filter((x) => x.n !== n))
    }
    setNotAttached((n) => ({ ...n, [q.id]: reasons.join(' ') }))
    if (attached) {
      setRefused(({ [q.id]: _gone, ...rest }) => rest)
      setRefusal('')
      tell(attached === 1 ? 'Ficheiro junto' : `${attached} ficheiros juntos`)
    }
  }

  async function remove(q: Question, file: AttachedFile) {
    try {
      const removal = await removeFile(reference, file.id)
      if (!removal.done) {
        setNotAttached((n) => ({ ...n, [q.id]: removal.reason }))
        return
      }
      setFiles((fs) => fs.filter((f) => f.id !== file.id))
      setNotAttached((n) => ({ ...n, [q.id]: '' }))
      tell('Ficheiro removido')
      focusSoon(inputId(q.id))
    } catch {
      setNotAttached((n) => ({ ...n, [q.id]: `Não foi possível remover «${file.filename}». Tente outra vez daqui a pouco.` }))
    }
  }

  /** To a screen, and to its title or to one of its fields */
  function go(key: string, review = false, focus = 'passo-titulo') {
    setAt(key)
    setFromReview(review)
    focusSoon(focus)
  }

  const screenOf = (q: Question) => screens.find((s) => s.part?.questions.includes(q))

  // «Ir para o campo»: to the field or, when the screen is only about it, to its title
  function goToField(q: Question) {
    const to = screenOf(q)
    if (to) go(to.key, true, to.part?.single && !to.profile ? undefined : inputId(q.id))
  }

  // «Continuar» and «Submeter» wait for the files still on their way
  function stillUploading() {
    if (!uploading.length) return false
    setWaited(true)
    focusSoon('passo-erro')
    return true
  }

  async function submit() {
    if (count) {
      setTriedAll(true)
      focusSoon('passo-erro')
      return
    }
    if (sending.current) return
    sending.current = true
    try {
      const answers = answersOf(fields, typed, correction?.answers)
      const submission = correction ? await resubmit(reference, correction.version, answers) : await submitRequest(reference, answers)
      if (submission.done) {
        const { step, handledBy } = submission.result
        const notice: Notice =
          'version' in submission.result
            ? {
                tom: 'ok',
                titulo: 'Pedido reenviado',
                texto: `A versão ${submission.result.version} de ${reference} seguiu para o passo «${step}», com ${handledBy}.`,
              }
            : { tom: 'ok', titulo: 'Pedido submetido', texto: `Referência ${reference}. Seguiu para o passo «${step}», com ${handledBy}.` }
        const state: ReviewState = { notice }
        navigate(paths.inbox, { state })
        return
      }
      if (Object.keys(submission.fields).length) {
        setRefused(submission.fields)
        setTriedAll(true)
      } else setRefusal(submission.reason)
      focusSoon('passo-erro')
    } catch {
      setRefusal(`Não foi possível ${verb} o pedido. Tente outra vez daqui a pouco.`)
      focusSoon('passo-erro')
    } finally {
      sending.current = false
    }
  }

  function next() {
    if (stillUploading()) return
    if (screen.key === REVIEW) {
      void submit()
      return
    }
    const asked = screen.part?.questions ?? []
    const q = asked.find((x) => found[x.id])
    if (q) {
      setTried((t) => ({ ...t, ...Object.fromEntries(asked.map((x) => [x.id, true])) }))
      // a good date with a wrong time sends the person to the time
      const toTime = q.type === 'date-time' && !!dateFromText(typed[q.id] ?? '') && !timeOk(typed[timeKey(q.id)] ?? '')
      focusSoon(toTime ? inputId(timeKey(q.id)) : inputId(q.id))
      return
    }
    go(fromReview ? REVIEW : screens[idx + 1].key)
  }

  const previous = fromReview ? () => go(REVIEW) : idx > 0 ? () => go(screens[idx - 1].key) : undefined

  const wrong = (screen.part?.questions ?? []).filter((q) => tried[q.id] && visible(q))
  let stepError: ReactNode = refusal
  if (waited && uploading.length)
    stepError = uploading.length === 1 ? `Aguarde: ainda está a juntar «${uploading[0].name}».` : `Aguarde: ainda está a juntar ${uploading.length} ficheiros.`
  else if (screen.key === REVIEW && triedAll && count)
    stepError =
      count === 1
        ? `Ainda não pode ${verb}: falta corrigir 1 coisa, assinalada abaixo.`
        : `Ainda não pode ${verb}: faltam corrigir ${count} coisas, assinaladas abaixo.`
  else if (wrong.length)
    stepError = wrong.length === 1 ? 'Para continuar, corrija o campo assinalado.' : `Para continuar, corrija os ${wrong.length} campos assinalados.`

  const nextText =
    screen.key === REVIEW
      ? correcting
        ? 'Reenviar pedido'
        : 'Submeter pedido'
      : fromReview
        ? 'Guardar e voltar à revisão'
        : screens[idx + 1].key === REVIEW
          ? 'Rever o pedido'
          : 'Continuar'

  // ——— a files question: where to drop them, and the files attached, each with «Remover»
  function filesField(q: Question, alone: boolean) {
    const error = visible(q)
    const mine = files.filter((f) => f.field === q.id)
    return (
      <div className="flex max-w-reading flex-col gap-4">
        {!alone && (
          <div className="flex flex-col gap-1">
            <span id={labelId(q.id)} className={labelClass}>
              {q.label}
              {mark(q)}
            </span>
            <span id={helpId(q.id)} className="text-[14px] leading-5 text-ink-3">
              {helpOf(q)}
            </span>
          </div>
        )}
        <FileDrop
          inputId={inputId(q.id)}
          labelledBy={alone ? 'passo-titulo' : labelId(q.id)}
          describedBy={describedBy(alone ? 'passo-ajuda' : helpId(q.id), error && errorId(q.id), notAttached[q.id] && 'nao-junto-' + q.id)}
          required={needed(q)}
          wrong={!!error || !!notAttached[q.id]}
          multiple
          onFiles={(chosen) => void attach(q, chosen)}
          className="flex flex-col items-center gap-2 bg-bg px-6 py-7 text-center"
        >
          <span aria-hidden="true" className="grid size-12 place-items-center rounded-md bg-soft text-accent-ink">
            <Icon name="upload" size={22} />
          </span>
          <span className="text-[15px] font-semibold">
            Arraste os ficheiros para aqui ou <span className="text-accent-ink underline underline-offset-4">escolha do computador</span>
          </span>
        </FileDrop>
        <p role="status" className="m-0 text-[15px] leading-[22px] text-ink-2 empty:hidden">
          {uploading
            .filter((u) => u.field === q.id)
            .map((u) => `A juntar «${u.name}»…`)
            .join(' ')}
        </p>
        {notAttached[q.id] && (
          <span role="alert">
            <FieldError id={'nao-junto-' + q.id}>{notAttached[q.id]}</FieldError>
          </span>
        )}
        {error && <FieldError id={errorId(q.id)}>{error}</FieldError>}
        {mine.length > 0 && (
          <ul aria-label="Ficheiros juntos" className="edge m-0 list-none rounded-md bg-soft px-5 py-1">
            {mine.map((f, i) => (
              <li key={f.id} className={cx('flex items-center gap-3.5 py-3', i > 0 && 'border-t border-line-strong')}>
                <span aria-hidden="true" className="grid size-10 shrink-0 place-items-center rounded-tile bg-bg text-accent-ink">
                  <Icon name="fileText" size={20} />
                </span>
                <span className="flex min-w-0 flex-1 flex-col">
                  <span className="text-[15px] font-semibold [overflow-wrap:anywhere]">{f.filename}</span>
                  <span className="text-label-sm text-ink-3">{sent.includes(f.id) ? 'Já enviado com o pedido' : sizeOf(f.size)}</span>
                </span>
                {!sent.includes(f.id) && <IconButton icon="trash" danger label={`Remover ${f.filename}`} onClick={() => void remove(q, f)} />}
              </li>
            ))}
          </ul>
        )}
      </div>
    )
  }

  // ——— one question: `alone`, the title of the screen is its label
  function field(q: Question, alone: boolean) {
    if (takesFiles(q)) return filesField(q, alone)
    const error = visible(q)
    const desc = describedBy(alone && 'passo-ajuda', error && errorId(q.id))
    const props = {
      'aria-invalid': error ? true : undefined,
      'aria-describedby': desc,
      'aria-labelledby': alone ? 'passo-titulo' : undefined,
    }
    const text = (key: string, mask?: (v: string) => string) => ({
      value: typed[key] ?? '',
      onChange: (e: ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => {
        const input = e.target
        if (!mask) return change(key, input.value, q.id)
        // The mask writes the whole text again, which would put the cursor at its end: it goes back
        // after as many letters and digits as were before it
        const before = significant(input.value.slice(0, input.selectionStart ?? input.value.length))
        const masked = mask(input.value)
        flushSync(() => change(key, masked, q.id))
        const at = caretAfter(masked, before)
        input.setSelectionRange(at, at)
      },
    })
    const label = !alone && (
      <label htmlFor={inputId(q.id)} className={labelClass}>
        {q.label}
        {mark(q)}
      </label>
    )
    const legend = (
      <legend className={alone ? 'sr-only' : cx(labelClass, 'mb-2.5 p-0')}>
        {q.label}
        {!alone && mark(q)}
      </legend>
    )
    let input: ReactNode
    if (q.type === 'long-text') {
      input = (
        <>
          {label}
          <textarea id={inputId(q.id)} rows={5} className={textareaClass(!!error)} {...props} {...text(q.id)} />
        </>
      )
    } else if (q.type === 'single-choice' || q.type === 'yes-no') {
      const options = q.type === 'yes-no' ? ['sim', 'não'] : q.options
      input = (
        <fieldset
          id={inputId(q.id)}
          tabIndex={-1}
          aria-invalid={props['aria-invalid']}
          aria-describedby={desc}
          className="m-0 flex flex-col gap-3 border-0 p-0 outline-none"
        >
          {legend}
          {options.map((option) => (
            <label key={option} className={cardClass(typed[q.id] === option, 'min-h-14')}>
              <input
                type="radio"
                name={q.id}
                value={option}
                checked={typed[q.id] === option}
                onChange={() => change(q.id, option, q.id)}
                className={cx(radioClass, 'mt-0.5')}
              />
              <span className="text-[16px] leading-[22px] font-semibold">{q.type === 'yes-no' ? (option === 'sim' ? 'Sim' : 'Não') : option}</span>
            </label>
          ))}
        </fieldset>
      )
    } else if (q.type === 'date' || q.type === 'date-time') {
      const starts = fields.find((x) => x.id === q.after)
      input = (
        <fieldset className="m-0 border-0 p-0">
          {legend}
          <div className="flex flex-wrap items-end gap-x-4 gap-y-3">
            <div className="flex flex-[0_1_236px] flex-col gap-2">
              <label htmlFor={inputId(q.id)} className="text-[15px] font-semibold">
                Data <span className="font-normal text-ink-3">dd/mm/aaaa</span>
              </label>
              <DateInput
                id={inputId(q.id)}
                calendarLabel={`Escolher a data de ${inSentence(q.label)} no calendário`}
                text={typed[q.id] ?? ''}
                iso={dateFromText(typed[q.id] ?? '')}
                min={starts && dateFromText(typed[starts.id] ?? '')}
                wrong={!!error}
                describedBy={desc}
                onChange={text(q.id, maskDate).onChange}
                onPick={(iso) => change(q.id, dayOf(iso), q.id)}
              />
            </div>
            {q.type === 'date-time' && (
              <div className="flex flex-[0_1_132px] flex-col gap-2">
                <label htmlFor={inputId(timeKey(q.id))} className="text-[15px] font-semibold">
                  Hora <span className="font-normal text-ink-3">hh:mm</span>
                </label>
                <input
                  id={inputId(timeKey(q.id))}
                  inputMode="numeric"
                  autoComplete="off"
                  aria-invalid={props['aria-invalid']}
                  aria-describedby={desc}
                  className={inputClass(!!error)}
                  {...text(timeKey(q.id), maskTime)}
                />
              </div>
            )}
          </div>
        </fieldset>
      )
    } else {
      const mask = q.type === 'nif' ? maskNif : q.type === 'iban' ? maskIban : undefined
      input = (
        <>
          {label}
          <input
            id={inputId(q.id)}
            inputMode={q.type === 'number' ? 'decimal' : q.type === 'nif' ? 'numeric' : undefined}
            autoComplete="off"
            className={inputClass(!!error, q.type === 'nif' ? 'max-w-56' : q.type === 'iban' ? 'max-w-[26rem]' : 'max-w-reading')}
            {...props}
            {...text(q.id, mask)}
          />
        </>
      )
    }
    return (
      <div
        className="flex max-w-reading flex-col gap-2.5"
        onBlur={(e) => {
          // Going from a date to its time, or to its calendar, is not leaving the question
          if (!e.currentTarget.contains(e.relatedTarget)) setLeft((l) => ({ ...l, [q.id]: true }))
        }}
      >
        {input}
        {error && <FieldError id={errorId(q.id)}>{error}</FieldError>}
      </div>
    )
  }

  const profile: Array<[string, string | null]> = [
    ['Nome', form.requester.name],
    ['Cargo', form.requester.jobTitle],
    ['Unidade orgânica', form.requester.unit],
    ['Chefia direta', form.requester.manager],
  ]
  const profileList = (
    <dl className="m-0 grid max-w-reading grid-cols-[max-content_1fr] gap-x-6 gap-y-2.5 text-[16px] leading-6">
      {profile.map(([label, value]) => (
        <div key={label} className="contents">
          <dt className="font-semibold">{label}</dt>
          <dd className="m-0 text-ink-2">{value || '—'}</dd>
        </div>
      ))}
    </dl>
  )

  // ——— the questions of a screen, each with the notes of the return on it
  const questionsOf = (part: Part, alone: boolean) =>
    part.questions.map((q) => (
      <div key={q.id} className="flex flex-col gap-4">
        {notesOn(q).length > 0 && <div className="flex max-w-reading flex-col gap-2">{notesOf(q)}</div>}
        {field(q, alone)}
      </div>
    ))

  let body: ReactNode
  if (screen.profile)
    body = (
      <>
        {profileList}
        {screen.part && questionsOf(screen.part, false)}
      </>
    )
  else if (screen.part) body = questionsOf(screen.part, screen.part.single)
  else
    body = (
      <>
        {correction && (
          <div className="edge flex max-w-reading flex-col gap-1.5 rounded-md bg-warning-soft px-5 py-4.5 text-ink">
            <p className="m-0 flex items-center gap-2.5 text-[17px] leading-6 font-semibold">
              <Icon name="reset" size={20} className="text-warning" />
              Devolvido por {correction.returned.by} · {correction.returned.reasons.join(', ')}
            </p>
            {told && <p className="m-0 text-[15px] leading-[23px]">{told}</p>}
          </div>
        )}
        <ol aria-label="O pedido" className="m-0 flex max-w-reading list-none flex-col gap-4 p-0">
          {screens
            .filter((s) => s.profile || s.part)
            .map((s) => {
              const asked = s.part?.questions ?? []
              const alone = !!s.part?.single && !s.profile
              const errors = asked.filter((q) => (triedAll || refused[q.id]) && found[q.id])
              const noted = asked.filter((q) => notesOn(q).length > 0)
              const toField = (q: Question) => (
                <button type="button" className={cx(secondarySmall, 'self-start')} onClick={() => goToField(q)}>
                  <Icon name="pen" size={16} />
                  {'Ir para o campo '}
                  <span className="sr-only">{q.label}</span>
                </button>
              )
              return (
                <li
                  key={s.key}
                  className={cx(
                    'flex flex-col gap-3 rounded-md bg-panel p-5',
                    errors.length
                      ? 'border-2 border-error'
                      : noted.length
                        ? 'border border-line-strong shadow-[inset_4px_0_0_var(--color-warning)]'
                        : 'border border-line',
                  )}
                >
                  <div className="flex flex-wrap items-center justify-between gap-3">
                    <h3 className="m-0 text-[17px] font-semibold">{s.name}</h3>
                    {alone && noted.length > 0
                      ? toField(asked[0])
                      : asked.length > 0 && (
                          <button type="button" className={secondarySmall} onClick={() => go(s.key, true)}>
                            <Icon name="pen" size={16} />
                            {'Alterar '}
                            <span className="sr-only">{s.name}</span>
                          </button>
                        )}
                  </div>
                  {s.profile && profileList}
                  {asked.map((q) => (
                    <div key={q.id} className="flex flex-col gap-2">
                      <p className="m-0 text-[16px] leading-6 text-ink-2 [overflow-wrap:anywhere]">
                        {!alone && <span className="block text-[15px] font-semibold text-ink">{q.label}</span>}
                        {shown(q, typed, files)}
                      </p>
                      {notesOf(q)}
                      {errors.includes(q) && <FieldError>{found[q.id]}</FieldError>}
                      {!alone && noted.includes(q) && toField(q)}
                    </div>
                  ))}
                </li>
              )
            })}
        </ol>
      </>
    )

  // The title says whether its only question is mandatory, or that all the questions are optional
  const asked = screen.part?.questions ?? []
  const required = screen.part?.single && !screen.profile && needed(asked[0])
  const optional = asked.length > 0 && !asked.some(needed)
  return (
    <WizardLayout
      title={correcting ? `Corrigir ${reference}` : form.workflow}
      pct={Math.round(((idx + 1) / screens.length) * 100)}
      exitTo={correcting ? paths.inbox : paths.newRequest}
      exitSr={`sem ${verb} o pedido`}
    >
      <Flash key={notice?.n} notice={notice?.notice ?? null} onClose={() => setNotice(null)} />
      <form
        noValidate
        aria-labelledby="passo-titulo"
        onSubmit={(e) => {
          e.preventDefault()
          next()
        }}
        onKeyDown={(e) => {
          // Holding Enter down is one press, and the summary is only submitted by its button
          if (e.key === 'Enter' && e.repeat) e.preventDefault()
          else enterMovesOn(e, screen.key === REVIEW ? () => undefined : next)
        }}
        className="flex w-full max-w-[900px] flex-col gap-7"
      >
        <div className="flex max-w-reading flex-col gap-3">
          <p aria-hidden="true" className="m-0 flex flex-wrap items-center gap-x-2.5 gap-y-1 text-[14px] leading-5 font-semibold text-accent-ink">
            <span>
              Passo {idx + 1} de {screens.length}
            </span>
            <span>·</span>
            <span>{screen.name}</span>
          </p>
          <h2 id="passo-titulo" tabIndex={-1} className="m-0 text-[32px] leading-10 font-extrabold tracking-question outline-none">
            <span className="sr-only">
              Passo {idx + 1} de {screens.length}:
            </span>{' '}
            {screen.q}
            {required && (
              <>
                {' '}
                <Req />
                <span className="sr-only"> (obrigatório)</span>
              </>
            )}
            {optional && (
              <>
                {' '}
                <span className="text-[20px] font-semibold text-ink-3">(opcional)</span>
              </>
            )}
          </h2>
          <p id="passo-ajuda" className="m-0 text-[17px] leading-[27px] text-ink-2">
            {screen.help}
          </p>
        </div>
        {stepError && <StepError>{stepError}</StepError>}
        {body}
        <WizardFooter
          previous={previous}
          previousText={fromReview ? 'Voltar à revisão' : 'Anterior'}
          next={next}
          nextText={nextText}
          last={screen.key === REVIEW}
          enterHint={screen.key !== REVIEW}
        />
      </form>
    </WizardLayout>
  )
}
