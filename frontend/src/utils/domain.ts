import type { Coordinates, PlanStatus, Projection, Transfer, TransferAction } from '../types/api'

export const labels: Record<string, string> = {
  PROPOSED: 'Proposed', APPROVED: 'Approved', CONFIRMED: 'Confirmed', SUPERSEDED: 'Superseded',
  INITIATED: 'Ready to dispatch', IN_TRANSIT: 'In transit', DELIVERED: 'Delivered', REJECTED: 'Rejected',
}
const utc = new Intl.DateTimeFormat(undefined, {
  dateStyle: 'medium', timeStyle: 'short', timeZone: 'UTC',
})
export const dateLabel = (value: string) => utc.format(new Date(value)) + ' UTC'
export function accommodationResult(projected: number, demand: number) {
  if (projected === 0) return 'No suitable accommodation currently available.'
  if (projected === demand) return demand === 1 ? 'The person is included in the accommodation plan.'
    : 'All ' + demand + ' people are included in the accommodation plan.'
  return 'Accommodation can be provided for ' + projected + ' out of ' + demand + ' people.'
}
export const numberLabel = (value: number) => new Intl.NumberFormat(undefined, { maximumFractionDigits: 1 }).format(value)
export const shortId = (value: string) => value.slice(0, 8)
export const distanceLabel = (km: number | null) => km === null ? 'Distance unavailable' : numberLabel(km) + ' km'
export const wholeNumber = (value: string, minimum = 0) => {
  const numeric = Number(value)
  return /^\d+$/.test(value.trim()) && Number.isInteger(numeric) && numeric >= minimum && numeric <= 2147483647
    ? numeric : null
}
export function coordinates(lat: string, lng: string): Coordinates | null {
  const latitude = Number(lat)
  const longitude = Number(lng)
  return lat.trim() && lng.trim() && Number.isFinite(latitude) && Number.isFinite(longitude) &&
    Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180 ? { latitude, longitude } : null
}
export function coverage(plan: Pick<Projection, 'baselinePeople' | 'totalPeople' | 'additionalAccommodatedPeople' | 'accommodationCoveragePercent'>) {
  const baseline = plan.totalPeople > 0 ? 100 * plan.baselinePeople / plan.totalPeople : 0
  const projected = plan.accommodationCoveragePercent
  return { baseline, projected, difference: projected - baseline,
    improvement: plan.baselinePeople > 0 ? 100 * plan.additionalAccommodatedPeople / plan.baselinePeople : null }
}
export function transferAction(transfer: Transfer, status: PlanStatus, shelterId: string): TransferAction | null {
  const donor = transfer.donorId === shelterId
  const recipient = transfer.recipientId === shelterId
  if (transfer.status === 'PROPOSED' && status === 'PROPOSED') {
    if (donor && !transfer.donorAcceptedAt) return 'accept-outgoing'
    if (recipient && !transfer.recipientAcceptedAt) return 'accept-incoming'
  }
  if ((status !== 'APPROVED' && status !== 'PROPOSED') || !transfer.donorAcceptedAt || !transfer.recipientAcceptedAt) return null
  if (donor && transfer.transportationConfirmed && transfer.status === 'INITIATED') return 'dispatch'
  if (recipient && transfer.status === 'IN_TRANSIT') return 'deliver'
  return null
}
