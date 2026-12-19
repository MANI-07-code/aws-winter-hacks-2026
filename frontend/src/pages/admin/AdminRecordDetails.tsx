import { LocationLink } from '../../components/LocationLink'
import { useCallback } from 'react'
import type { ReactNode } from 'react'
import { Link, Navigate, useLocation, useParams } from 'react-router-dom'
import { adminRecord } from '../../api/adminMonitoring'
import type { AdminRecords, RecordKind, ShelterRecord } from '../../api/adminMonitoring'
import { Card, Heading, Loading, Notice, Problem } from '../../components/ui'
import { useLoad } from '../../hooks/requests'
import { accommodations, label, plans, RecordLink, recordsPath, RelatedRecords, requests, timestamp, transferLabel, transfers } from './AdminRecordTables'

type DetailKind = Exclude<RecordKind, 'plans'>
const yesNo = (value: boolean) => value ? 'Yes' : 'No'
const coordinates = (lat: number | null, lng: number | null) => lat === null || lng === null ? 'Unavailable' : lat + ', ' + lng
const facilityRows = (row: ShelterRecord): [string, ReactNode][] => [
  ['Location', <LocationLink {...row} label={row.location} />], ['Coordinates', coordinates(row.latitude, row.longitude)],
  ['Drinking water', yesNo(row.hasWater)], ['Functional toilets', yesNo(row.hasToilets)],
  ['Wheelchair accessible', yesNo(row.wheelchairAccessible)],
]

function Facts({ title, entries }: { title: string; entries: [string, ReactNode][] }) {
  return <Card className="flow">
    <h2>{title}</h2>
    <dl className="form-columns admin-facts">
      {entries.map(([name, value]) => <div key={name}><dt className="hint">{name}</dt><dd>{value}</dd></div>)}
    </dl>
  </Card>
}

function Detail<K extends DetailKind>({ kind, id, heading, children }: {
  kind: K; id: string; heading: (value: AdminRecords[K]) => string; children: (value: AdminRecords[K]) => ReactNode
}) {
  const { state } = useLocation()
  const back = typeof state?.back === 'string' && state.back.startsWith('/admin/') ? state.back : recordsPath(kind)
  const load = useCallback((signal: AbortSignal) => adminRecord(kind, id, signal), [kind, id])
  const record = useLoad(load)
  return <>
    <Heading title={record.data ? heading(record.data) : 'Record details'}
      before={<Link to={back} className="text-link small">Back to records</Link>} />
    {record.loading && <Loading />}
    <Problem error={record.error} retry={record.reload} />
    {record.data && <div className="flow">{children(record.data)}</div>}
  </>
}

function ShelterHistory({ shelterId }: { shelterId: string }) {
  return <>
    <RelatedRecords spec={accommodations} title="Accommodation history" params={{ shelterId }} pageKey="accommodationPage" />
    <RelatedRecords spec={transfers} title="Incoming transfers" params={{ shelterId, direction: 'INCOMING' }} pageKey="incomingPage" />
    <RelatedRecords spec={transfers} title="Outgoing transfers" params={{ shelterId, direction: 'OUTGOING' }} pageKey="outgoingPage" />
  </>
}

export function AdminRecordDetailPage() {
  const { kind, id } = useParams()
  if (!id) return <Navigate to="/admin" replace />
  switch (kind) {
    case 'shelters':
      return <Detail kind="shelters" id={id} heading={row => row.name}>{row => <>
        <Facts title="Shelter details" entries={[
          ...facilityRows(row), ['Assigned coordinator', <RecordLink kind="users" id={row.coordinatorId}>{row.coordinatorName}</RecordLink>],
          ['Last updated', timestamp(row.updatedAt)],
        ]} />
        {row.beds === null ? <Notice>Inventory has not been initialized.</Notice> : <Facts title="Inventory" entries={[
          ['Physical beds', row.beds], ['Physical blankets', row.blankets],
          ['Backed reservations', row.reservedBeds], ['Pending commitments', row.pendingBeds],
          ['Beds awaiting approval', row.protectedBeds], ['Blankets awaiting accommodation approval', row.protectedBlankets],
          ['Surplus awaiting transfer approval', row.protectedSurplus],
          ['Outgoing blanket holds', row.outgoingHeld], ['Physically occupied beds', 'Not tracked'],
          ['Inventory last updated', timestamp(row.inventoryUpdatedAt)],
        ]} />}
        <ShelterHistory shelterId={row.id} />
      </>}</Detail>
    case 'users':
      return <Detail kind="users" id={id} heading={row => row.displayName}>{row => <>
        <Facts title="Account details" entries={[
          ['Role', label(row.role)], ['Email', row.email], ['Phone', row.phoneNumber ?? 'Not provided'],
          ['Registered', timestamp(row.createdAt)],
          ...(row.role === 'COORDINATOR' ? [[
            'Assigned shelter', row.shelterId
              ? <RecordLink kind="shelters" id={row.shelterId}>{row.shelterName}</RecordLink> : 'No shelter assigned',
          ] as [string, ReactNode]] : []),
        ]} />
        {row.role === 'OUTREACH_WORKER' && <RelatedRecords spec={requests} title="Assistance request history"
          params={{ workerId: row.id }} pageKey="requestPage" />}
        {row.role === 'COORDINATOR' && row.shelterId && <ShelterHistory shelterId={row.shelterId} />}
      </>}</Detail>
    case 'requests':
      return <Detail kind="requests" id={id} heading={row => row.location}>{row => <>
        <Facts title="Assistance request" entries={[
          ['Requester', <RecordLink kind="users" id={row.workerId}>{row.requesterName}</RecordLink>],
          ['Location', <LocationLink {...row} label={row.location} />], ['Coordinates', coordinates(row.latitude, row.longitude)],
          ['Total people', row.totalPeople], ['Elderly people', row.elderlyCount],
          ...(row.wheelchairUsers > 0 ? [['Wheelchair users', row.wheelchairUsers] as [string, ReactNode]] : []),
          ['Available vehicles', row.availableVehicles ?? 'Not provided'], ['Status', label(row.status)],
          ['Requested', timestamp(row.createdAt)],
        ]} />
        <RelatedRecords spec={plans} title="Allocation plan history" params={{ requestId: row.id }} pageKey="planPage" />
      </>}</Detail>
    case 'accommodations':
      return <Detail kind="accommodations" id={id} heading={row => 'Accommodation at ' + row.shelterName}>{row =>
        <Facts title="Accommodation details" entries={[
          ['Shelter', <RecordLink kind="shelters" id={row.shelterId}>{row.shelterName}</RecordLink>],
          ['Assistance request', <RecordLink kind="requests" id={row.requestId}>Request from {row.requesterName}</RecordLink>],
          ['Allocated people', row.people], ['Wheelchair users', row.wheelchairUsers], ['Plan status', label(row.planStatus)],
          ['Coordinator approval', row.approvedAt ? <>Approved · {timestamp(row.approvedAt)}</> : 'No approval recorded'],
          ['Resource-backed reservations', row.backedBeds], ['Pending accommodation', row.pendingBeds],
          ['Proposed', timestamp(row.createdAt)],
        ]} />}</Detail>
    case 'transfers':
      return <Detail kind="transfers" id={id} heading={row => row.donorName + ' → ' + row.recipientName}>{row =>
        <Facts title="Resource transfer details" entries={[
          ['Donor shelter', <RecordLink kind="shelters" id={row.donorId}>{row.donorName}</RecordLink>],
          ['Recipient shelter', <RecordLink kind="shelters" id={row.recipientId}>{row.recipientName}</RecordLink>],
          ['Blankets', row.blankets], ['Status', transferLabel(row)], ['Plan status', label(row.planStatus)],
          ['Donor approval', row.donorAcceptedAt ? timestamp(row.donorAcceptedAt) : 'No approval recorded'],
          ['Recipient approval', row.recipientAcceptedAt ? timestamp(row.recipientAcceptedAt) : 'No approval recorded'],
          ['Transport confirmed', yesNo(row.transportationConfirmed)],
          ['Dispatched', timestamp(row.dispatchedAt)], ['Delivered', timestamp(row.deliveredAt)],
          ['Last updated', timestamp(row.updatedAt)],
          ['Assistance request', <RecordLink kind="requests" id={row.requestId}>View assistance request</RecordLink>],
        ]} />}</Detail>
    default: return <Navigate to="/admin" replace />
  }
}
