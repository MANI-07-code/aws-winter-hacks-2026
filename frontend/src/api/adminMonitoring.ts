import { http } from './client'
import type { Role } from '../types/api'

export interface AdminSummary {
  registeredShelters: number; outreachWorkers: number; coordinators: number; assistanceRequests: number
  occupiedBeds: number | null; reservedBeds: number; pendingBeds: number
  totalTransfers: number; completedTransfers: number; activeTransfers: number
}
export interface AdminPage<T> { records: T[]; page: number; hasNext: boolean }
export interface UserRecord {
  id: string; displayName: string; email: string; phoneNumber: string | null; role: Role; createdAt: string
  shelterId: string | null; shelterName: string | null
}
export interface ShelterRecord {
  id: string; name: string; location: string; latitude: number | null; longitude: number | null; hasWater: boolean
  hasToilets: boolean; wheelchairAccessible: boolean; coordinatorId: string; coordinatorName: string; updatedAt: string
  beds: number | null; blankets: number | null; reservedBeds: number | null; pendingBeds: number | null
  protectedBeds: number | null; protectedBlankets: number | null; protectedSurplus: number | null
  outgoingHeld: number | null; inventoryUpdatedAt: string | null
}
export interface RequestRecord {
  id: string; workerId: string; requesterName: string; location: string; latitude: number | null; longitude: number | null
  totalPeople: number; elderlyCount: number; wheelchairUsers: number; availableVehicles: number | null
  status: string; createdAt: string
}
export interface PlanRecord {
  id: string; requestId: string; status: string; baselinePeople: number; proposalTotalPeople: number
  proposalWheelchairUsers: number; proposalDemandEstimated: boolean; createdAt: string; confirmedAt: string | null
}
export interface AccommodationRecord {
  id: string; planId: string; requestId: string; shelterId: string; shelterName: string; requesterName: string
  people: number; wheelchairUsers: number; planStatus: string; approvedAt: string | null
  backedBeds: number; pendingBeds: number; createdAt: string
}
export interface TransferRecord {
  id: string; planId: string; requestId: string; donorId: string; donorName: string; recipientId: string; recipientName: string
  blankets: number; status: string; planStatus: string; transportationConfirmed: boolean
  donorAcceptedAt: string | null; recipientAcceptedAt: string | null; dispatchedAt: string | null; deliveredAt: string | null; updatedAt: string
}
export interface AdminRecords {
  users: UserRecord; shelters: ShelterRecord; requests: RequestRecord; plans: PlanRecord
  accommodations: AccommodationRecord; transfers: TransferRecord
}
export type RecordKind = keyof AdminRecords
export const adminSummary = (signal: AbortSignal) =>
  http.get<AdminSummary>('/admin/dashboard', { signal }).then(response => response.data)
export const adminRecords = <K extends RecordKind>(kind: K, params: URLSearchParams, signal: AbortSignal) =>
  http.get<AdminPage<AdminRecords[K]>>('/admin/records/' + kind, { params, signal }).then(response => response.data)
export const adminRecord = <K extends Exclude<RecordKind, 'plans'>>(kind: K, id: string, signal: AbortSignal) =>
  http.get<AdminRecords[K]>('/admin/records/' + kind + '/' + encodeURIComponent(id), { signal }).then(response => response.data)
