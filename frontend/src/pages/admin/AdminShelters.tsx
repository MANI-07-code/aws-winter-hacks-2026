import { useState } from 'react'
import type { FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../../api/client'
import { emptyLocation, LocationPicker } from '../../components/LocationPicker'
import { Button, Card, Field, Heading, Loading, Notice, Problem } from '../../components/ui'
import { useAction, useLoad } from '../../hooks/requests'
import { coordinates } from '../../utils/domain'

export function AdminSheltersPage() {
  const coordinators = useLoad(api.availableCoordinators)
  const [name, setName] = useState('')
  const [location, setLocation] = useState(emptyLocation)
  const [coordinatorId, setCoordinatorId] = useState('')
  const [water, setWater] = useState(false)
  const [toilets, setToilets] = useState(false)
  const [accessible, setAccessible] = useState(false)
  const [validation, setValidation] = useState('')
  const [registered, setRegistered] = useState('')
  const [formRevision, setFormRevision] = useState(0)
  const action = useAction()

  function submit(event: FormEvent) {
    event.preventDefault()
    action.clear()
    setValidation('')
    setRegistered('')
    const point = coordinates(location.latitude, location.longitude)
    if (!name.trim() || !location.address.trim() || !point || !location.verified) {
      setValidation('Enter a shelter name and address, then verify both coordinates.')
      return
    }
    if (!coordinators.data?.some(person => person.id === coordinatorId)) {
      setValidation('Select an unassigned coordinator.')
      return
    }
    void action.run(async () => {
      const saved = await api.registerShelter({
      name: name.trim(), location: location.address.trim(), ...point, coordinatesVerified: true,
      hasWater: water, hasToilets: toilets, wheelchairAccessible: accessible, coordinatorId,
      })
      setRegistered(saved.name)
      setName('')
      setLocation(emptyLocation)
      setCoordinatorId('')
      setWater(false)
      setToilets(false)
      setAccessible(false)
      setFormRevision(revision => revision + 1)
      coordinators.reload()
    })
  }

  return <>
    <Heading title="Register shelter" action={<Link className="button secondary" to="/admin/records/shelters">View registered shelters</Link>} />
    <Card className="max-w-3xl">
      <form className="form-stack" onSubmit={submit}>
        {registered && <Notice tone="success">Registered {registered}. The assigned coordinator can initialize inventory.</Notice>}
        {validation && <Notice tone="error">{validation}</Notice>}
        <Problem error={action.error} retry={action.error?.status === 409 ? coordinators.reload : undefined} />
        <Field label="Shelter name">{id => <input id={id} required maxLength={255} value={name}
          onChange={event => setName(event.target.value)} />}</Field>
        <LocationPicker key={formRevision} value={location} onChange={setLocation} maxLength={255} requireConfirmation />
        <fieldset><legend className="field-legend mb-1">Facilities</legend>
          <label className="checkbox"><input type="checkbox" checked={water}
            onChange={event => setWater(event.target.checked)} />Drinking water available</label>
          <label className="checkbox"><input type="checkbox" checked={toilets}
            onChange={event => setToilets(event.target.checked)} />Functional toilets available</label>
          <label className="checkbox"><input type="checkbox" checked={accessible}
            onChange={event => setAccessible(event.target.checked)} />Wheelchair accessible</label>
        </fieldset>
        <Field label="Assigned coordinator">{id => <select id={id} required value={coordinatorId}
          disabled={coordinators.loading || !coordinators.data?.length}
          onChange={event => setCoordinatorId(event.target.value)}>
          <option value="">Select a coordinator</option>
          {coordinators.data?.map(person => <option key={person.id} value={person.id}>{person.displayName}</option>)}
        </select>}</Field>
        {coordinators.loading && <Loading />}
        <Problem error={coordinators.error} retry={coordinators.reload} />
        {coordinators.data?.length === 0 && <Notice>No unassigned coordinators are available.</Notice>}
        <div><Button type="submit" busy={action.busy} disabled={coordinators.loading || !coordinators.data?.length}>Register shelter</Button></div>
      </form>
    </Card>
  </>
}
