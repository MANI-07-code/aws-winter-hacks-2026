import { fireEvent, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError } from 'axios'
import type { AxiosAdapter, InternalAxiosRequestConfig } from 'axios'
import { useState } from 'react'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { App } from '../App'
import { AuthProvider } from '../context/Auth'
import { api, http, problem } from '../api/client'
import { emptyLocation, LocationPicker } from '../components/LocationPicker'
import { checkCounts, draftCounts, NewRequest } from '../pages/outreach/NewRequest'
import { LocationLink } from '../components/LocationLink'
import { PlanContent, RoadDistance } from '../pages/outreach/Plan'
import { coverage, dateLabel, distanceLabel, transferAction } from '../utils/domain'
import type { Extraction, PlanDetails, Profile, Projection, Transfer } from '../types/api'

const originalAdapter = http.defaults.adapter
const worker: Profile = { id: 'worker', email: 'worker@example.test', displayName: 'Outreach team', role: 'OUTREACH_WORKER', passwordChangeRequired: false }
const extraction: Extraction = {
  totalPeople: 13, elderlyCount: 0, wheelchairUsers: null, location: 'Community hall',
  missingFields: ['wheelchairUsers'], clarifications: [{ field: 'wheelchairUsers', code: 'MISSING' }],
  provider: 'MOCK', requiresReview: true,
}
const projection: Projection = {
  assistanceRequestId: 'request', allocationPlanId: 'plan', status: 'APPROVED', totalPeople: 25, baselinePeople: 15,
  projectedAccommodatedPeople: 25, additionalAccommodatedPeople: 10, unmetDemand: 0, unmetWheelchairRequirements: 0,
  accommodationCoveragePercent: 100, allocations: [{ shelterId: 'a', shelterName: 'Demo recipient', people: 15, wheelchairUsers: 0, distanceKm: null }],
  transfers: [{ donorId: 'b', donorName: 'Demo donor', recipientId: 'a', recipientName: 'Demo recipient', blankets: 10, status: 'IN_TRANSIT' }],
  distanceSource: 'AWS_ROAD', distanceAttributionUrl: null,
}
const transit: Transfer = {
  transferId: 't', donorId: 'b', recipientId: 'a', blankets: 10, status: 'IN_TRANSIT', transportationConfirmed: true,
  donorAcceptedAt: '2026-12-01T00:00:00Z', recipientAcceptedAt: '2026-12-01T00:00:00Z',
}
const plan: PlanDetails = {
  projection, workflow: { capacityProtected: true, planId: 'plan', status: 'APPROVED', confirmedAt: null, allocations: [], transfers: [transit], pendingApprovals: [] },
  physicallyBackedAccommodation: 15, pendingAccommodation: 10, currentTotalPeople: 24,
  currentWheelchairUsers: 2, proposalDemandEstimated: false, routingInputsCurrent: true,
}
const response = (config: InternalAxiosRequestConfig, data: unknown, status = 200, headers = {}) =>
  ({ config, data, status, statusText: String(status), headers })
const unauthorized = (config: InternalAxiosRequestConfig) =>
  new AxiosError('Unauthorized', 'ERR_BAD_REQUEST', config, undefined, response(config, {}, 401))

afterEach(() => { http.defaults.adapter = originalAdapter; vi.restoreAllMocks() })

async function authenticate(user: ReturnType<typeof userEvent.setup>) {
  await user.type(screen.getByLabelText('Email'), 'worker@example.test')
  await user.type(screen.getByLabelText('Password'), 'test-password')
  await user.click(screen.getByRole('button', { name: 'Sign in' }))
}

describe('Authentication and authorization', () => {
  it.each(['ADMIN', 'OUTREACH_WORKER', 'COORDINATOR'] as const)('shows the %s profile and opens password change', async role => {
    const user = userEvent.setup()
    http.defaults.adapter = async config => {
      if (config.url === '/auth/login') return response(config, {
        accessToken: 'fixture-token', expiresAt: new Date(Date.now() + 60_000).toISOString(),
      })
      if (config.url === '/auth/me') return response(config, { ...worker, role })
      if (config.url === '/shelters/me') return response(config, null)
      if (config.url === '/admin/dashboard') return response(config, {
        registeredShelters: 0, outreachWorkers: 0, coordinators: 0, assistanceRequests: 0, occupiedBeds: null,
        reservedBeds: 0, pendingBeds: 0, totalTransfers: 0, completedTransfers: 0, activeTransfers: 0,
      })
      return response(config, [])
    }
    render(<MemoryRouter initialEntries={['/login']}><AuthProvider><App /></AuthProvider></MemoryRouter>)
    await authenticate(user)
    await user.click(await screen.findByText('Account profile'))
    expect(screen.getByText(worker.email)).toBeVisible()
    await user.click(screen.getByRole('link', { name: 'Change password' }))
    expect(screen.getByRole('heading', { name: 'Change password' })).toBeVisible()
    expect(screen.getByLabelText('Current password')).toBeVisible()
  })

  it('requires explicit coordinate confirmation after selecting an Admin address candidate', async () => {
    vi.spyOn(api, 'geocode').mockResolvedValue({
      candidates: [{ formattedAddress: 'Verified Winter Hall', latitude: -33.8, longitude: 151.2, placeId: 'fixture' }],
      attributionUrl: null,
    })
    const user = userEvent.setup()
    function LocationForm() {
      const [location, setLocation] = useState(emptyLocation)
      return <LocationPicker value={location} onChange={setLocation} requireConfirmation />
    }
    render(<LocationForm />)
    await user.type(screen.getByLabelText('Location or address'), 'Winter Hall')
    await user.click(screen.getByRole('button', { name: 'Search address' }))
    await user.click(await screen.findByRole('button', { name: 'Select Verified Winter Hall' }))
    expect(screen.getByText('Coordinates need verification')).toBeVisible()
    await user.click(screen.getByRole('button', { name: 'Verify coordinates' }))
    expect(screen.getByText(/Verified coordinates/)).toBeVisible()
    await user.type(screen.getByLabelText('Location or address'), ' updated')
    expect(screen.getByText('Coordinates need verification')).toBeVisible()
  })

  it('uses the role from the backend and sends the bearer token on protected calls', async () => {
    const user = userEvent.setup()
    const observed: Array<unknown> = []
    http.defaults.adapter = (async config => {
      if (config.url === '/auth/login') return response(config, { accessToken: 'demo-token', expiresAt: new Date(Date.now() + 60_000).toISOString(), role: 'COORDINATOR' })
      if (config.url === '/auth/me' || config.url === '/assistance-requests') observed.push(config.headers.get('Authorization'))
      return response(config, config.url === '/auth/me' ? worker : [])
    }) satisfies AxiosAdapter
    render(<MemoryRouter initialEntries={['/coordinator/inventory']}><AuthProvider><App /></AuthProvider></MemoryRouter>)
    expect(await screen.findByRole('heading', { name: 'Sign in to ShelterTrust' })).toBeVisible()
    await authenticate(user)
    expect(await screen.findByRole('heading', { name: 'Outreach dashboard' })).toBeVisible()
    expect(await screen.findByText('No assistance requests yet')).toBeVisible()
    expect(screen.queryByRole('link', { name: 'Inventory' })).not.toBeInTheDocument()
    expect(observed).toEqual(['Bearer demo-token', 'Bearer demo-token'])
    await user.click(screen.getByText('Account profile'))
    await user.click(screen.getByRole('button', { name: 'Sign out' }))
    expect(await screen.findByRole('heading', { name: 'Sign in to ShelterTrust' })).toBeVisible()
    expect(sessionStorage.length + localStorage.length).toBe(0)
  })

  it('requires the initial password change before loading the Admin workspace and signs out after changing it', async () => {
    const user = userEvent.setup()
    let pending = true
    const admin: Profile = { ...worker, role: 'ADMIN', displayName: 'Admin fixture' }
    const adminCalls: string[] = []
    http.defaults.adapter = async config => {
      if (config.url === '/auth/login') return response(config, {
        accessToken: 'admin-token', expiresAt: new Date(Date.now() + 60_000).toISOString(),
      })
      if (config.url === '/auth/me') return response(config, { ...admin, passwordChangeRequired: pending })
      if (config.url === '/auth/password') {
        pending = false
        return response(config, null, 204)
      }
      if (config.url === '/admin/dashboard') {
        adminCalls.push(config.method ?? '')
        return response(config, {
          registeredShelters: 0, outreachWorkers: 0, coordinators: 0, assistanceRequests: 0,
          occupiedBeds: null, reservedBeds: 2, pendingBeds: 1, totalTransfers: 0, completedTransfers: 0, activeTransfers: 0,
        })
      }
      return response(config, { records: [admin], page: 0, hasNext: false })
    }
    render(<MemoryRouter initialEntries={['/admin']}><AuthProvider><App /></AuthProvider></MemoryRouter>)
    await screen.findByRole('heading', { name: 'Sign in to ShelterTrust' })
    await authenticate(user)
    expect(await screen.findByRole('heading', { name: 'Change your initial password' })).toBeVisible()
    expect(adminCalls).toEqual([])
    await user.type(screen.getByLabelText('Current password'), 'test-password')
    await user.type(screen.getByLabelText('New password'), 'new-fixture-password')
    await user.type(screen.getByLabelText('Confirm new password'), 'new-fixture-password')
    await user.click(screen.getByRole('button', { name: 'Change password' }))
    expect(await screen.findByText('Password changed. Sign in with your new password.')).toBeVisible()
    expect(adminCalls).toEqual([])
    await authenticate(user)
    expect(await screen.findByRole('heading', { name: 'Admin dashboard' })).toBeVisible()
    expect(await screen.findByText('Not tracked')).toBeVisible()
    await user.click(screen.getByRole('link', { name: 'Registered users' }))
    expect(await screen.findByRole('table', { name: 'Registered users' })).toBeVisible()
    expect(adminCalls).toEqual(['get'])
  })

  it('clears the session when a protected API call responds 401', async () => {
    const user = userEvent.setup()
    http.defaults.adapter = async config => {
      if (config.url === '/auth/login') return response(config, { accessToken: 'limited', expiresAt: new Date(Date.now() + 60_000).toISOString() })
      if (config.url === '/auth/me') return response(config, worker)
      if (config.url === '/shelters') throw unauthorized(config)
      return response(config, [])
    }
    render(<MemoryRouter><AuthProvider><App /></AuthProvider></MemoryRouter>)
    await screen.findByRole('heading', { name: 'Sign in to ShelterTrust' })
    await authenticate(user)
    await screen.findByRole('heading', { name: 'Outreach dashboard' })
    await user.click(screen.getByRole('link', { name: 'Shelter options' }))
    expect(await screen.findByText('Your session expired. Sign in to continue.')).toBeVisible()
  })
})

describe('Worker request', () => {
  it('validates each subgroup independently and preserves explicit zero', () => {
    expect(checkCounts({ totalPeople: '4', elderlyCount: '4', wheelchairUsers: '4' })).toEqual({
      totalPeople: 4, elderlyCount: 4, wheelchairUsers: 4,
    })
    expect(checkCounts({ totalPeople: '4', elderlyCount: '5', wheelchairUsers: '0' })).toBeNull()
    expect(checkCounts({ totalPeople: '4.5', elderlyCount: '0', wheelchairUsers: '0' })).toBeNull()
    expect(checkCounts({ totalPeople: '4', elderlyCount: '', wheelchairUsers: '0' })).toBeNull()
    expect(draftCounts(extraction)).toEqual({ totalPeople: '13', elderlyCount: '0', wheelchairUsers: '' })
  })

  it('keeps missing AI counts blank and requires manual review before submitting', async () => {
    const extract = vi.spyOn(api, 'extract').mockResolvedValue(extraction)
    const create = vi.spyOn(api, 'createRequest').mockResolvedValue({
      id: 'new-request', totalPeople: 13, elderlyCount: 0, wheelchairUsers: 1, location: 'Community hall',
      latitude: null, longitude: null, additionalNotes: null, availableVehicles: null, createdAt: '2026-12-01T00:00:00Z',
    })
    const user = userEvent.setup()
    render(<MemoryRouter><NewRequest /></MemoryRouter>)
    await user.click(screen.getByRole('button', { name: 'AI-assisted entry' }))
    await user.type(screen.getByLabelText('Assistance description'), '13 people near Community hall')
    await user.click(screen.getByRole('button', { name: 'Extract assistance details' }))
    expect(await screen.findByText('Simulated extraction')).toBeVisible()
    expect(screen.getByLabelText('Elderly people')).toHaveValue(0)
    expect(screen.getByLabelText('Wheelchair users')).toHaveValue(null)
    expect(extract).toHaveBeenCalledOnce()
    expect(create).not.toHaveBeenCalled()
    await user.type(screen.getByLabelText('Wheelchair users'), '1')
    await user.click(screen.getByRole('button', { name: 'Create assistance request' }))
    expect(screen.getByRole('alert')).toHaveTextContent('Review and confirm')
    await user.click(screen.getByLabelText('I reviewed and confirm these assistance details.'))
    await user.click(screen.getByRole('button', { name: 'Create assistance request' }))
    expect(create).toHaveBeenCalledWith(expect.objectContaining({ wheelchairUsers: 1, elderlyCount: 0, location: 'Community hall' }))
  })

  it('does not verify a geocoding candidate until explicitly selected and clears verification on an edit', async () => {
    vi.spyOn(api, 'geocode').mockResolvedValue({ attributionUrl: 'https://example.org', candidates: [
      { formattedAddress: 'Central hall east', latitude: 28.3, longitude: 77.1, placeId: 'place' },
    ] })
    function Example() {
      const [value, setValue] = useState(emptyLocation)
      return <LocationPicker value={value} onChange={setValue} />
    }
    const user = userEvent.setup()
    render(<Example />)
    await user.type(screen.getByLabelText('Location or address'), 'Central hall')
    await user.click(screen.getByRole('button', { name: 'Search address' }))
    expect(await screen.findByRole('button', { name: 'Select Central hall east' })).toBeVisible()
    expect(screen.getByText('Address only')).toBeVisible()
    await user.click(screen.getByRole('button', { name: 'Select Central hall east' }))
    expect(screen.getByText(/Verified coordinates/)).toBeVisible()
    fireEvent.change(screen.getByLabelText('Location or address'), { target: { value: 'Central hall west' } })
    expect(screen.getByText('Coordinates need verification')).toBeVisible()
  })
})

describe('Plan and coordinator workflow', () => {
  it.each([
    [5, 'All 5 people are included in the accommodation plan.'],
    [3, 'Accommodation can be provided for 3 out of 5 people.'],
    [0, 'No suitable accommodation currently available.'],
  ])('describes %s projected places and conditionally shows wheelchair data', (count, message) => {
    const current = { ...projection, totalPeople: 5, projectedAccommodatedPeople: count,
      unmetDemand: 5 - count, unmetWheelchairRequirements: count === 3 ? 1 : 0 }
    render(<PlanContent detail={{ ...plan, projection: current }} />)
    expect(screen.getByRole('heading', { name: message })).toBeVisible()
    expect(!!screen.queryByRole('columnheader', { name: 'Wheelchair users' })).toBe(count === 3)
    expect(screen.getByText('Awaiting coordinator approval')).toBeVisible()
  })

  it('calculates only on demand and retries a failed route lookup', async () => {
    let reject!: (reason: Error) => void
    const call = vi.spyOn(api, 'roadDistance').mockImplementationOnce(() =>
      new Promise((_, fail) => { reject = fail })).mockResolvedValueOnce({ distanceKm: 12.3 })
    const user = userEvent.setup()
    render(<RoadDistance planId="plan" shelterId="a" initial={null} />)
    expect(call).not.toHaveBeenCalled()
    await user.click(screen.getByRole('button', { name: 'Calculate road distance' }))
    expect(screen.getByText('Calculating distance...')).toBeVisible()
    reject(new Error('Provider unavailable'))
    await user.click(await screen.findByRole('button', { name: 'Retry distance' }))
    expect(await screen.findByText('12.3 km')).toBeVisible()
    expect(call).toHaveBeenCalledTimes(2)
  })

  it('links saved coordinate pairs and leaves address-only records as text', () => {
    render(<><LocationLink label="Verified site" latitude={12} longitude={34} /><LocationLink label="Address only" /></>)
    expect(screen.getByRole('link', { name: /Verified site/ })).toHaveAttribute('href',
      'https://www.google.com/maps/search/?api=1&query=12%2C34')
    expect(screen.queryByRole('link', { name: 'Address only' })).not.toBeInTheDocument()
  })

  it('shows proposal-time coverage and distinguishes approved commitments from confirmed accommodation', () => {
    const { rerender } = render(<PlanContent detail={plan} />)
    expect(screen.getByText('60%')).toBeVisible()
    expect(screen.getByText('100%')).toBeVisible()
    expect(screen.getByText('40 percentage points')).toBeVisible()
    expect(screen.getByText(/66.7% relative improvement/)).toBeVisible()
    expect(screen.getByText(/Current request demand is 24/)).toBeVisible()
    expect(screen.getByRole('button', { name: 'Calculate road distance' })).toBeVisible()
    const commitments = screen.getByRole('heading', { name: 'Accommodation commitments' }).closest('section')!
    expect(within(commitments).getByText('15')).toBeVisible()
    expect(within(commitments).getByText('10')).toBeVisible()
    rerender(<PlanContent detail={{ ...plan, physicallyBackedAccommodation: 25, pendingAccommodation: 0,
      workflow: { ...plan.workflow, status: 'CONFIRMED' } }} />)
    expect(within(commitments).getByText('25')).toBeVisible()
    expect(within(commitments).queryByText('Pending accommodation')).not.toBeInTheDocument()
    expect(within(commitments).getByText(/All commitments in this plan are resource-backed/)).toBeVisible()
  })

  it('handles a zero baseline and avoids a fabricated zero distance', () => {
    expect(coverage({ ...projection, baselinePeople: 0 }).improvement).toBeNull()
    expect(distanceLabel(null)).toBe('Distance unavailable')
    expect(distanceLabel(0)).toBe('0 km')
  })

  it('permits only the appropriate shelter, plan and transfer-state action', () => {
    const proposed: Transfer = { ...transit, status: 'PROPOSED', donorAcceptedAt: null, recipientAcceptedAt: null, transportationConfirmed: false }
    expect(transferAction(proposed, 'PROPOSED', 'a')).toBe('accept-incoming')
    expect(transferAction(proposed, 'PROPOSED', 'b')).toBe('accept-outgoing')
    expect(transferAction(proposed, 'PROPOSED', 'elsewhere')).toBeNull()
    expect(transferAction(transit, 'PROPOSED', 'a')).toBe('deliver')
    expect(transferAction({ ...transit, status: 'INITIATED' }, 'PROPOSED', 'b')).toBe('dispatch')
    expect(transferAction(transit, 'SUPERSEDED', 'a')).toBeNull()
    expect(transferAction(transit, 'APPROVED', 'a')).toBe('deliver')
    expect(transferAction(transit, 'APPROVED', 'b')).toBeNull()
    expect(transferAction({ ...transit, status: 'INITIATED' }, 'APPROVED', 'b')).toBe('dispatch')
    expect(transferAction({ ...transit, status: 'INITIATED' }, 'CONFIRMED', 'b')).toBeNull()
    expect(transferAction({ ...transit, status: 'DELIVERED' }, 'CONFIRMED', 'a')).toBeNull()
  })

  it('reports rate limits, provider availability, and network failures without raw internal messages', () => {
    const config = {} as InternalAxiosRequestConfig
    expect(problem(new AxiosError('raw stack', 'ERR_BAD_REQUEST', config, undefined,
      response(config, { code: 'AI_RATE_LIMITED', message: 'Limit reached.' }, 429, { 'retry-after': '12' }))).message)
      .toBe('Limit reached. Try again in 12 seconds.')
    expect(problem(new AxiosError('bad config', 'ERR_BAD_RESPONSE', config, undefined,
      response(config, { code: 'LOCATION_DISABLED' }, 503))).message).toContain('simulated mode')
    expect(problem(new AxiosError('raw network error')).message).toContain('Could not reach ShelterTrust')
    expect(problem(new AxiosError('sensitive', 'ERR_BAD_RESPONSE', config, undefined, response(config, 'stack trace', 500))).message)
      .not.toContain('stack trace')
  })
})

describe('IST timestamp labels', () => {
  it('formats the same instant once regardless of the input offset', () => {
    for (const value of ['2026-12-20T03:03:00Z', '2026-12-20T08:33:00+05:30', '2026-12-19T22:03:00-05:00']) {
      expect(dateLabel(value)).toBe('Dec 20, 2026, 8:33 AM IST')
    }
  })

  it('rolls over at midnight in India', () => {
    expect(dateLabel('2026-12-31T18:29:59.999Z')).toBe('Dec 31, 2026, 11:59 PM IST')
    expect(dateLabel('2026-12-31T18:30:00Z')).toBe('Jan 1, 2027, 12:00 AM IST')
  })

  it.each([null, undefined, '', 'invalid', '2026-13-40T12:00:00Z', '2026-12-20T03:03:00'])(
    'shows unavailable for missing or invalid input %s', value => {
      expect(dateLabel(value)).toBe('Unavailable')
    },
  )
})
