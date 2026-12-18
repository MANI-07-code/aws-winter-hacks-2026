import { useEffect, useRef, useState } from 'react'
import { problem } from '../api/client'
import type { ApiProblem } from '../api/client'

export function useLoad<T>(load: (signal: AbortSignal) => Promise<T>) {
  const [state, setState] = useState<{ data?: T; error?: ApiProblem; loading: boolean; source?: typeof load }>({ loading: true })
  const [revision, setRevision] = useState(0)
  useEffect(() => {
    const controller = new AbortController()
    load(controller.signal).then(
      data => { if (!controller.signal.aborted) setState({ data, loading: false, source: load }) },
      error => { if (!controller.signal.aborted) setState({ error: problem(error), loading: false, source: load }) },
    )
    return () => controller.abort()
  }, [load, revision])
  const reload = () => { setState(state => ({ ...state, loading: true, error: undefined })); setRevision(value => value + 1) }
  return { ...(state.source === load ? state : { loading: true, data: undefined, error: undefined }), reload }
}

export function useAction() {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<ApiProblem | null>(null)
  const active = useRef(false)
  async function run(action: () => Promise<void>) {
    if (active.current) return
    active.current = true
    setBusy(true)
    setError(null)
    try { await action() }
    catch (failure) { setError(problem(failure)) }
    finally { active.current = false; setBusy(false) }
  }
  return { busy, error, run, clear: () => setError(null) }
}
