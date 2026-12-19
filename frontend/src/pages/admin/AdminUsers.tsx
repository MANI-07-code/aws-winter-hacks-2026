import { useState } from 'react'
import type { FormEvent } from 'react'
import { api } from '../../api/client'
import { Button, Card, Field, Heading, Loading, Notice, Problem } from '../../components/ui'
import { useAction, useLoad } from '../../hooks/requests'
import type { RegisterUser } from '../../types/api'

const emptyForm: RegisterUser = {
  fullName: '', email: '', phoneNumber: '', initialPassword: '', confirmPassword: '', role: 'OUTREACH_WORKER',
}
const roleLabels = { OUTREACH_WORKER: 'Outreach worker', COORDINATOR: 'Coordinator', ADMIN: 'Administrator' }

export function AdminUsersPage() {
  const list = useLoad(api.adminUsers)
  const action = useAction()
  const [form, setForm] = useState(emptyForm)
  const [validation, setValidation] = useState('')
  const [registered, setRegistered] = useState('')

  function submit(event: FormEvent) {
    event.preventDefault()
    action.clear()
    setValidation('')
    setRegistered('')
    if (form.initialPassword !== form.confirmPassword) {
      setValidation('The initial passwords must match.')
      return
    }
    void action.run(async () => {
      const user = await api.registerUser(form)
      setForm(emptyForm)
      setRegistered(user.email)
      list.reload()
    })
  }

  return <>
    <Heading title="Manage users" />
    <div className="split">
      <Card>
        <h2>Register a user</h2>
        <form className="form-stack" onSubmit={submit} autoComplete="off">
          {validation && <Notice tone="error">{validation}</Notice>}
          {registered && <Notice tone="success">Registered {registered}. They must change their initial password at sign-in.</Notice>}
          <Problem error={action.error} />
          <Field label="Full name">{id => <input id={id} required maxLength={255} value={form.fullName}
            onChange={event => setForm({ ...form, fullName: event.target.value })} />}</Field>
          <Field label="Email">{id => <input id={id} type="email" required maxLength={255} value={form.email}
            onChange={event => setForm({ ...form, email: event.target.value })} />}</Field>
          <Field label="Phone number (optional)">{id => <input id={id} type="tel" maxLength={16} value={form.phoneNumber}
            onChange={event => setForm({ ...form, phoneNumber: event.target.value })} />}</Field>
          <Field label="Role">{id => <select id={id} value={form.role} onChange={event => setForm({
            ...form, role: event.target.value === 'COORDINATOR' ? 'COORDINATOR' : 'OUTREACH_WORKER',
          })}><option value="OUTREACH_WORKER">Outreach worker</option><option value="COORDINATOR">Coordinator</option></select>}</Field>
          <Field label="Initial password" hint="Use at least 15 characters.">{id => <input id={id} type="password"
            autoComplete="new-password" required minLength={15} maxLength={1024} value={form.initialPassword}
            onChange={event => setForm({ ...form, initialPassword: event.target.value })} />}</Field>
          <Field label="Confirm initial password">{id => <input id={id} type="password" autoComplete="new-password"
            required maxLength={1024} value={form.confirmPassword}
            onChange={event => setForm({ ...form, confirmPassword: event.target.value })} />}</Field>
          <Button type="submit" busy={action.busy}>Register user</Button>
        </form>
      </Card>
      <Card>
        <h2>Registered users</h2>
        {list.loading && <Loading />}
        <Problem error={list.error} retry={list.reload} />
        {list.data && <div className="table-wrap"><table aria-label="Registered users">
          <thead><tr><th scope="col">Name</th><th scope="col">Email</th><th scope="col">Role</th></tr></thead>
          <tbody>{list.data.map(user => <tr key={user.id}>
            <td>{user.displayName}</td><td>{user.email}</td><td>{roleLabels[user.role]}</td>
          </tr>)}</tbody>
        </table></div>}
      </Card>
    </div>
  </>
}
