import { ArrowRight, BedDouble, ClipboardList, MapPin, PackageOpen, Plus, Users } from 'lucide-react'
import { Link } from 'react-router-dom'
import { api } from '../../api/client'
import { Card, Empty, Heading, Loading, Notice, Problem, Status } from '../../components/ui'
import { useAuth } from '../../context/Auth'
import { useLoad } from '../../hooks/requests'
import type { AssistanceRequest, PlanDetails } from '../../types/api'
import { LocationLink } from '../../components/LocationLink'
import { dateLabel, numberLabel } from '../../utils/domain'

export const requestPath = (id: string) => '/outreach/requests/' + id
export const planPath = (id: string, planId: string) => requestPath(id) + '/plans/' + planId
export const latestPlan = (history: PlanDetails[]) => history.find(plan => plan.projection.status !== 'SUPERSEDED')

async function overview(signal: AbortSignal) {
  const requests = await api.requests(signal)
  const sorted = [...requests].sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt))
  const recent = sorted.slice(0, 5)
  const histories = await Promise.allSettled(recent.map(request => api.history(request.id, signal)))
  const byRequest = new Map(recent.map((request, i) => [request.id, histories[i]]))
  return { requests: sorted, recent, byRequest }
}
type Summary = Awaited<ReturnType<typeof overview>>

export function OutreachDashboard() {
  const { profile } = useAuth()
  const query = useLoad(overview)
  return <>
    <Heading title="Outreach dashboard" subtitle={'Welcome, ' + (profile?.displayName || 'outreach worker') + '.'} />
    <div className="flow">
      <section className="hero"><div><h2>Connect people with safe shelter</h2>
        <p>Record an outreach request, see how much shelter is available, and review whether moving blankets can help.</p></div>
        <Link to="/outreach/new" className="button secondary"><Plus size={17} aria-hidden />Create assistance request</Link></section>
      {query.loading && <Loading />}<Problem error={query.error} retry={query.reload} />
      {query.data && <>
        <div className="stats">
          <Stat label="My assistance requests" value={query.data.requests.length} icon={ClipboardList} />
          <Stat label="People across my requests" value={query.data.requests.reduce((sum, record) => sum + record.totalPeople, 0)} icon={Users} />
          <Stat label="Recent requests with a plan" value={[...query.data.byRequest.values()].filter(result =>
            result.status === 'fulfilled' && latestPlan(result.value)).length} icon={BedDouble} />
        </div>
        <Card><div className="section-heading"><h2>Recent requests</h2><Link to="/outreach/requests" className="text-link small">View all requests</Link></div>
          <RequestTable requests={query.data.recent} histories={query.data.byRequest} /></Card>
      </>}
    </div>
  </>
}

export function Stat({ label, value, icon: Icon }: { label: string; value: number | string; icon: typeof Users }) {
  return <Card className="stat"><div><span className="tile-icon"><Icon size={20} aria-hidden /></span>
    <strong>{typeof value === 'number' ? numberLabel(value) : value}</strong></div><p>{label}</p></Card>
}

export function RequestsPage() {
  const query = useLoad(overview)
  return <>
    <Heading title="My assistance requests" subtitle="Open a request to view its details, make a location correction, or review plans."
      action={<Link to="/outreach/new" className="button primary"><Plus size={17} aria-hidden />New assistance request</Link>} />
    <Problem error={query.error} retry={query.reload} />{query.loading && <Loading />}
    {query.data && <Card><RequestTable requests={query.data.requests} histories={query.data.byRequest} /></Card>}
  </>
}

function RequestTable({ requests, histories }: { requests: AssistanceRequest[]; histories: Summary['byRequest'] }) {
  if (!requests.length) return <Empty title="No assistance requests yet" detail="Create a request when you have a verified report of people needing shelter."
    action={<Link to="/outreach/new" className="button primary"><Plus size={16} aria-hidden />Create assistance request</Link>} />
  return <div className="table-wrap" role="region" aria-label="Assistance requests table" tabIndex={0}><table>
    <thead><tr><th>Location</th><th>People</th><th>Plan status</th><th>Projected coverage</th><th><span className="sr-only">Action</span></th></tr></thead>
    <tbody>{requests.map(request => {
      const history = histories.get(request.id)
      const latest = history?.status === 'fulfilled' ? latestPlan(history.value) : null
      return <tr key={request.id}><td><Link className="text-link" to={requestPath(request.id)}>{request.location}</Link>
        <div className="hint">{dateLabel(request.createdAt)}</div></td><td>{numberLabel(request.totalPeople)}</td>
        <td>{latest ? <Status status={latest.projection.status} /> : <span className="hint">{history?.status === 'fulfilled'
          ? 'Awaiting recommendation' : history?.status === 'rejected' ? 'Status unavailable' : 'Open for status'}</span>}</td>
        <td>{latest ? numberLabel(latest.projection.accommodationCoveragePercent) + '%' : '—'}</td>
        <td><Link className="button quiet" to={requestPath(request.id)} aria-label={'Open request for ' + request.location}><ArrowRight aria-hidden size={18} /></Link></td></tr>
    })}</tbody>
  </table></div>
}

export function ShelterOptions() {
  const query = useLoad(api.shelters)
  return <>
    <Heading title="Shelter options" subtitle="Current availability at shelters meeting the backend’s water and toilet requirements." />
    <div className="flow"><Problem error={query.error} retry={query.reload} />{query.loading && <Loading />}
      {query.data?.length === 0 && <Card><Empty title="No eligible shelters available" detail="Check again as participating shelters update their facilities and inventory." /></Card>}
      {query.data && query.data.length > 0 && <><Notice>Availability is a snapshot. Accommodation is secured through the approval and delivery workflow.</Notice>
        <div className="tiles">{query.data.map(shelter => <Card key={shelter.shelterId}>
          <div className="section-heading"><span className="tile-icon"><BedDouble size={20} aria-hidden /></span>
            <span className={'badge ' + (shelter.wheelchairAccessible ? 'success' : 'neutral')}>
              {shelter.wheelchairAccessible ? 'Wheelchair accessible' : 'Wheelchair access unavailable'}</span></div>
          <h2>{shelter.name}</h2><p className="hint flex gap-1 items-start my-2"><MapPin size={15} aria-hidden className="shrink-0" /><LocationLink {...shelter} label={shelter.location} /></p>
          <dl className="form-columns mt-4"><div><dt className="hint">Available beds</dt><dd className="text-xl font-bold">{shelter.availableBeds}</dd></div>
            <div><dt className="hint">Available blankets</dt><dd className="text-xl font-bold">{shelter.availableBlankets}</dd></div>
            <div><dt className="hint">Usable capacity</dt><dd className="text-xl font-bold">{shelter.usableCapacity}</dd></div></dl>
          {shelter.availableBeds > shelter.availableBlankets && <p className="small mt-3 text-pending">
            <PackageOpen size={15} aria-hidden className="inline mr-1" />Blankets are below available beds by {shelter.availableBeds - shelter.availableBlankets}.</p>}
        </Card>)}</div></>}
    </div>
  </>
}
