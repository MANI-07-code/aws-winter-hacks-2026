import { useCallback } from 'react'
import { ArrowLeft, BedDouble, CheckCircle2, CircleAlert, Clock3, PackageOpen, RefreshCw, Users } from 'lucide-react'
import { Link, useParams } from 'react-router-dom'
import { Bar, BarChart, Cell, ResponsiveContainer, XAxis, YAxis } from 'recharts'
import { api } from '../../api/client'
import { Button, Card, Empty, Heading, Loading, Notice, Problem, Status } from '../../components/ui'
import { Approvals, Lifecycle, TransferRoute } from '../../components/TransferView'
import { useLoad } from '../../hooks/requests'
import { useWorkspace } from '../../layouts/Workspace'
import type { PlanDetails, Projection } from '../../types/api'
import { coverage, dateLabel, distanceLabel, numberLabel } from '../../utils/domain'
import { requestPath, Stat } from './Overview'

export function PlanPage() {
  const { id, planId } = useParams()
  const query = useLoad(useCallback(signal => api.plan(planId!, signal), [planId]))
  const { freshProjection } = useWorkspace()
  const data = query.data
  const fresh = freshProjection?.allocationPlanId === planId ? freshProjection : null
  return <>
    <Heading title="Allocation recommendation" subtitle="Review projected capacity, resource commitments, and the steps needed to secure accommodation."
      before={<Link className="text-link small inline-flex items-center gap-1 mb-3" to={requestPath(id!)}><ArrowLeft size={15} aria-hidden /> Assistance request</Link>}
      action={<Button variant="secondary" onClick={query.reload} disabled={query.loading}><RefreshCw size={16} aria-hidden />Refresh plan</Button>} />
    <Problem error={query.error} retry={query.reload} />{query.loading && <Loading />}
    {data && <PlanContent detail={data} transient={fresh} />}
  </>
}

export function PlanContent({ detail, transient }: { detail: PlanDetails; transient?: Projection | null }) {
  const { projection, workflow: workflow } = detail
  const name = (id: string) => projection.allocations.find(item => item.shelterId === id)?.shelterName ?? id
  const status = workflow.status
  return <div className="flow">
    <section className="hero"><div><h2>{numberLabel(projection.projectedAccommodatedPeople)} of {numberLabel(projection.totalPeople)} people projected</h2>
      <p>{projection.additionalAccommodatedPeople > 0
        ? numberLabel(projection.additionalAccommodatedPeople) + ' additional people could be accommodated through resource redistribution.'
        : 'This recommendation shows the shelter capacity available for the request.'}</p></div>
      <Status status={status} />
    </section>
    {status === 'PROPOSED' && !detail.routingInputsCurrent && <Notice tone="warning">
      Locations changed or this proposal uses older routing inputs. Regenerate it from the assistance request before approvals can continue.
    </Notice>}
    {detail.proposalDemandEstimated && <Notice tone="warning">This historical plan uses an estimated proposal-time demand.</Notice>}
    {detail.currentTotalPeople !== projection.totalPeople && <Notice>
      Current request demand is {detail.currentTotalPeople}. This plan’s coverage uses the proposal-time demand of {projection.totalPeople}.
    </Notice>}
    <div className="split">
      <CoverageCard projection={projection} />
      <Card><div className="section-heading"><h2>Accommodation commitments</h2><Status status={status} /></div>
        <dl className="flow">
          <div className="flex items-center justify-between gap-2"><dt className="flex items-center gap-2"><CheckCircle2 size={18} className="text-secured" aria-hidden />Resource-backed</dt>
            <dd className="text-2xl font-bold text-secured">{detail.physicallyBackedAccommodation}</dd></div>
          <div className="flex items-center justify-between gap-2"><dt className="flex items-center gap-2"><Clock3 size={18} className="text-pending" aria-hidden />Pending accommodation</dt>
            <dd className="text-2xl font-bold text-pending">{detail.pendingAccommodation}</dd></div>
        </dl>
        <hr className="my-4" />
        <p className="hint">{status === 'CONFIRMED'
          ? 'All commitments in this plan are resource-backed. Shelter arrivals are not tracked.'
          : status === 'APPROVED' ? 'Pending places become resource-backed when the receiving shelter confirms delivery.'
            : status === 'SUPERSEDED' ? 'This historical proposal has been replaced.' : workflow.capacityProtected
              ? 'Capacity is protected. Only approved placements count toward accommodation. Transfers can proceed independently.'
              : 'Accommodation and transfer approvals are independent. The first commitment protects capacity for this plan.'}</p>
        {workflow.confirmedAt && <p className="hint mt-2">Confirmed {dateLabel(workflow.confirmedAt)}</p>}
        {workflow.pendingApprovals.length > 0 && <div className="mt-4">
          <h3>Awaiting approval</h3><ul className="hint mt-2 list-disc pl-5">{workflow.pendingApprovals.map(entry =>
            <li key={entry.kind + entry.itemId}>{entry.kind === 'ALLOCATION' ? 'Allocation' : entry.kind === 'INCOMING_TRANSFER' ? 'Incoming transfer' : 'Outgoing transfer'} at {name(entry.shelterId)}</li>)}</ul>
        </div>}
      </Card>
    </div>
    <div className="stats">
      <Stat label="People requiring shelter" value={projection.totalPeople} icon={Users} />
      <Stat label="Additional people projected" value={projection.additionalAccommodatedPeople} icon={BedDouble} />
      <Stat label="People still needing shelter" value={projection.unmetDemand} icon={CircleAlert} />
    </div>
    <Card><div className="section-heading"><h2>Per-shelter allocation</h2>
      <span className="badge neutral">{projection.distanceSource === 'SIMULATED' ? 'Simulated distances' : 'AWS road distances'}</span></div>
      {!projection.allocations.length ? <Empty title="No allocations recommended" detail="The current request and shelter availability did not produce an allocation." />
        : <div className="table-wrap allocation-table"><table role="table"><thead role="rowgroup"><tr role="row"><th scope="col">Shelter</th><th scope="col">People</th><th scope="col">Wheelchair users</th><th scope="col">Distance</th><th scope="col">Approval</th><th scope="col">Resource-backed</th><th scope="col">Pending</th></tr></thead>
          <tbody role="rowgroup">{projection.allocations.map(row => {
            const actual = workflow.allocations.find(item => item.shelterId === row.shelterId)
            const route = transient?.allocations.find(item => item.shelterId === row.shelterId)?.distanceKm ?? row.distanceKm
            return <tr role="row" key={row.shelterId}>
              <td role="cell" className="font-semibold">{row.shelterName}</td>
              {([
                ['People', row.people], ['Wheelchair users', row.wheelchairUsers], ['Distance', distanceLabel(route)],
                ['Approval', actual?.acceptedAt ? 'Accepted' : 'Awaiting approval'], ['Resource-backed', actual?.reservedBeds ?? '—'], ['Pending', actual?.pendingBeds ?? '—'],
              ] as const).map(([label, value]) => <td role="cell" key={label}>
                <span aria-hidden className="mobile-cell-label">{label}</span><span>{value}</span>
              </td>)}
            </tr>
          })}</tbody></table></div>}
      <p className="hint mt-3">Wheelchair users still needing accessible accommodation: {projection.unmetWheelchairRequirements}</p>
      {projection.distanceAttributionUrl && <a className="text-link small" target="_blank" rel="noreferrer"
        href={projection.distanceAttributionUrl}>Amazon Location attribution</a>}
    </Card>
    <Card><div className="section-heading"><h2>Recommended resource redistribution</h2><PackageOpen aria-hidden size={21} className="icon-muted" /></div>
      {!projection.transfers.length ? <Empty title="No blankets need to move in this plan" detail="This recommendation has no resource transfers." />
        : <div className="flow">{projection.transfers.map(route => {
          const actual = workflow.transfers.find(entry => entry.donorId === route.donorId && entry.recipientId === route.recipientId)
          const progress = actual?.status ?? route.status
          return <section className="border border-line rounded-xl p-3" key={route.donorId + route.recipientId}>
            <Status status={progress} /><TransferRoute donor={route.donorName} recipient={route.recipientName} blankets={route.blankets} />
            <Lifecycle status={progress} />{actual && <Approvals transfer={actual} />}
          </section>
        })}</div>}
    </Card>
  </div>
}

export function CoverageCard({ projection }: { projection: Projection }) {
  const metrics = coverage(projection)
  const rows = [{ name: 'Baseline', people: projection.baselinePeople }, { name: 'Projected', people: projection.projectedAccommodatedPeople }]
  return <Card>
    <div className="section-heading"><h2>Accommodation before and after redistribution</h2></div>
    <dl className="form-columns">
      <div><dt className="hint">Baseline coverage</dt><dd className="text-3xl font-bold">{numberLabel(metrics.baseline)}%</dd>
        <p className="hint">{projection.baselinePeople} people with existing resources</p></div>
      <div><dt className="hint">Projected coverage</dt><dd className="text-3xl font-bold text-teal">{numberLabel(metrics.projected)}%</dd>
        <p className="hint">{projection.projectedAccommodatedPeople} people after redistribution</p></div>
    </dl>
    <div aria-hidden className="chart-frame mt-3">
      <ResponsiveContainer width="100%" height={86} initialDimension={{ width: 320, height: 86 }}>
        <BarChart layout="vertical" data={rows} margin={{ left: 0, right: 4 }}>
          <XAxis type="number" domain={[0, Math.max(1, projection.totalPeople, ...rows.map(row => row.people))]} hide />
          <YAxis type="category" dataKey="name" tick={{ fontSize: 12, fill: '#526174' }} width={72} axisLine={false} tickLine={false} />
          <Bar dataKey="people" radius={[0, 5, 5, 0]} barSize={15} isAnimationActive={false} background={{ fill: '#E2E8F0', radius: 5 }}>
            <Cell fill="#86A789" /><Cell fill="#0F766E" />
          </Bar>
        </BarChart>
      </ResponsiveContainer>
    </div>
    <p className="hint"><strong className="text-teal">{numberLabel(metrics.difference)} percentage points</strong> coverage gain
      {metrics.improvement === null ? ' · Relative improvement unavailable at zero baseline'
        : ' · ' + numberLabel(metrics.improvement) + '% relative improvement'}</p>
  </Card>
}
