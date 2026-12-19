import { Fragment, useCallback } from 'react'
import type { ReactNode } from 'react'
import { Link, Navigate, useLocation, useParams, useSearchParams } from 'react-router-dom'
import { adminRecords, adminSummary } from '../../api/adminMonitoring'
import type { AdminRecords, RecordKind, TransferRecord } from '../../api/adminMonitoring'
import { Button, Card, Empty, Field, Heading, Loading, Notice, Problem } from '../../components/ui'
import { useLoad } from '../../hooks/requests'

const base = '/admin/records/'
export const recordsPath = (kind: RecordKind | 'occupancy', query?: Record<string, string>) =>
  base + kind + (query ? '?' + new URLSearchParams(query) : '')

const utc = new Intl.DateTimeFormat(undefined, {
  year: 'numeric', month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit', second: '2-digit',
  timeZone: 'UTC', timeZoneName: 'short', hourCycle: 'h23',
})
export const timestamp = (value: string | null) => value ? <time dateTime={value}>{utc.format(new Date(value))}</time> : 'Unavailable'
export const label = (value: string) => value.toLowerCase().split('_').map((word, index) =>
  index === 0 ? word.charAt(0).toUpperCase() + word.slice(1) : word).join(' ')
export const transferLabel = (row: TransferRecord) => label(
  row.planStatus === 'SUPERSEDED' && row.status === 'PROPOSED' ? 'SUPERSEDED' : row.status,
)

export function RecordLink({ kind, id, children }: { kind: Exclude<RecordKind, 'plans'>; id: string; children: ReactNode }) {
  const { pathname, search } = useLocation()
  return <Link className="text-link" to={recordsPath(kind) + '/' + id} state={{ back: pathname + search }}>{children}</Link>
}

type Column<T> = { label: string; cell: (row: T) => ReactNode }
type Filter = { key: 'role' | 'status' | 'direction'; name: string; values: string[]; all: string }
interface TableSpec<K extends RecordKind> {
  kind: K
  title: string
  columns: Column<AdminRecords[K]>[]
  filters?: Filter[]
  searchable?: boolean
}

export const users: TableSpec<'users'> = {
  kind: 'users', title: 'Registered users', searchable: true,
  filters: [{ key: 'role', name: 'Role', values: ['OUTREACH_WORKER', 'COORDINATOR', 'ADMIN'], all: 'All roles' }],
  columns: [
    { label: 'Name', cell: row => <RecordLink kind="users" id={row.id}>{row.displayName}</RecordLink> },
    { label: 'Email', cell: row => row.email }, { label: 'Role', cell: row => label(row.role) },
    { label: 'Registered', cell: row => timestamp(row.createdAt) },
  ],
}
export const shelters: TableSpec<'shelters'> = {
  kind: 'shelters', title: 'Registered shelters', searchable: true,
  columns: [
    { label: 'Shelter', cell: row => <RecordLink kind="shelters" id={row.id}>{row.name}</RecordLink> },
    { label: 'Location', cell: row => row.location },
    { label: 'Coordinator', cell: row => <RecordLink kind="users" id={row.coordinatorId}>{row.coordinatorName}</RecordLink> },
    { label: 'Facilities', cell: row => <>
      <div>{row.hasWater ? 'Water available' : 'No water'}</div>
      <div>{row.hasToilets ? 'Functional toilets' : 'No functional toilets'}</div>
      <div>{row.wheelchairAccessible ? 'Wheelchair accessible' : 'No wheelchair access'}</div>
    </> },
    { label: 'Inventory', cell: row => row.beds === null ? 'Not initialized' : 'Initialized' },
  ],
}
export const requests: TableSpec<'requests'> = {
  kind: 'requests', title: 'Assistance request history',
  filters: [{ key: 'status', name: 'Status', values: ['AWAITING_PLAN', 'PROPOSED', 'APPROVED', 'CONFIRMED'], all: 'All statuses' }],
  columns: [
    { label: 'Location', cell: row => <RecordLink kind="requests" id={row.id}>{row.location}</RecordLink> },
    { label: 'Requester', cell: row => <RecordLink kind="users" id={row.workerId}>{row.requesterName}</RecordLink> },
    { label: 'People', cell: row => row.totalPeople }, { label: 'Status', cell: row => label(row.status) },
    { label: 'Requested', cell: row => timestamp(row.createdAt) },
  ],
}
export const plans: TableSpec<'plans'> = {
  kind: 'plans', title: 'Allocation plan history',
  columns: [
    { label: 'Created', cell: row => timestamp(row.createdAt) },
    { label: 'Status', cell: row => label(row.status) },
    { label: 'Baseline / demand', cell: row => <>{row.baselinePeople} / {row.proposalTotalPeople}
      {row.proposalDemandEstimated && <span className="hint"> · demand estimated</span>}</> },
    { label: 'Confirmed', cell: row => timestamp(row.confirmedAt) },
    { label: 'Records', cell: row => <div>
      <Link className="text-link" to={recordsPath('accommodations', { planId: row.id })}>Accommodation</Link>
      {' · '}<Link className="text-link" to={recordsPath('transfers', { planId: row.id })}>Transfers</Link>
    </div> },
  ],
}
export const accommodations: TableSpec<'accommodations'> = {
  kind: 'accommodations', title: 'Accommodation history',
  filters: [{ key: 'status', name: 'Plan status', values: ['PROPOSED', 'APPROVED', 'CONFIRMED', 'SUPERSEDED'], all: 'All statuses' }],
  columns: [
    { label: 'Accommodation', cell: row => <RecordLink kind="accommodations" id={row.id}>{row.shelterName}</RecordLink> },
    { label: 'Requester', cell: row => row.requesterName },
    { label: 'People', cell: row => row.people }, { label: 'Plan status', cell: row => label(row.planStatus) },
    { label: 'Backed / pending', cell: row => row.backedBeds + ' / ' + row.pendingBeds },
    { label: 'Proposed', cell: row => timestamp(row.createdAt) },
  ],
}
export const transfers: TableSpec<'transfers'> = {
  kind: 'transfers', title: 'Resource transfer history',
  filters: [
    { key: 'status', name: 'Status', values: ['ACTIVE', 'PROPOSED', 'INITIATED', 'IN_TRANSIT', 'DELIVERED', 'REJECTED', 'SUPERSEDED'], all: 'All statuses' },
  ],
  columns: [
    { label: 'Transfer', cell: row => <RecordLink kind="transfers" id={row.id}>{row.donorName} → {row.recipientName}</RecordLink> },
    { label: 'Blankets', cell: row => row.blankets }, { label: 'Status', cell: transferLabel },
    { label: 'Last updated', cell: row => timestamp(row.updatedAt) },
  ],
}
const occupancy: TableSpec<'shelters'> = {
  kind: 'shelters', title: 'Bed occupancy', searchable: true,
  columns: [
    { label: 'Shelter', cell: row => <RecordLink kind="shelters" id={row.id}>{row.name}</RecordLink> },
    { label: 'Physical beds', cell: row => row.beds ?? 'Not initialized' },
    { label: 'Occupied', cell: () => 'Not tracked' },
    { label: 'Backed reservations', cell: row => row.reservedBeds ?? 'Unavailable' },
    { label: 'Pending commitments', cell: row => row.pendingBeds ?? 'Unavailable' },
  ],
}

function RecordsTable<K extends RecordKind>({ spec, params, title, pageKey = 'page' }: { spec: TableSpec<K>; params: URLSearchParams; title: string; pageKey?: string }) {
  const query = params.toString()
  const load = useCallback((signal: AbortSignal) => adminRecords(spec.kind, new URLSearchParams(query), signal), [spec.kind, query])
  const page = useLoad(load)
  const [pathParams, setParams] = useSearchParams()
  const current = page.data?.page ?? 0
  function go(index: number) {
    const next = new URLSearchParams(pathParams)
    if (index > 0) next.set(pageKey, String(index))
    else next.delete(pageKey)
    setParams(next)
  }
  return <Card className="flow">
    {page.loading && <Loading />}
    <Problem error={page.error} retry={page.reload} />
    {page.data && (page.data.records.length === 0 ? <Empty title="No records found" detail="There are no records for this selection." />
      : <div className="table-wrap"><table aria-label={title}>
        <thead><tr>{spec.columns.map(column => <th scope="col" key={column.label}>{column.label}</th>)}</tr></thead>
        <tbody>{page.data.records.map(row => <tr key={row.id}>
          {spec.columns.map(column => <td key={column.label}>{column.cell(row)}</td>)}</tr>)}</tbody>
      </table></div>)}
    {page.data && (current > 0 || page.data.hasNext) && <div className="action-row">
      <Button variant="secondary" disabled={current === 0} onClick={() => go(current - 1)}>Previous page</Button>
      <span className="hint">Page {current + 1}</span>
      <Button variant="secondary" disabled={!page.data.hasNext || current >= 1000} onClick={() => go(current + 1)}>Next page</Button>
    </div>}
  </Card>
}

export function RelatedRecords<K extends RecordKind>({ spec, title, params, pageKey }: {
  spec: TableSpec<K>; title: string; params: Record<string, string>; pageKey: string
}) {
  const [urlParams] = useSearchParams()
  const requested = new URLSearchParams(params)
  const page = urlParams.get(pageKey)
  if (page) requested.set('page', page)
  return <section className="flow">
    <div className="section-heading"><h2>{title}</h2><Link className="text-link" to={recordsPath(spec.kind, params)}>View all</Link></div>
    <RecordsTable spec={spec} params={requested} title={title} pageKey={pageKey} />
  </section>
}

function RecordsPage<K extends RecordKind>({ spec, heading }: { spec: TableSpec<K>; heading?: string }) {
  const [params, setParams] = useSearchParams()
  const selectedRole = params.get('role')
  const title = heading ?? (spec.kind === 'users' && selectedRole === 'COORDINATOR' ? 'Registered coordinators'
    : spec.kind === 'users' && selectedRole === 'OUTREACH_WORKER' ? 'Registered outreach workers' : spec.title)
  function filter(key: string, value: string) {
    const next = new URLSearchParams(params)
    if (value) next.set(key, value)
    else next.delete(key)
    next.delete('page')
    setParams(next, { replace: key === 'q' })
  }
  const filters = spec.kind === 'transfers' && params.has('shelterId')
    ? [...(spec.filters ?? []), { key: 'direction' as const, name: 'Direction', values: ['INCOMING', 'OUTGOING'], all: 'Both directions' }]
    : spec.filters ?? []
  const scoped = ['workerId', 'shelterId', 'planId'].some(key => params.has(key))

  return <>
    <Heading title={title} before={<Link className="text-link small" to="/admin">Back to dashboard</Link>} />
    <div className="flow">
      {spec.title === occupancy.title && <OccupancyNotice />}
      {(spec.searchable || filters.length > 0 || scoped) && <Card className="form-columns">
        {spec.searchable && <Field label={spec.kind === 'users' ? 'Search users' : 'Search shelters'}>{id => <input
          id={id} type="search" maxLength={120} value={params.get('q') ?? ''} onChange={e => filter('q', e.target.value)} />}</Field>}
        {filters.map(item => <Field key={item.key} label={item.name}>{id => <select id={id} value={params.get(item.key) ?? ''}
          onChange={event => filter(item.key, event.target.value)}>
          <option value="">{item.all}</option>
          {item.values.map(value => <option key={value} value={value}>{label(value)}</option>)}
        </select>}</Field>)}
        {scoped && <Link className="text-link" to={recordsPath(spec.kind)}>Clear record scope</Link>}
      </Card>}
      <RecordsTable spec={spec} params={params} title={title} />
    </div>
  </>
}

function OccupancyNotice() {
  const summary = useLoad(adminSummary)
  return <Fragment>
    <Notice>Physical occupancy is not tracked. Backed reservations and pending commitments do not record arrivals.</Notice>
    {summary.data && <p>{summary.data.reservedBeds.toLocaleString()} backed reservations · {summary.data.pendingBeds.toLocaleString()} pending commitments</p>}
    <Problem error={summary.error} retry={summary.reload} />
  </Fragment>
}

export function AdminRecordListPage() {
  const { kind } = useParams()
  const [params] = useSearchParams()
  switch (kind) {
    case 'users': return <RecordsPage spec={users} />
    case 'shelters': return <RecordsPage spec={shelters} />
    case 'occupancy': return <RecordsPage spec={occupancy} heading="Bed occupancy" />
    case 'requests': return <RecordsPage spec={requests} />
    case 'plans': return params.has('requestId') ? <RecordsPage spec={plans} /> : <Navigate to={recordsPath('requests')} replace />
    case 'accommodations': return <RecordsPage spec={accommodations} />
    case 'transfers': return <RecordsPage spec={transfers} />
    default: return <Navigate to="/admin" replace />
  }
}
