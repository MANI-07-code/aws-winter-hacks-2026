import { useState } from 'react'
import type { FormEvent } from 'react'
import { Link, Navigate } from 'react-router-dom'
import { api } from '../../api/client'
import { Button, Field, Notice, Problem } from '../../components/ui'
import { sessionPath, useAuth } from '../../context/Auth'
import { useAction } from '../../hooks/requests'
import { Brand } from '../../layouts/Workspace'

export function ChangePasswordPage() {
  const { profile, signOut, finishPasswordChange } = useAuth()
  const action = useAction()
  const [current, setCurrent] = useState('')
  const [password, setPassword] = useState('')
  const [confirm, setConfirm] = useState('')
  const [validation, setValidation] = useState('')
  if (!profile) {
    return <Navigate to="/login" replace />
  }

  function submit(event: FormEvent) {
    event.preventDefault()
    action.clear()
    setValidation('')
    if (password !== confirm || password === current) {
      setValidation(password !== confirm ? 'The new passwords must match.' : 'Choose a different password.')
      return
    }
    void action.run(async () => {
      await api.changePassword({ currentPassword: current, newPassword: password, confirmPassword: confirm })
      finishPasswordChange()
    })
  }

  return <main className="sign-in-form">
    <div className="login-inner">
      <Brand />
      <h1>{profile.passwordChangeRequired ? 'Change your initial password' : 'Change password'}</h1>
      {!profile.passwordChangeRequired && <Link className="text-link" to={sessionPath(profile)}>Back to workspace</Link>}
      <p>Choose a new password and then sign in again to open your workspace.</p>
      <form className="form-stack" onSubmit={submit}>
        {validation && <Notice tone="error">{validation}</Notice>}
        <Problem error={action.error} />
        <Field label="Current password">{id => <input id={id} type="password" autoComplete="current-password"
          required maxLength={1024} value={current} onChange={event => setCurrent(event.target.value)} />}</Field>
        <Field label="New password" hint="Use at least 15 characters.">{id => <input id={id} type="password"
          autoComplete="new-password" required minLength={15} maxLength={1024} value={password}
          onChange={event => setPassword(event.target.value)} />}</Field>
        <Field label="Confirm new password">{id => <input id={id} type="password" autoComplete="new-password"
          required maxLength={1024} value={confirm} onChange={event => setConfirm(event.target.value)} />}</Field>
        <Button busy={action.busy} type="submit">Change password</Button>
        <Button variant="quiet" disabled={action.busy} onClick={signOut}>Sign out</Button>
      </form>
    </div>
  </main>
}
