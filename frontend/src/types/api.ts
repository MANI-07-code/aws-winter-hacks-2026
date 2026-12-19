export type Role = 'OUTREACH_WORKER' | 'COORDINATOR' | 'ADMIN'
export type PlanStatus = 'PROPOSED' | 'APPROVED' | 'CONFIRMED' | 'SUPERSEDED'
export type TransferStatus = 'PROPOSED' | 'INITIATED' | 'IN_TRANSIT' | 'DELIVERED' | 'REJECTED'

export interface Profile { id: string; displayName: string; email: string; role: Role; passwordChangeRequired: boolean }
export interface RegisterUser {
  fullName: string
  email: string
  phoneNumber: string
  initialPassword: string
  confirmPassword: string
  role: Exclude<Role, 'ADMIN'>
}
export interface ChangePassword { currentPassword: string; newPassword: string; confirmPassword: string }
export interface Login { accessToken: string; expiresAt: string }
export interface Coordinates { latitude: number; longitude: number }
export interface Located { location: string; latitude: number | null; longitude: number | null }
export interface PersonCounts { totalPeople: number; elderlyCount: number; wheelchairUsers: number }
export interface RequestInput extends PersonCounts {
  location: string
  latitude?: number
  longitude?: number
  availableVehicles?: number
  additionalNotes?: string
}
export interface AssistanceRequest extends PersonCounts, Located {
  id: string; createdAt: string; availableVehicles: number | null; additionalNotes: string | null
}
export type DraftField = keyof PersonCounts | 'location'
export interface Extraction {
  totalPeople: number | null; elderlyCount: number | null; wheelchairUsers: number | null; location: string | null
  missingFields: DraftField[]
  clarifications: { field: DraftField; code: 'MISSING' | 'AMBIGUOUS' | 'OUT_OF_RANGE' | 'EXCEEDS_TOTAL' | 'UNVERIFIED' }[]
  requiresReview: boolean
  provider: 'MOCK' | 'BEDROCK'
}
export interface LocationCandidate extends Coordinates { formattedAddress: string | null; placeId: string | null }
export interface Geocode { candidates: LocationCandidate[]; attributionUrl: string | null }
export type ReverseGeocode = Geocode & Coordinates
export type AdminShelterInput = ShelterInput & Coordinates & { coordinatorId: string; coordinatesVerified: boolean }
export interface CoordinatorOption { id: string; displayName: string }
export interface AdminShelter {
  id: string; name: string; location: string; coordinatorName: string; inventoryInitialized: boolean
  hasWater: boolean; hasToilets: boolean; wheelchairAccessible: boolean
}
export interface ShelterAvailability extends Located {
  shelterId: string; name: string; wheelchairAccessible: boolean; availableBeds: number
  availableBlankets: number; usableCapacity: number
}
export interface ShelterInput {
  name: string; location: string; hasWater: boolean; hasToilets: boolean; wheelchairAccessible: boolean
  latitude?: number; longitude?: number
}
export interface Shelter extends Located {
  updatedAt?: string
  id: string; name: string; hasWater: boolean; hasToilets: boolean; wheelchairAccessible: boolean
}
export interface InventoryInput { beds: number; blankets: number }
export interface Inventory extends InventoryInput {
  shelterId: string; reservedBeds: number; pendingBeds: number; outgoingHeld: number
  protectedBeds: number; protectedBlankets: number; protectedSurplus: number; availableBeds: number
  availableBlankets: number; usableCapacity: number; transferableBlankets: number; updatedAt: string
}
export interface Allocation {
  shelterId: string; shelterName: string; people: number; wheelchairUsers: number; distanceKm: number | null
}
export interface ProposedTransfer {
  donorId: string; donorName: string; recipientId: string; recipientName: string; blankets: number; status: TransferStatus
}
export interface Projection {
  assistanceRequestId: string; allocationPlanId: string; status: PlanStatus; totalPeople: number
  baselinePeople: number; projectedAccommodatedPeople: number; additionalAccommodatedPeople: number
  unmetDemand: number; unmetWheelchairRequirements: number; accommodationCoveragePercent: number
  allocations: Allocation[]; transfers: ProposedTransfer[]; distanceSource: 'SIMULATED' | 'AWS_ROAD'
  distanceAttributionUrl: string | null
}
export interface Commitment {
  allocationId: string; shelterId: string; people: number; wheelchairUsers: number; acceptedAt: string | null
  pendingBeds: number; reservedBeds: number; committed?: boolean
}
export interface Transfer {
  transferId: string; donorId: string; recipientId: string; blankets: number; status: TransferStatus
  donorName?: string; recipientName?: string; dispatchedAt?: string | null; deliveredAt?: string | null
  donorAcceptedAt: string | null; recipientAcceptedAt: string | null; transportationConfirmed: boolean
}
export type TransferAction = 'accept-incoming' | 'accept-outgoing' | 'dispatch' | 'deliver'
export interface PlanDetails {
  projection: Projection
  shelterCoordinates?: Record<string, { latitude: number | null; longitude: number | null }>
  workflow: { createdAt?: string; approvedAt?: string | null; capacityProtected: boolean; planId: string; status: PlanStatus; confirmedAt: string | null; allocations: Commitment[]
    transfers: Transfer[]; pendingApprovals: { kind: 'ALLOCATION' | 'INCOMING_TRANSFER' | 'OUTGOING_TRANSFER'; itemId: string; shelterId: string }[] }
  physicallyBackedAccommodation: number; pendingAccommodation: number
  currentTotalPeople: number; currentWheelchairUsers: number; proposalDemandEstimated: boolean; routingInputsCurrent: boolean
}
export interface AllocationItem { planId: string; planStatus: PlanStatus; allocation: Commitment }
export interface TransferItem { planId: string; planStatus: PlanStatus; transfer: Transfer }

