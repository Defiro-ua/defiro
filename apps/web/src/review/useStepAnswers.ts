import { useEffect, useRef, useState } from 'react'
import { attachStepFile, keepAnswers, removeStepFile, type StepFile, type StepForm } from '../api/engine'
import type { Question } from '../api/newRequests'
import { focusSoon } from '../lib/focus'
import { answersOf, fileProblem, problemOf, problems, typedOf, type Typed } from '../request/answers'

/** The id of the field of a step's question, and of its message */
export const inputId = (id: string) => 'resposta-' + id
export const errorId = (id: string) => 'erro-resposta-' + id

// How long after the last key the draft is kept: what she types is saved, not every key
const KEEP_AFTER_MS = 700

/** What the reviewer answers in the step's questions (#102): what she typed, her files, and what is wrong */
export type StepAnswers = ReturnType<typeof useStepAnswers>

/**
 * The answers to the questions of the step the reviewer took, kept as her draft while she types,
 * as her notes are (UC19). They start from her draft, or else from the answers of the step's last
 * approval, from before the request came back.
 */
export function useStepAnswers(task: string | null, form: StepForm | null) {
  const questions = form?.questions ?? []
  const [typed, setTyped] = useState<Typed>(() => typedOf(questions, form?.answers ?? {}))
  const [files, setFiles] = useState<StepFile[]>(form?.files ?? [])
  // What is wrong, by question, once she tried to approve or the Engine refused, until it changes
  const [errors, setErrors] = useState<Record<string, string>>({})
  const [notAttached, setNotAttached] = useState<Record<string, string>>({})
  const [kept, setKept] = useState<'' | 'kept' | 'failed'>('')
  const [uploading, setUploading] = useState(0)
  const changed = useRef(false)
  // The save waiting for her to stop typing, and its timer
  const pending = useRef<{ save: () => Promise<void>; timer: ReturnType<typeof setTimeout> } | null>(null)

  useEffect(() => {
    if (!task || !changed.current) return
    // Only what is right goes in the draft: the Engine keeps answers, not what is half typed
    const right = Object.fromEntries(Object.entries(answersOf(questions, typed, form?.answers)).filter(([id]) => !problemOf(questionOf(id), typed)))
    const save = () =>
      keepAnswers(task, right).then(
        () => setKept('kept'),
        () => setKept('failed'),
      )
    const timer = setTimeout(() => void keepNow(), KEEP_AFTER_MS)
    pending.current = { save, timer }
    return () => clearTimeout(timer)
    // questions and form come with the task, and do not change while she has it
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [task, typed])

  // What she typed last is kept when she leaves the request too
  useEffect(() => () => void keepNow(), [])

  /** Keeps now what is waiting to be kept: before «Aprovar», so the save never comes after the approval */
  async function keepNow() {
    const waiting = pending.current
    if (!waiting) return
    pending.current = null
    clearTimeout(waiting.timer)
    await waiting.save()
  }

  const questionOf = (id: string) => questions.find((q) => q.id === id) as Question

  function change(key: string, value: string, field: string) {
    changed.current = true
    setTyped((t) => ({ ...t, [key]: value }))
    setErrors(({ [field]: _gone, ...rest }) => rest)
    setKept('')
  }

  async function attach(q: Question, chosen: File[]) {
    if (!task) return
    const reasons = chosen.map(fileProblem).filter(Boolean)
    setUploading((n) => n + 1)
    for (const file of chosen.filter((f) => !fileProblem(f))) {
      try {
        const attachment = await attachStepFile(task, q.id, file)
        if (attachment.done) setFiles((fs) => [...fs, attachment.file])
        else reasons.push(attachment.reason)
      } catch {
        reasons.push(`Não foi possível juntar «${file.name}». Tente outra vez daqui a pouco.`)
      }
    }
    setUploading((n) => n - 1)
    setNotAttached((n) => ({ ...n, [q.id]: reasons.join(' ') }))
    setErrors(({ [q.id]: _gone, ...rest }) => rest)
  }

  async function remove(q: Question, file: StepFile) {
    if (!task) return
    try {
      await removeStepFile(task, file.id)
      setFiles((fs) => fs.filter((f) => f.id !== file.id))
      setNotAttached((n) => ({ ...n, [q.id]: '' }))
      focusSoon(inputId(q.id))
    } catch {
      setNotAttached((n) => ({ ...n, [q.id]: `Não foi possível remover «${file.filename}». Tente outra vez daqui a pouco.` }))
    }
  }

  /** The answers to send with «Aprovar», or null when something is wrong, shown next to its question */
  function checked(): Record<string, unknown> | null {
    // A file has no size here: only its question counts
    const found = problems(
      questions,
      typed,
      files.map((f) => ({ ...f, size: 0 })),
    )
    if (Object.keys(found).length) {
      refuse(found)
      return null
    }
    return answersOf(questions, typed, form?.answers)
  }

  /** What is wrong with each answer, as the Engine said it */
  function refuse(fields: Record<string, string>) {
    setErrors(fields)
    const first = questions.find((q) => fields[q.id])
    if (first) focusSoon(inputId(first.id))
  }

  return { questions, typed, files, errors, notAttached, kept, uploading: uploading > 0, change, attach, remove, checked, refuse, keepNow }
}
