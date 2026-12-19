import { useCallback, useState } from 'react'
import { ArrowLeft, ArrowRight, MapPin, Route, Users } from 'lucide-react'
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom'
import { api } from '../../api/client'
import { Button, Card, ConfirmDialog, Empty, Heading, Loading, Notice, Problem, Status } from '../../components/ui'
import { LocationLink } from '../../components/LocationLink'
import { fromLocation, LocationPicker } from '../../components/LocationPicker'
import type { LocationValue } from '../../components/LocationPicker'
import { useAction, useLoad } from '../../hooks/requests'
import { useWorkspace } from '../../layouts/Workspace'
import type { AssistanceRequest } from '../../types/api'
import { coordinates, dateLabel, numberLabel, shortId } from '../../utils/domain'
import { latestPlan, planPath, Stat } from './Overview'

export function RequestDetail() {
  const id = useParams().id!
  const navigate = useNavigate()
  const { state } = useLocation()
  const { setFreshProjection } = useWorkspace()
  const [correcting, setCorrecting] = useState(false)
  const [confirmRegeneration, setConfirmRegeneration] = useState(false)
  const [saved, setSaved] = useState(false)
  const query = useLoad(useCallback(async signal => {
    const [request, history] = await Promise.all([api.request(id, signal), api.history(id, signal)])
    return { request, history }
  }, [id]))
  const generation = useAction()
  const data = query.data
  const active = data ? latestPlan(data.history) : null
  const locked = active?.projection.status === 'PROPOSED' && active.workflow.capacityProtected
  const replaceable = !active || (active.projection.status === 'PROPOSED' && !locked)
  function generate() {
    void generation.run(async () => {
      const projection = await api.generate(id)
      setFreshProjection(projection)
      navigate(planPath(id, projection.allocationPlanId))
    })
  }
  return <>
    <Heading title={data?.request.location || 'Assistance request'}
      subtitle={data ? 'Request submitted ' + dateLabel(data.request.createdAt) : undefined}
      before={<Link to="/outreach/requests" className="text-link small inline-flex gap-1 items-center mb-3"><ArrowLeft size={15} aria-hidden /> My assistance requests</Link>}
      action={data && replaceable && <Button busy={generation.busy} onClick={() => active ? setConfirmRegeneration(true) : generate()}>
        <Route size={17} aria-hidden />{active ? 'Regenerate recommendation' : 'Generate allocation recommendation'}</Button>} />
    <div className="flow"><Problem error={query.error} retry={query.reload} />{query.loading && <Loading />}
      {!confirmRegeneration && <Problem error={generation.error} retry={query.reload} />}
      {state?.created && <Notice tone="success">Assistance request created.</Notice>}
      {saved && <Notice tone="success">Request location updated. Review any existing proposal for stale routing inputs.</Notice>}
      {data && <>
        <div className="stats"><Stat label="People requiring shelter" value={data.request.totalPeople} icon={Users} />
          <Stat label="Elderly people" value={data.request.elderlyCount} icon={Users} />
          {data.request.wheelchairUsers > 0 && <Stat label="Wheelchair users" value={data.request.wheelchairUsers} icon={Users} />}</div>
        <Card><div className="section-heading"><h2>Assistance location</h2>
          {locked ? <span className="hint">Location locked during approvals</span> : <Button variant="secondary" onClick={() => { setCorrecting(value => !value); setSaved(false) }}>{correcting ? 'Close location editor' : 'Correct location'}</Button>}</div>
          {correcting && !locked ? <Correction request={data.request} saved={() => { setCorrecting(false); setSaved(true); query.reload() }} />
            : <><p className="flex items-center gap-2"><MapPin size={17} className="icon-muted" aria-hidden /><LocationLink {...data.request} label={data.request.location} /></p>
              <p className="hint mt-1">{data.request.latitude !== null && data.request.longitude !== null
                ? data.request.latitude.toFixed(5) + ', ' + data.request.longitude.toFixed(5) : 'Address only · no verified coordinates saved'}</p></>}
          {(data.request.additionalNotes || data.request.availableVehicles !== null) && <div className="mt-3 hint">
            {data.request.availableVehicles !== null && <p>Available vehicles: {data.request.availableVehicles}</p>}
            {data.request.additionalNotes && <p className="whitespace-pre-wrap">{data.request.additionalNotes}</p>}
          </div>}
        </Card>
        <Card><div className="section-heading"><h2>Recommendation history</h2><Button variant="quiet" onClick={query.reload}>Refresh</Button></div>
          {!data.history.length ? <Empty title="No recommendations yet" detail="Generate an allocation recommendation to see shelter capacity and proposed redistribution." />
            : <div className="table-wrap" role="region" aria-label="Recommendation history table" tabIndex={0}><table><thead><tr><th>Plan</th><th>Status</th><th>Projected</th><th>Coverage</th><th><span className="sr-only">Open</span></th></tr></thead>
              <tbody>{data.history.map(plan => <tr key={plan.projection.allocationPlanId}>
                <td>Plan {shortId(plan.projection.allocationPlanId)}</td><td><Status status={plan.projection.status} /></td>
                <td>{plan.projection.projectedAccommodatedPeople} of {plan.projection.totalPeople}</td>
                <td>{numberLabel(plan.projection.accommodationCoveragePercent)}%</td>
                <td><Link className="button quiet" to={planPath(id, plan.projection.allocationPlanId)}>View plan <ArrowRight size={16} aria-hidden /></Link></td>
              </tr>)}</tbody></table></div>}
        </Card>
      </>}
    </div>
    {confirmRegeneration && <ConfirmDialog title="Replace the current proposal?" detail="This creates a new recommendation and supersedes the current proposal. Earlier versions remain in history."
      confirmLabel="Regenerate recommendation" busy={generation.busy} error={generation.error}
      close={() => { setConfirmRegeneration(false); generation.clear() }} confirm={generate} />}
  </>
}

function Correction({ request, saved }: { request: AssistanceRequest; saved: () => void }) {
  const [location, setLocation] = useState<LocationValue>(fromLocation(request))
  const action = useAction()
  const point = coordinates(location.latitude, location.longitude)
  return <form className="form-stack" onSubmit={event => {
    event.preventDefault()
    if (point && location.verified && location.address.trim()) void action.run(async () => {
      await api.correctLocation(request.id, { ...point, location: location.address.trim() }); saved()
    })
  }}>
    <LocationPicker value={location} onChange={setLocation} />
    <Problem error={action.error} />
    <div><Button type="submit" busy={action.busy} disabled={!point || !location.verified || !location.address.trim()}>Save corrected location</Button></div>
  </form>
}
