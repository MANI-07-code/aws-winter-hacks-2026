import { useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowLeft, ClipboardPenLine, Sparkles } from 'lucide-react'
import { Link, useNavigate } from 'react-router-dom'
import { api } from '../../api/client'
import { Button, Card, Field, Heading, Notice, Problem } from '../../components/ui'
import { emptyLocation, locationInput, LocationPicker } from '../../components/LocationPicker'
import type { LocationValue } from '../../components/LocationPicker'
import { useAction } from '../../hooks/requests'
import type { DraftField, Extraction, RequestInput } from '../../types/api'
import { wholeNumber } from '../../utils/domain'

export const fieldNames: Record<DraftField, string> = {
  totalPeople: 'Total people', elderlyCount: 'Elderly people', wheelchairUsers: 'Wheelchair users', location: 'Location',
}
const feedback = {
  MISSING: 'Provide this information.', AMBIGUOUS: 'Check the description for conflicting or uncertain information.',
  OUT_OF_RANGE: 'Provide a valid number.', EXCEEDS_TOTAL: 'Check this count against the total.',
  UNVERIFIED: 'Confirm this information manually.',
}
export type Counts = Record<Exclude<DraftField, 'location'>, string>
const blank: Counts = { totalPeople: '', elderlyCount: '', wheelchairUsers: '' }
export const draftCounts = (draft: Extraction): Counts => ({
  totalPeople: draft.totalPeople === null ? '' : String(draft.totalPeople),
  elderlyCount: draft.elderlyCount === null ? '' : String(draft.elderlyCount),
  wheelchairUsers: draft.wheelchairUsers === null ? '' : String(draft.wheelchairUsers),
})
export function checkCounts(counts: Counts) {
  const totalPeople = wholeNumber(counts.totalPeople, 1)
  const elderlyCount = wholeNumber(counts.elderlyCount)
  const wheelchairUsers = wholeNumber(counts.wheelchairUsers)
  if (totalPeople === null || elderlyCount === null || wheelchairUsers === null) return null
  if (elderlyCount > totalPeople || wheelchairUsers > totalPeople) return null
  return { totalPeople, elderlyCount, wheelchairUsers }
}

export function NewRequest() {
  const navigate = useNavigate()
  const [mode, setMode] = useState<'manual' | 'ai'>('manual')
  const [description, setDescription] = useState('')
  const [draft, setDraft] = useState<Extraction | null>(null)
  const [counts, setCounts] = useState<Counts>(blank)
  const [location, setLocation] = useState<LocationValue>(emptyLocation)
  const [vehicles, setVehicles] = useState('')
  const [notes, setNotes] = useState('')
  const [reviewed, setReviewed] = useState(false)
  const [validation, setValidation] = useState('')
  const extracting = useAction()
  const saving = useAction()

  function extract() {
    void extracting.run(async () => {
      const response = await api.extract(description.trim())
      setDraft(response); setReviewed(false); setCounts(draftCounts(response))
      setLocation({ ...emptyLocation, address: response.location || '' }); setValidation('')
    })
  }

  function submit(event: FormEvent) {
    event.preventDefault()
    if (extracting.busy) return
    setValidation('')
    const parsed = checkCounts(counts)
    if (!parsed) { setValidation('Enter all three counts as whole numbers. The total must be positive and each subgroup must be no greater than the total.'); return }
    if (!location.address.trim()) { setValidation('Enter an assistance location.'); return }
    if ((location.latitude || location.longitude) && !location.verified) {
      setValidation('Verify the coordinate pair or clear it to submit an address only.'); return
    }
    if (draft && !reviewed) { setValidation('Review and confirm the extracted details before submitting.'); return }
    const vehicleCount = vehicles.trim() ? wholeNumber(vehicles) : undefined
    if (vehicleCount === null) { setValidation('Enter a valid vehicle count.'); return }
    const body: RequestInput = { ...parsed, ...locationInput(location), availableVehicles: vehicleCount,
      additionalNotes: notes.trim() || undefined }
    void saving.run(async () => {
      const created = await api.createRequest(body)
      navigate('/outreach/requests/' + created.id, { state: { created: true } })
    })
  }

  return <>
    <Heading title="New assistance request" subtitle="Record how many people need shelter and verify where assistance is needed."
      before={<Link to="/outreach/requests" className="text-link small inline-flex gap-1 items-center mb-3"><ArrowLeft size={15} aria-hidden /> My assistance requests</Link>} />
    <div className="flow max-w-4xl">
      <div className="segmentation" aria-label="Request entry method">
        <Button variant="quiet" aria-pressed={mode === 'manual'} onClick={() => setMode('manual')}><ClipboardPenLine size={16} aria-hidden />Manual entry</Button>
        <Button variant="quiet" aria-pressed={mode === 'ai'} onClick={() => setMode('ai')}><Sparkles size={16} aria-hidden />AI-assisted entry</Button>
      </div>
      {mode === 'ai' && <Card><div className="form-stack">
        <h2>Describe the assistance needed</h2>
        <p className="hint">Use aggregate counts and a public site name. Leave out names, phone numbers, and personal or medical details.</p>
        <Field label="Assistance description">{id => <textarea id={id} value={description} maxLength={2000}
          placeholder="Describe the situation and where shelter is needed" onChange={event => setDescription(event.target.value)} />}</Field>
        <div className="flex justify-between flex-wrap gap-2 items-center">
          <span className="hint">{description.length} / 2,000 characters</span>
          <Button onClick={extract} busy={extracting.busy} disabled={!description.trim() || saving.busy}><Sparkles size={16} aria-hidden />Extract assistance details</Button>
        </div>
        <Problem error={extracting.error} />
        {extracting.error && <Button variant="secondary" className="justify-self-start" onClick={() => setMode('manual')}>Continue with manual entry</Button>}
      </div></Card>}
      <form noValidate onSubmit={submit} className="flow">
        <Card><div className="form-stack">
          <div className="section-heading mb-0"><h2>{draft ? 'Review extracted details' : 'People requiring shelter'}</h2>
            {draft && <span className="badge teal"><Sparkles size={14} aria-hidden />{draft.provider === 'MOCK' ? 'Simulated extraction' : 'Amazon Bedrock draft'}</span>}</div>
          {draft && <Notice>Review these values and fill in any missing information before submitting.</Notice>}
          {draft && (draft.clarifications.length > 0 || draft.missingFields.length > 0) &&
            <ul className="hint list-disc pl-5" aria-label="Fields to review">{draft.missingFields.map(field => {
              const clarification = draft.clarifications.find(item => item.field === field)
              return <li key={field}>{fieldNames[field]}: {clarification ? feedback[clarification.code] : 'Provide this information.'}</li>
            })}</ul>}
          <div className="form-columns three">
            {(Object.keys(blank) as Array<keyof Counts>).map(field => <Field key={field} label={fieldNames[field]}>{id =>
              <input id={id} required type="number" inputMode="numeric" min={field === 'totalPeople' ? 1 : 0} step="1"
                value={counts[field]} onChange={e => { setCounts({ ...counts, [field]: e.target.value }); setReviewed(false) }} />}
            </Field>)}
          </div>
          <p className="hint">A person can be counted in both subgroups. Enter 0 only when there are none in that subgroup.</p>
        </div></Card>
        <Card><div className="form-stack"><h2>Assistance location</h2>
          <LocationPicker value={location} onChange={value => { setLocation(value); setReviewed(false) }} />
        </div></Card>
        <Card><details><summary className="font-semibold cursor-pointer">Optional request details</summary>
          <div className="form-stack mt-4">
            <Field label="Available vehicles">{id => <input id={id} type="number" min="0" step="1" value={vehicles} onChange={e => setVehicles(e.target.value)} />}</Field>
            <Field label="Additional notes">{id => <textarea id={id} maxLength={2000} value={notes} onChange={e => setNotes(e.target.value)} />}</Field>
          </div>
        </details></Card>
        {draft && <label className="checkbox"><input type="checkbox" checked={reviewed} onChange={e => setReviewed(e.target.checked)} />
          I reviewed and confirm these assistance details.</label>}
        {validation && <Notice tone="error">{validation}</Notice>}
        <Problem error={saving.error} />
        <div className="action-row"><Button type="submit" busy={saving.busy} disabled={extracting.busy}>Create assistance request</Button>
          <Link to="/outreach/requests" className="button secondary">Cancel</Link></div>
      </form>
    </div>
  </>
}
