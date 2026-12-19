import { useState } from 'react'
import { CheckCircle2, LocateFixed, MapPin, Search } from 'lucide-react'
import { api, problem } from '../api/client'
import type { ApiProblem } from '../api/client'
import type { Coordinates, Geocode, Located, LocationCandidate } from '../types/api'
import { coordinates } from '../utils/domain'
import { Button, Field, Notice, Problem } from './ui'

export interface LocationValue { address: string; latitude: string; longitude: string; verified: boolean }
export const emptyLocation: LocationValue = { address: '', latitude: '', longitude: '', verified: false }
export const fromLocation = (value: Located): LocationValue => ({
  address: value.location, latitude: value.latitude === null ? '' : String(value.latitude),
  longitude: value.longitude === null ? '' : String(value.longitude),
  verified: value.latitude !== null && value.longitude !== null,
})
export const selectedLocation = (candidate: LocationCandidate): LocationValue => ({
  address: candidate.formattedAddress || '', latitude: String(candidate.latitude),
  longitude: String(candidate.longitude), verified: Boolean(candidate.formattedAddress?.trim()),
})

export function locationInput(location: LocationValue): { location: string; latitude?: number; longitude?: number } {
  const point = coordinates(location.latitude, location.longitude)
  return { location: location.address.trim(), ...(point && location.verified ? point : {}) }
}

function currentPosition(): Promise<Coordinates> {
  return new Promise((resolve, reject) => {
    if (!navigator.geolocation || !window.isSecureContext) { reject(new Error('Location permission unavailable')); return }
    navigator.geolocation.getCurrentPosition(
      result => resolve({ latitude: result.coords.latitude, longitude: result.coords.longitude }), reject,
      { enableHighAccuracy: false, timeout: 10_000, maximumAge: 0 },
    )
  })
}

export function LocationPicker({ value, onChange, maxLength = 500, requireConfirmation = false }: {
  value: LocationValue; onChange: (value: LocationValue) => void; maxLength?: number; requireConfirmation?: boolean
}) {
  const [result, setResult] = useState<Geocode | null>(null)
  const [usingGps, setUsingGps] = useState(false)
  const [busy, setBusy] = useState<'search' | 'gps' | null>(null)
  const [error, setError] = useState<ApiProblem | null>(null)
  const [showCoordinates, setShowCoordinates] = useState(false)
  const point = coordinates(value.latitude, value.longitude)

  async function search() {
    if (busy || !value.address.trim() || value.address.trim().length > 200) return
    setBusy('search'); setError(null); setResult(null); setUsingGps(false)
    try { setResult(await api.geocode(value.address.trim())) }
    catch (failure) { setError(problem(failure)) }
    finally { setBusy(null) }
  }

  async function requestGps() {
    if (busy) return
    setBusy('gps'); setError(null); setResult(null); setUsingGps(true)
    try {
      const position = await currentPosition()
      const next = { address: value.address, latitude: String(position.latitude), longitude: String(position.longitude), verified: false }
      onChange(next)
      setShowCoordinates(true)
      try { setResult(await api.reverseGeocode(position)) }
      catch (failure) { setError(problem(failure)) }
    } catch {
      setError({ message: 'The browser could not provide your location. Enter an address or known coordinates manually.' })
    } finally { setBusy(null) }
  }

  function choose(candidate: LocationCandidate) {
    if (!candidate.formattedAddress || candidate.formattedAddress.length > maxLength) return
    const selection = selectedLocation(candidate)
    onChange(usingGps
      ? { ...value, address: candidate.formattedAddress, verified: false }
      : { ...selection, verified: selection.verified && !requireConfirmation })
    setShowCoordinates(true)
  }

  return <div className="form-stack">
    <Field label="Location or address">{id => <input id={id} value={value.address} maxLength={maxLength} required
      placeholder="Search for an address or enter a site description"
      disabled={!!busy}
      onChange={e => { onChange({ ...value, address: e.target.value, verified: false }); setResult(null); setError(null) }} />}</Field>
    <div className="action-row">
      <Button variant="secondary" busy={busy === 'search'} disabled={!!busy || !value.address.trim() || value.address.trim().length > 200}
        onClick={() => void search()}><Search size={16} aria-hidden />Search address</Button>
      <Button variant="secondary" busy={busy === 'gps'} disabled={!!busy} onClick={() => void requestGps()}>
        <LocateFixed size={16} aria-hidden />Use my location</Button>
      <Button variant="quiet" aria-expanded={showCoordinates} onClick={() => setShowCoordinates(value => !value)}>
        {showCoordinates ? 'Hide coordinates' : 'Enter coordinates manually'}</Button>
    </div>
    <Problem error={error} />
    {result && result.candidates.length > 0 && <div className="location-candidates">
      <p className="hint">{usingGps ? 'Select an address for your GPS point, then verify the coordinates.' : requireConfirmation ? 'Select the matching address, then verify the coordinates.' : 'Choose the location that matches the intended site.'}</p>
      {result.candidates.map((candidate, index) => <div className="location-candidate" key={index}>
        <div><strong>{candidate.formattedAddress || 'Address unavailable'}</strong>
          <div className="hint">{candidate.latitude.toFixed(5)}, {candidate.longitude.toFixed(5)}</div></div>
        <Button variant="secondary" disabled={!candidate.formattedAddress || candidate.formattedAddress.length > maxLength}
          aria-label={'Select ' + (candidate.formattedAddress || 'candidate')} onClick={() => choose(candidate)}>Select</Button>
      </div>)}
    </div>}
    {result && !result.candidates.length && <Notice>No address matched. You can enter it manually.</Notice>}
    {result?.attributionUrl && <a href={result.attributionUrl} target="_blank" rel="noreferrer" className="text-link small">Amazon Location attribution</a>}
    {showCoordinates && <>
      <div className="form-columns">
        <Field label="Latitude">{id => <input id={id} type="number" inputMode="decimal" step="any" min="-90" max="90"
          disabled={!!busy} value={value.latitude} onChange={e => onChange({ ...value, latitude: e.target.value, verified: false })} />}</Field>
        <Field label="Longitude">{id => <input id={id} type="number" inputMode="decimal" step="any" min="-180" max="180"
          disabled={!!busy} value={value.longitude} onChange={e => onChange({ ...value, longitude: e.target.value, verified: false })} />}</Field>
      </div>
      <div className="action-row">
        <Button variant="secondary" onClick={() => onChange({ ...value, verified: true })} disabled={!point || !value.address.trim() || !!busy}>
          <CheckCircle2 size={16} aria-hidden />Verify coordinates</Button>
        <Button variant="quiet" disabled={!!busy} onClick={() => onChange({ ...value, latitude: '', longitude: '', verified: false })}>Clear coordinates</Button>
      </div>
    </>}
    <span className={'badge ' + (value.verified ? 'success' : 'neutral')}>
      <MapPin size={14} aria-hidden />{value.verified && point
        ? 'Verified coordinates · ' + point.latitude.toFixed(5) + ', ' + point.longitude.toFixed(5)
        : value.latitude || value.longitude ? 'Coordinates need verification' : 'Address only'}
    </span>
  </div>
}
