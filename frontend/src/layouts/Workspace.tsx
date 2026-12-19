import { useEffect, useState } from 'react'
import type { Dispatch, SetStateAction } from 'react'
import { Link, NavLink, Outlet, useLocation, useOutletContext } from 'react-router-dom'
import { BedDouble, ClipboardList, HeartHandshake, LayoutDashboard, LogOut, MapPin, Menu, PackageOpen, Plus, ShieldCheck, Truck, X } from 'lucide-react'
import { useAuth } from '../context/Auth'
import type { Projection } from '../types/api'
import { Button } from '../components/ui'

const outreachNav = [
  { to: '/outreach', title: 'Dashboard', icon: LayoutDashboard },
  { to: '/outreach/shelters', title: 'Shelter options', icon: MapPin },
  { to: '/outreach/requests', title: 'My assistance requests', icon: ClipboardList },
  { to: '/outreach/new', title: 'New assistance request', icon: Plus },
]
const coordinatorNav = [
  { to: '/coordinator', title: 'Dashboard', icon: LayoutDashboard },
  { to: '/coordinator/shelter', title: 'My shelter', icon: BedDouble },
  { to: '/coordinator/inventory', title: 'Inventory', icon: PackageOpen },
  { to: '/coordinator/allocations', title: 'Allocation requests', icon: ClipboardList },
  { to: '/coordinator/transfers', title: 'Resource transfers', icon: Truck },
]
const adminNav = [
  { to: '/admin', title: 'Dashboard', icon: LayoutDashboard },
  { to: '/admin/register-user', title: 'Register user', icon: Plus },
  { to: '/admin/register-shelter', title: 'Register shelter', icon: BedDouble },
  { to: '/admin/records/users', title: 'Registered users', icon: ShieldCheck },
  { to: '/admin/records/shelters', title: 'Registered shelters', icon: MapPin },
  { to: '/admin/records/requests', title: 'Assistance request history', icon: ClipboardList },
  { to: '/admin/records/accommodations', title: 'Accommodation history', icon: PackageOpen },
  { to: '/admin/records/transfers', title: 'Resource transfer history', icon: Truck },
]
type WorkspaceState = { freshProjection: Projection | null; setFreshProjection: Dispatch<SetStateAction<Projection | null>> }
export const useWorkspace = () => useOutletContext<WorkspaceState>()

export function Brand() {
  return <span className="brand"><span className="brand-icon"><HeartHandshake size={22} aria-hidden /></span><span>ShelterTrust</span></span>
}

export function Workspace() {
  const { profile, signOut } = useAuth()
  const [mobileOpen, setMobileOpen] = useState(false)
  const [freshProjection, setFreshProjection] = useState<Projection | null>(null)
  const { pathname } = useLocation()
  useEffect(() => {
    if (freshProjection && !pathname.endsWith('/plans/' + freshProjection.allocationPlanId)) setFreshProjection(null)
  }, [pathname, freshProjection])
  if (!profile) return null
  const role = { ADMIN: 'Administrator', COORDINATOR: 'Shelter coordinator', OUTREACH_WORKER: 'Outreach worker' }[profile.role]
  const nav = { ADMIN: adminNav, COORDINATOR: coordinatorNav, OUTREACH_WORKER: outreachNav }[profile.role]
  const section = [...nav].reverse().find(item => pathname === item.to || pathname.startsWith(item.to + '/'))?.title || 'Workspace'
  const initials = profile.displayName.trim().split(/\s+/).slice(0, 2).map(name => name.charAt(0)).join('').toUpperCase()

  return <div className="workspace">
    <a className="skip-link" href="#main-content">Skip to content</a>
    <aside id="workspace-navigation" className={'sidebar ' + (mobileOpen ? 'open' : '')}>
      <div className="sidebar-brand"><Brand /></div>
      <nav aria-label="Workspace">
        {nav.map(({ to, title, icon: Icon }, index) => <NavLink key={to} to={to} end={index === 0}
          onClick={() => setMobileOpen(false)} className={({ isActive }) => 'nav-link' + (isActive ? ' active' : '')}>
          <Icon aria-hidden size={19} /><span>{title}</span></NavLink>)}
      </nav>
      <div className="sidebar-bottom"><span className="role-line"><ShieldCheck size={17} aria-hidden />{role}</span></div>
    </aside>
    <div className="workspace-body">
      <header className="topbar">
        <div className="topbar-left"><div className="mobile-brand"><Brand /></div>
          <Button className="mobile-toggle" variant="quiet" aria-expanded={mobileOpen} aria-controls="workspace-navigation"
            aria-label={mobileOpen ? 'Close menu' : 'Open menu'} onClick={() => setMobileOpen(open => !open)}>
            {mobileOpen ? <X size={22} aria-hidden /> : <Menu size={22} aria-hidden />}</Button>
          <span className="desktop-section">{section}</span></div>
        <details className="profile-dropdown" key={pathname} onKeyDown={event => {
          if (event.key === 'Escape') {
            event.currentTarget.open = false
            event.currentTarget.querySelector('summary')?.focus()
          }
        }}>
          <summary className="topbar-profile"><span className="avatar" aria-hidden>{initials}</span>
            <span className="profile-name">{profile.displayName}<small>{role}</small></span>
            <span className="sr-only">Account profile</span></summary>
          <div className="profile-panel">
            <strong>{profile.displayName}</strong><span>{profile.email}</span><small>{role}</small>
            <Link className="button quiet" to="/change-password">Change password</Link>
            <Button variant="quiet" onClick={signOut}><LogOut size={18} aria-hidden />Sign out</Button>
          </div>
        </details>
      </header>
      <main id="main-content" className="content"><Outlet context={{ freshProjection, setFreshProjection }} /></main>
    </div>
  </div>
}
