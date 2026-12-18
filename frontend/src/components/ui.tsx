import { useEffect, useId, useRef } from 'react'
import type { ButtonHTMLAttributes, ReactNode } from 'react'
import { AlertCircle, CheckCircle2, ClipboardList, Clock3, LoaderCircle, X } from 'lucide-react'
import { labels } from '../utils/domain'
import type { ApiProblem } from '../api/client'

export function Button({ children, busy, variant = 'primary', disabled, className = '', ...props }:
  ButtonHTMLAttributes<HTMLButtonElement> & { busy?: boolean; variant?: 'primary' | 'secondary' | 'quiet' }) {
  return <button type="button" {...props} disabled={disabled || busy} className={'button ' + variant + ' ' + className}>
    {busy && <LoaderCircle aria-hidden className="spin" size={16} />}{children}
  </button>
}

export function Card({ children, className = '' }: { children: ReactNode; className?: string }) {
  return <section className={'card ' + className}>{children}</section>
}

export function Heading({ title, subtitle, action, before }: { title: string; subtitle?: string; action?: ReactNode; before?: ReactNode }) {
  return <header className="page-heading">
    <div>{before}<h1>{title}</h1>{subtitle && <p>{subtitle}</p>}</div>{action}
  </header>
}

export function Field({ label, hint, children }: { label: string; hint?: string; children: (id: string) => ReactNode }) {
  const id = useId()
  return <div className="field"><label htmlFor={id}>{label}</label>{children(id)}
    {hint && <p className="hint">{hint}</p>}</div>
}

export function Status({ status }: { status: string }) {
  const tone = ['CONFIRMED', 'DELIVERED'].includes(status) ? 'success' : ['PROPOSED', 'INITIATED', 'IN_TRANSIT'].includes(status)
    ? 'warning' : status === 'REJECTED' ? 'error' : status === 'SUPERSEDED' ? 'neutral' : 'teal'
  const Icon = tone === 'success' ? CheckCircle2 : tone === 'warning' ? Clock3 : AlertCircle
  return <span className={'badge ' + tone}><Icon size={14} aria-hidden />{labels[status] || status}</span>
}

export function Notice({ children, tone = 'info' }: { children: ReactNode; tone?: 'info' | 'error' | 'success' | 'warning' }) {
  const Icon = tone === 'success' ? CheckCircle2 : AlertCircle
  return <div role={tone === 'error' ? 'alert' : 'status'} className={'notice ' + tone}><Icon size={19} aria-hidden /><div>{children}</div></div>
}

export function Problem({ error, retry }: { error: ApiProblem | null | undefined; retry?: () => void }) {
  return error ? <Notice tone="error">{error.message}{retry && <div className="mt-2"><Button variant="secondary" onClick={retry}>Refresh</Button></div>}</Notice> : null
}

export function Loading() {
  return <div role="status" className="skeleton-card"><LoaderCircle size={18} className="spin" aria-hidden />
    <span>Loading…</span><span className="skeleton-line" aria-hidden /></div>
}

export function Empty({ title, detail, action }: { title: string; detail: string; action?: ReactNode }) {
  return <div className="empty"><span className="empty-icon"><ClipboardList aria-hidden size={24} /></span>
    <h3>{title}</h3><p>{detail}</p>{action}</div>
}

export function ConfirmDialog({ title, detail, confirmLabel, close, confirm, busy, error, children, disabled }:
  { title: string; detail: string; confirmLabel: string; close: () => void; confirm: () => void; busy: boolean;
    error?: ApiProblem | null; children?: ReactNode; disabled?: boolean }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const titleId = useId()
  const detailId = useId()
  useEffect(() => {
    const element = dialog.current
    element?.showModal()
    return () => { element?.close() }
  }, [])
  return <dialog className="confirmation" aria-labelledby={titleId} aria-describedby={detailId} ref={dialog}
    onCancel={event => { event.preventDefault(); if (!busy) close() }}>
    <div className="flex items-start justify-between gap-4"><h2 id={titleId}>{title}</h2>
      <Button variant="quiet" aria-label="Close confirmation" onClick={close} disabled={busy}><X size={19} aria-hidden /></Button></div>
    <p id={detailId}>{detail}</p>{children}<Problem error={error} />
    <footer><Button autoFocus variant="secondary" disabled={busy} onClick={close}>Cancel</Button>
      <Button busy={busy} disabled={disabled} onClick={confirm}>{confirmLabel}</Button></footer>
  </dialog>
}
