import { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import { api, listenForExpiry, setAccessToken } from '../api/client'
import type { Profile, Role } from '../types/api'

type Session = { profile: Profile; expiresAt: number }
interface AuthState {
  profile: Profile | null
  notice: { text: string; tone: 'warning' | 'success' } | null
  signIn: (email: string, password: string) => Promise<void>
  signOut: () => void
  finishPasswordChange: () => void
}
const Auth = createContext<AuthState | null>(null)
const roleHomes: Record<Role, string> = { ADMIN: '/admin', COORDINATOR: '/coordinator', OUTREACH_WORKER: '/outreach' }
export const sessionPath = (profile: Profile) => profile.passwordChangeRequired ? '/change-password' : roleHomes[profile.role]

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(null)
  const [notice, setNotice] = useState<AuthState['notice']>(null)
  const generation = useRef(0)
  const clear = useCallback((notice: AuthState['notice'] = null) => {
    generation.current += 1
    setAccessToken(null)
    setSession(null)
    setNotice(notice)
  }, [])
  const expire = useCallback(() => clear({ text: 'Your session expired. Sign in to continue.', tone: 'warning' }), [clear])
  useEffect(() => {
    const remove = listenForExpiry(expire)
    return () => { remove(); setAccessToken(null) }
  }, [expire])
  useEffect(() => {
    if (!session) return
    const timer = window.setTimeout(expire, Math.max(0, session.expiresAt - Date.now()))
    return () => window.clearTimeout(timer)
  }, [session, expire])

  async function signIn(email: string, password: string) {
    const attempt = ++generation.current
    setNotice(null)
    const login = await api.login(email, password)
    const profile = await api.profile(login.accessToken)
    const expiresAt = Date.parse(login.expiresAt)
    if (!Number.isFinite(expiresAt) || expiresAt <= Date.now() ||
        !Object.hasOwn(roleHomes, profile.role)) {
      throw new Error('Unexpected session data')
    }
    if (attempt === generation.current) {
      setAccessToken(login.accessToken)
      setSession({ profile, expiresAt })
    }
  }

  return <Auth.Provider value={{ profile: session?.profile ?? null, notice, signIn, signOut: () => clear(),
    finishPasswordChange: () => clear({ text: 'Password changed. Sign in with your new password.', tone: 'success' }) }}>
    {children}
  </Auth.Provider>
}
export function useAuth() {
  const value = useContext(Auth)
  if (!value) throw new Error('AuthProvider is required')
  return value
}
