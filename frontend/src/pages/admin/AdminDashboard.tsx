import { BedDouble, ClipboardList, Home, Truck, UserRound, UsersRound } from 'lucide-react'
import { Link } from 'react-router-dom'
import { adminSummary } from '../../api/adminMonitoring'
import { useAuth } from '../../context/Auth'
import { Heading, Loading, Problem } from '../../components/ui'
import { useLoad } from '../../hooks/requests'

const cards = [
  { key: 'registeredShelters', label: 'Registered shelters', path: 'shelters', icon: Home },
  { key: 'outreachWorkers', label: 'Registered outreach workers', path: 'users?role=OUTREACH_WORKER', icon: UsersRound },
  { key: 'coordinators', label: 'Registered coordinators', path: 'users?role=COORDINATOR', icon: UserRound },
  { key: 'assistanceRequests', label: 'Assistance requests', path: 'requests', icon: ClipboardList },
  { key: 'occupiedBeds', label: 'Occupied beds', path: 'occupancy', icon: BedDouble },
  { key: 'totalTransfers', label: 'Total resource transfers', path: 'transfers', icon: Truck },
  { key: 'completedTransfers', label: 'Completed resource transfers', path: 'transfers?status=DELIVERED', icon: Truck },
  { key: 'activeTransfers', label: 'Active resource transfers', path: 'transfers?status=ACTIVE', icon: Truck },
] as const

export function AdminDashboard() {
  const { profile } = useAuth()
  const summary = useLoad(adminSummary)
  const data = summary.data
  return <>
    <Heading title="Admin dashboard" subtitle={profile ? 'Welcome, ' + profile.displayName + '.' : undefined} />
    {summary.loading && <Loading />}
    <Problem error={summary.error} retry={summary.reload} />
    {data && <section className="stats" aria-label="Dashboard statistics">
      {cards.map(({ key, label, path, icon: Icon }) =>
        <Link key={key} className="card stat admin-stat" to={'/admin/records/' + path} aria-label={label}>
          <div><span className="tile-icon"><Icon size={20} aria-hidden /></span>
            <strong>{data[key]?.toLocaleString() ?? 'Not tracked'}</strong></div>
          <p>{label}</p>
          {key === 'occupiedBeds' && <small className="hint">{data.reservedBeds.toLocaleString()} backed reservations · {data.pendingBeds.toLocaleString()} pending</small>}
        </Link>)}
    </section>}
  </>
}
