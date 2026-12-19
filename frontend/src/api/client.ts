import axios from 'axios'
import type {
  AdminShelter, AdminShelterInput, AllocationItem, AssistanceRequest, ChangePassword, Coordinates, CoordinatorOption, Extraction, Geocode, Inventory, InventoryInput,
  Login, Profile, PlanDetails, Projection, RegisterUser, RequestInput, ReverseGeocode, Shelter, ShelterAvailability,
  ShelterInput, TransferAction, TransferItem,
} from '../types/api'

let token: string | null = null
let onExpired: (() => void) | undefined
export const setAccessToken = (value: string | null) => { token = value }
export const listenForExpiry = (handler: () => void) => {
  onExpired = handler
  return () => { if (onExpired === handler) onExpired = undefined }
}

export const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
  timeout: 20_000,
  headers: { Accept: 'application/json' },
})

http.interceptors.request.use(request => {
  if (token && !request.headers.has('Authorization') && request.url !== '/auth/login') {
    request.headers.set('Authorization', 'Bearer ' + token)
  }
  return request
})
http.interceptors.response.use(undefined, (error: unknown) => {
  if (axios.isAxiosError(error) && error.response?.status === 401 && token &&
      error.config?.headers.get('Authorization') === 'Bearer ' + token) onExpired?.()
  return Promise.reject(error)
})

export interface ApiProblem { message: string; status?: number; code?: string }
const statusMessages: Record<number, string> = {
  400: 'Review the submitted information and try again.',
  401: 'Sign in again to continue.',
  403: 'Your account does not have access to this action.',
  404: 'This record is unavailable.',
  409: 'The records changed or conflict with an existing commitment. Refresh before trying again.',
  422: 'Review the request and its location before trying again.',
  429: 'Too many attempts. Try again shortly.',
  502: 'The provider returned an unusable response. Try again or continue manually.',
  503: 'The service is temporarily unavailable.',
  504: 'The service timed out. Check the current state before repeating an action.',
}

export function problem(error: unknown): ApiProblem {
  if (!axios.isAxiosError(error)) return { message: 'Something went wrong. Try again.' }
  const status = error.response?.status
  if (status === undefined) {
    return { message: error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT'
      ? 'The request timed out. Check the current state before repeating an action.'
      : 'Could not reach ShelterTrust. Check your connection and try again.' }
  }
  const body = error.response?.data
  const known = typeof body?.code === 'string' && /^[A-Z_]+$/.test(body.code)
  const code = known ? body.code as string : undefined
  const fieldMessages = status === 400 && known && Array.isArray(body.fieldErrors)
    ? body.fieldErrors.slice(0, 5).flatMap((field: { message?: unknown }) =>
      typeof field?.message === 'string' ? [field.message.slice(0, 180)] : []) : []
  const retry = error.response?.headers?.['retry-after']
  const suffix = status === 429 && /^\d{1,5}$/.test(String(retry)) ? ' Try again in ' + retry + ' seconds.' : ''
  let message = known && [400, 409, 422, 429, 503, 504].includes(status) && typeof body.message === 'string'
    ? body.message.slice(0, 350) : statusMessages[status] || 'The service could not complete the request.'
  if (code === 'LOCATION_DISABLED') message = 'Location lookup is unavailable in simulated mode. Enter the address manually or verify coordinates you already know.'
  if (code === 'INVALID_CREDENTIALS') message = 'The email or password is incorrect.'
  return { status, code, message: [message, ...fieldMessages].join(' ') + suffix }
}

const get = <T>(url: string, signal?: AbortSignal) => http.get<T>(url, { signal }).then(result => result.data)
const send = <T>(method: 'post' | 'put', url: string, data?: unknown, timeout?: number) =>
  http.request<T>({ method, url, data, timeout }).then(result => result.data)
const missing = async <T>(request: Promise<T>) => {
  try { return await request } catch (error) {
    if (problem(error).status === 404) return null
    throw error
  }
}

export const api = {
  login: (email: string, password: string) => send<Login>('post', '/auth/login', { email, password }),
  profile: (accessToken: string) =>
    http.get<Profile>('/auth/me', { headers: { Authorization: 'Bearer ' + accessToken } }).then(result => result.data),
  changePassword: (data: ChangePassword) => send<void>('post', '/auth/password', data),
  adminUsers: (signal?: AbortSignal) => get<Profile[]>('/admin/users', signal),
  registerUser: (data: RegisterUser) => send<Profile>('post', '/admin/users', data),
  shelters: (signal?: AbortSignal) => get<ShelterAvailability[]>('/shelters', signal),
  myShelter: (signal?: AbortSignal) => missing(get<Shelter>('/shelters/me', signal)),
  adminShelters: (signal?: AbortSignal) => get<AdminShelter[]>('/admin/shelters', signal),
  availableCoordinators: (signal?: AbortSignal) => get<CoordinatorOption[]>('/admin/shelters/available-coordinators', signal),
  registerShelter: (data: AdminShelterInput) => send<Shelter>('post', '/admin/shelters', data),
  saveShelter: (data: ShelterInput, id: string) => send<Shelter>('put', '/shelters/' + id, data),
  inventory: (id: string, signal?: AbortSignal) => missing(get<Inventory>('/shelters/' + id + '/inventory', signal)),
  saveInventory: (id: string, data: InventoryInput, exists: boolean) =>
    send<Inventory>(exists ? 'put' : 'post', '/shelters/' + id + '/inventory', data),
  requests: (signal?: AbortSignal) => get<AssistanceRequest[]>('/assistance-requests', signal),
  request: (id: string, signal?: AbortSignal) => get<AssistanceRequest>('/assistance-requests/' + id, signal),
  history: (id: string, signal?: AbortSignal) => get<PlanDetails[]>('/assistance-requests/' + id + '/plans', signal),
  roadDistance: (planId: string, shelterId: string) =>
    get<{ distanceKm: number }>('/allocation-plans/' + planId + '/shelters/' + shelterId + '/road-distance'),
  plan: (id: string, signal?: AbortSignal) => get<PlanDetails>('/allocation-plans/' + id, signal),
  generate: (id: string) => send<Projection>('post', '/assistance-requests/' + id + '/plans', undefined, 45_000),
  extract: (description: string) => send<Extraction>('post', '/assistance-requests/extract', { description }, 130_000),
  createRequest: (data: RequestInput) => send<AssistanceRequest>('post', '/assistance-requests', data),
  correctLocation: (id: string, data: Coordinates & { location: string }) =>
    send<AssistanceRequest>('put', '/assistance-requests/' + id + '/location', data),
  geocode: (address: string) => send<Geocode>('post', '/locations/geocode', { address }, 35_000),
  reverseGeocode: (point: Coordinates) => send<ReverseGeocode>('post', '/locations/reverse-geocode', point, 35_000),
  allocations: (signal?: AbortSignal) => get<AllocationItem[]>('/coordinator/allocations', signal),
  transfers: (signal?: AbortSignal) => get<TransferItem[]>('/coordinator/transfers', signal),
  acceptAllocation: (id: string) => send<AllocationItem>('post', '/allocations/' + id + '/accept'),
  transferAction: (id: string, action: TransferAction) => send<TransferItem>(
    'post', '/resource-transfers/' + id + '/' + action, action === 'accept-outgoing' ? { transportationAvailable: true } : undefined),
}
