import { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import { api, listenForExpiry, setAccessToken } from '../api/client'
import type { Profile, Role } from '../types/api'

type Session = { profile: Profile; expiresAt: number }
interface AuthState {
  profile: Profile | null
  notice: string | null
  signIn: (email: string, password: string) => Promise<void>
  signOut: () => void
}
const Auth = createContext<AuthState | null>(null)
export const homeFor = (role: Role) => role === 'COORDINATOR' ? '/coordinator' : '/outreach'

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const generation = useRef(0)
  const clear = useCallback((expired: boolean) => {
    generation.current += 1
    setAccessToken(null)
    setSession(null)
    setNotice(expired ? 'Your session expired. Sign in to continue.' : null)
  }, [])
  useEffect(() => {
    const remove = listenForExpiry(() => clear(true))
    return () => { remove(); setAccessToken(null) }
  }, [clear])
  useEffect(() => {
    if (!session) return
    const timer = window.setTimeout(() => clear(true), Math.max(0, session.expiresAt - Date.now()))
    return () => window.clearTimeout(timer)
  }, [session, clear])

  async function signIn(email: string, password: string) {
    const attempt = ++generation.current
    setNotice(null)
    const login = await api.login(email, password)
    const profile = await api.profile(login.accessToken)
    const expiresAt = Date.parse(login.expiresAt)
    if (!Number.isFinite(expiresAt) || expiresAt <= Date.now() ||
        (profile.role !== 'COORDINATOR' && profile.role !== 'OUTREACH_WORKER')) {
      throw new Error('Unexpected session data')
    }
    if (attempt === generation.current) {
      setAccessToken(login.accessToken)
      setSession({ profile, expiresAt })
    }
  }

  return <Auth.Provider value={{ profile: session?.profile ?? null, notice, signIn, signOut: () => clear(false) }}>
    {children}
  </Auth.Provider>
}
export function useAuth() {
  const value = useContext(Auth)
  if (!value) throw new Error('AuthProvider is required')
  return value
}
