import { lazy, Suspense } from 'react'
import { Link, Navigate, Outlet, Route, Routes } from 'react-router-dom'
import { useAuth, sessionPath } from './context/Auth'
import type { Role } from './types/api'
import { Workspace } from './layouts/Workspace'
import { Empty, Loading } from './components/ui'
import { LoginPage } from './pages/auth/Login'
import { ChangePasswordPage } from './pages/auth/ChangePassword'
import { AdminUsersPage } from './pages/admin/AdminUsers'
import { AdminSheltersPage } from './pages/admin/AdminShelters'
import { AdminDashboard } from './pages/admin/AdminDashboard'
import { AdminRecordListPage } from './pages/admin/AdminRecordTables'
import { AdminRecordDetailPage } from './pages/admin/AdminRecordDetails'
import { OutreachDashboard, RequestsPage, ShelterOptions } from './pages/outreach/Overview'
import { NewRequest } from './pages/outreach/NewRequest'
import { RequestDetail } from './pages/outreach/RequestDetail'

import { AllocationsPage, CoordinatorDashboard, InventoryPage, ShelterPage, TransfersPage } from './pages/coordinator/Coordinator'

const PlanPage = lazy(() => import('./pages/outreach/Plan').then(module => ({ default: module.PlanPage })))

export function RequireRole({ role }: { role: Role }) {
  const { profile } = useAuth()
  if (!profile) return <Navigate to="/login" replace />
  if (profile.passwordChangeRequired || profile.role !== role) return <Navigate to={sessionPath(profile)} replace />
  return <Outlet />
}

function Home() {
  const { profile } = useAuth()
  return <Navigate to={profile ? sessionPath(profile) : '/login'} replace />
}

function NotFound() {
  return <Empty title="Page unavailable" detail="Open your dashboard to continue." action={<Link to="/" className="button primary">Go to dashboard</Link>} />
}

export function App() {
  return <Routes>
    <Route path="/" element={<Home />} />
    <Route path="/login" element={<LoginPage />} />
    <Route path="/change-password" element={<ChangePasswordPage />} />
    <Route element={<RequireRole role="ADMIN" />}>
      <Route path="/admin" element={<Workspace />}>
        <Route index element={<AdminDashboard />} />
        <Route path="register-user" element={<AdminUsersPage />} />
        <Route path="register-shelter" element={<AdminSheltersPage />} />
        <Route path="shelters" element={<Navigate to="/admin/register-shelter" replace />} />
        <Route path="records/:kind" element={<AdminRecordListPage />} />
        <Route path="records/:kind/:id" element={<AdminRecordDetailPage />} />
        <Route path="*" element={<NotFound />} />
      </Route>
    </Route>
    <Route element={<RequireRole role="OUTREACH_WORKER" />}>
      <Route path="/outreach" element={<Workspace />}>
        <Route index element={<OutreachDashboard />} />
        <Route path="shelters" element={<ShelterOptions />} />
        <Route path="requests" element={<RequestsPage />} />
        <Route path="new" element={<NewRequest />} />
        <Route path="requests/:id" element={<RequestDetail />} />
        <Route path="requests/:id/plans/:planId" element={<Suspense fallback={<Loading />}><PlanPage /></Suspense>} />
        <Route path="*" element={<NotFound />} />
      </Route>
    </Route>
    <Route element={<RequireRole role="COORDINATOR" />}>
      <Route path="/coordinator" element={<Workspace />}>
        <Route index element={<CoordinatorDashboard />} />
        <Route path="shelter" element={<ShelterPage />} />
        <Route path="inventory" element={<InventoryPage />} />
        <Route path="allocations" element={<AllocationsPage />} />
        <Route path="transfers" element={<TransfersPage />} />
        <Route path="*" element={<NotFound />} />
      </Route>
    </Route>
    <Route path="*" element={<NotFound />} />
  </Routes>
}
