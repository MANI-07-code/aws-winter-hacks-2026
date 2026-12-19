import { useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowRight, BedDouble, Eye, EyeOff, HeartHandshake, ShieldCheck, Truck } from 'lucide-react'
import { Navigate } from 'react-router-dom'
import { Button, Field, Notice, Problem } from '../../components/ui'
import { useAuth, sessionPath } from '../../context/Auth'
import { useAction } from '../../hooks/requests'
import { Brand } from '../../layouts/Workspace'

export function LoginPage() {
  const { profile, signIn, notice } = useAuth()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [visible, setVisible] = useState(false)
  const action = useAction()
  if (profile) return <Navigate to={sessionPath(profile)} replace />
  function submit(event: FormEvent) {
    event.preventDefault()
    void action.run(async () => { await signIn(email.trim(), password); setPassword('') })
  }
  return <main className="sign-in">
    <section className="sign-in-story">
      <Brand />
      <div className="story-content">
        <span className="story-icon"><HeartHandshake size={32} aria-hidden /></span>
        <h1>Move people or<br /> move resources?</h1>
        <p>Help people find safe winter shelter by making better use of the beds and blankets already available.</p>
        <ul><li><BedDouble size={20} aria-hidden /> Find available shelter</li>
          <li><Truck size={20} aria-hidden /> Coordinate blanket transfers</li></ul>
      </div>
      <div className="story-footer"><ShieldCheck size={17} aria-hidden /> Secure access for your ShelterTrust account</div>
    </section>
    <section className="sign-in-form">
      <div className="login-inner">
        <div className="mobile-login-brand"><Brand /></div>
        <h2>Sign in to ShelterTrust</h2><p>Use your provisioned account to open your workspace.</p>
        <form onSubmit={submit} className="form-stack">
          {notice && <Notice tone={notice.tone}>{notice.text}</Notice>}
          <Problem error={action.error} />
          <Field label="Email">{id => <input id={id} type="email" autoComplete="username" required value={email}
            placeholder="name@example.org" onChange={e => setEmail(e.target.value)} />}</Field>
          <Field label="Password">{id => <div className="password-box"><input id={id} type={visible ? 'text' : 'password'}
            autoComplete="current-password" required value={password} onChange={e => setPassword(e.target.value)} />
            <Button variant="quiet" aria-label={visible ? 'Hide password' : 'Show password'} aria-pressed={visible} onClick={() => setVisible(value => !value)}>
              {visible ? <EyeOff size={19} aria-hidden /> : <Eye size={19} aria-hidden />}</Button></div>}</Field>
          <Button type="submit" busy={action.busy} className="login-submit">Sign in <ArrowRight size={17} aria-hidden /></Button>
        </form>
      </div>
    </section>
  </main>
}
