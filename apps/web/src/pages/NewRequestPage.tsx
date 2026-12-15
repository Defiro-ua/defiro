import { useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { listStartable, startRequest, type Startable } from '../api/newRequests'
import { Button } from '../components/Button'
import { Flash, type Notice } from '../components/Flash'
import { Icon } from '../components/Icon'
import { AppShell } from '../components/layout/AppShell'
import { useFocusOnArrival } from '../lib/useFocusOnArrival'
import { useProfile } from '../lib/useProfile'
import { workingDays } from '../lib/workingDays'
import { paths } from '../routes'

const notStarted: Record<403 | 404, Notice> = {
  403: { tom: 'bad', titulo: 'Não pode iniciar este pedido', texto: 'Este procedimento já não é da sua unidade ou grupo.' },
  404: { tom: 'bad', titulo: 'Este procedimento já não existe', texto: 'Escolha outro da lista.' },
}

/** E03 · Novo pedido (UC13): the workflows the person may start; «Iniciar pedido» starts one and opens its form */
export function NewRequestPage() {
  const profile = useProfile()
  const navigate = useNavigate()
  const headingRef = useRef<HTMLHeadingElement>(null)
  useFocusOnArrival(headingRef)
  const [workflows, setWorkflows] = useState<Startable[] | null | 'failed'>(null)
  const [notice, setNotice] = useState<Notice | null>(null)
  const starting = useRef(false)

  useEffect(() => {
    let current = true
    listStartable().then(
      (list) => current && setWorkflows(list),
      () => current && setWorkflows('failed'),
    )
    return () => {
      current = false
    }
  }, [])

  async function start(workflow: string) {
    if (starting.current) return
    starting.current = true
    try {
      const started = await startRequest(workflow)
      if (started.started) navigate(paths.requestForm(started.reference))
      else setNotice(notStarted[started.status])
    } catch {
      setNotice({ tom: 'bad', titulo: 'Não foi possível iniciar o pedido', texto: 'Tente outra vez daqui a pouco.' })
    } finally {
      starting.current = false
    }
  }

  return (
    <AppShell profile={profile} active="new-request" mainClassName="max-w-content gap-8">
      <Flash notice={notice} onClose={() => setNotice(null)} />
      <header className="flex flex-col gap-3">
        <h1 ref={headingRef} tabIndex={-1} className="m-0 text-headline-lg outline-none">
          Novo <span className="text-orange">pedido</span>
        </h1>
        <p className="m-0 max-w-prose-lg text-body-lg text-ink-2">Escolha o procedimento. Os dados do seu perfil entram sozinhos no formulário.</p>
      </header>

      {workflows === null && (
        <p role="status" className="m-0 text-ink-2">
          A carregar…
        </p>
      )}
      {workflows === 'failed' && (
        <p role="alert" className="m-0 font-semibold text-error">
          Não foi possível ler os procedimentos. Recarregue a página daqui a pouco.
        </p>
      )}
      {Array.isArray(workflows) && (
        <section aria-labelledby="titulo-procedimentos" className="flex flex-col gap-5">
          <h2 id="titulo-procedimentos" className="m-0 text-title-lg font-semibold">
            Procedimentos que pode iniciar · {workflows.length}
          </h2>
          {workflows.length === 0 ? (
            <p className="m-0 text-[15px] leading-[23px] text-ink-2">Ainda não há procedimentos que possa iniciar.</p>
          ) : (
            <ul className="m-0 flex list-none flex-wrap gap-6 p-0">
              {workflows.map((w) => (
                <li key={w.workflow} className="flex min-w-[280px] flex-[0_1_420px]">
                  <article aria-labelledby={'wf-' + w.workflow} className="box-border flex flex-1 flex-col gap-3.5 rounded-md border border-line bg-panel p-7">
                    <span aria-hidden="true" className="grid size-12 place-items-center rounded-md bg-soft text-accent-ink">
                      <Icon name="briefcase" size={22} />
                    </span>
                    <h3 id={'wf-' + w.workflow} className="m-0 text-title-lg font-semibold">
                      {w.name}
                    </h3>
                    <dl className="m-0 flex flex-col gap-1.5 text-[14px] leading-[21px]">
                      <div className="flex flex-wrap gap-1.5">
                        <dt className="font-semibold">Percurso:</dt>
                        <dd className="m-0 text-ink-2">
                          {w.path.join(' → ')}
                          {w.days ? ` · até ${workingDays(w.days)} no total` : ''}
                        </dd>
                      </div>
                    </dl>
                    <span className="flex-1" />
                    <Button onClick={() => void start(w.workflow)} iconRight="arrowRight" className="self-start">
                      {'Iniciar pedido '}
                      <span className="sr-only">de {w.name}</span>
                    </Button>
                  </article>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}
      <p className="m-0 flex items-start gap-2 text-[14px] leading-[21px] text-ink-2">
        <Icon name="info" size={18} className="text-accent-ink" />
        <span>Só aparecem os procedimentos que a sua unidade ou grupo pode iniciar.</span>
      </p>
    </AppShell>
  )
}
