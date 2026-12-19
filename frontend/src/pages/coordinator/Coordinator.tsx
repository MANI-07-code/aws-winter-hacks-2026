import { useState } from 'react'
import type { FormEvent } from 'react'
import { BedDouble, CheckCircle2, Home, PackageOpen, RefreshCw, Truck } from 'lucide-react'
import { Link } from 'react-router-dom'
import { useAuth } from '../../context/Auth'
import { api } from '../../api/client'
import { fromLocation, locationInput, LocationPicker } from '../../components/LocationPicker'
import { Approvals, Lifecycle, TransferRoute } from '../../components/TransferView'
import { Button, Card, ConfirmDialog, Empty, Field, Heading, Loading, Notice, Problem, Status } from '../../components/ui'
import { useAction, useLoad } from '../../hooks/requests'
import type { AllocationItem, Inventory, Shelter, TransferAction, TransferItem } from '../../types/api'
import { LocationLink } from '../../components/LocationLink'
import { dateLabel, shortId, transferAction, wholeNumber } from '../../utils/domain'
import { Stat } from '../outreach/Overview'

async function coordinatorData(signal: AbortSignal) {
  const [shelter, allocations, transfers] = await Promise.all([api.myShelter(signal), api.allocations(signal), api.transfers(signal)])
  const inventory = shelter ? await api.inventory(shelter.id, signal) : null
  return { shelter, inventory, allocations, transfers }
}

export function CoordinatorDashboard() {
  const { profile } = useAuth()
  const query = useLoad(coordinatorData)
  const data = query.data
  return <>
    <Heading title="Coordinator dashboard" subtitle={profile ? 'Welcome, ' + profile.displayName + '.' : undefined}
      action={<Button variant="secondary" onClick={query.reload} disabled={query.loading}><RefreshCw size={16} aria-hidden />Refresh</Button>} />
    <div className="flow"><Problem error={query.error} retry={query.reload} />{query.loading && <Loading />}
      {data && !data.shelter && <NoShelter />}
      {data?.shelter && <>
        <section className="hero"><div><h2>{data.shelter.name}</h2><p><LocationLink {...data.shelter} label={data.shelter.location} /></p></div>
          <Link className="button secondary" to="/coordinator/shelter"><Home size={16} aria-hidden />My shelter</Link></section>
        {data.inventory ? <InventorySummary inventory={data.inventory} /> : <Card><Empty title="Inventory not entered" detail="Add physical bed and blanket totals to make capacity visible."
          action={<Link to="/coordinator/inventory" className="button primary">Set up inventory</Link>} /></Card>}
        <div className="stats">
          <Stat icon={CheckCircle2} label="Allocations awaiting your approval" value={data.allocations.filter(canAccept).length} />
          <Stat icon={Truck} label="Incoming transfers in progress" value={data.transfers.filter(row => row.transfer.recipientId === data.shelter?.id && ongoing(row)).length} />
          <Stat icon={PackageOpen} label="Outgoing transfers in progress" value={data.transfers.filter(row => row.transfer.donorId === data.shelter?.id && ongoing(row)).length} />
        </div>
        <div className="action-row"><Link className="button primary" to="/coordinator/allocations">Review allocation requests</Link>
          <Link className="button secondary" to="/coordinator/transfers">Track resource transfers</Link></div>
      </>}
    </div>
  </>
}

const ongoing = ({ transfer }: TransferItem) => transfer.status !== 'DELIVERED' && transfer.status !== 'REJECTED'
const canAccept = (item: AllocationItem) => item.planStatus === 'PROPOSED' && !item.allocation.acceptedAt
const NoShelter = () => <Card><Empty title="No shelter assigned"
  detail="Ask an administrator to assign you a shelter. You can set up its inventory once it is assigned." /></Card>

export function ShelterPage() {
  const query = useLoad(api.myShelter)
  const [saved, setSaved] = useState(false)
  return <>
    <Heading title="My shelter" subtitle="Manage the assigned shelter’s address, facilities, and wheelchair accessibility." />
    <div className="flow max-w-4xl"><Problem error={query.error} retry={query.reload} />
      {query.loading && <Loading />}{saved && <Notice tone="success">Shelter information saved.</Notice>}
      {query.data === null && <NoShelter />}
      {query.data && <><p><LocationLink {...query.data} label={query.data.location} />
        {query.data.updatedAt && <span className="hint"> · Updated {dateLabel(query.data.updatedAt)}</span>}</p>
        <ShelterForm shelter={query.data} key={query.data.id} onSaved={() => { setSaved(true); query.reload() }} /></>}
    </div>
  </>
}

function ShelterForm({ shelter, onSaved }: { shelter: Shelter; onSaved: () => void }) {
  const [name, setName] = useState(shelter.name)
  const [location, setLocation] = useState(fromLocation(shelter))
  const [water, setWater] = useState(shelter.hasWater)
  const [toilets, setToilets] = useState(shelter.hasToilets)
  const [access, setAccess] = useState(shelter.wheelchairAccessible)
  const [validation, setValidation] = useState('')
  const action = useAction()
  function save(event: FormEvent) {
    event.preventDefault()
    setValidation('')
    if ((location.latitude || location.longitude) && !location.verified) {
      setValidation('Verify both coordinates or clear them before saving.'); return
    }
    if (!name.trim() || !location.address.trim()) { setValidation('Enter the shelter name and address.'); return }
    void action.run(async () => {
      await api.saveShelter({ name: name.trim(), ...locationInput(location), hasWater: water, hasToilets: toilets,
        wheelchairAccessible: access }, shelter.id)
      onSaved()
    })
  }
  return <Card><form className="form-stack" onSubmit={save}>
    <h2>Shelter information</h2>
    <Field label="Shelter name">{id => <input id={id} required maxLength={255} value={name} onChange={e => setName(e.target.value)} />}</Field>
    <LocationPicker value={location} onChange={setLocation} maxLength={255} />
    <fieldset><legend className="field-legend mb-1">Facilities</legend>
      <label className="checkbox"><input type="checkbox" checked={water} onChange={e => setWater(e.target.checked)} />Drinking water available</label>
      <label className="checkbox"><input type="checkbox" checked={toilets} onChange={e => setToilets(e.target.checked)} />Functional toilets available</label>
      <label className="checkbox"><input type="checkbox" checked={access} onChange={e => setAccess(e.target.checked)} />Wheelchair accessible</label>
    </fieldset>
    {validation && <Notice tone="error">{validation}</Notice>}<Problem error={action.error} />
    <div><Button type="submit" busy={action.busy}>Save shelter information</Button></div>
  </form></Card>
}

export function InventoryPage() {
  const query = useLoad(coordinatorData)
  const [saved, setSaved] = useState(false)
  return <>
    <Heading title="Inventory" subtitle="Update physical stock. Reservations and transfer holds are calculated by the backend." />
    <div className="flow"><Problem error={query.error} retry={query.reload} />{query.loading && <Loading />}
      {saved && <Notice tone="success">Inventory saved.</Notice>}
      {query.data && !query.data.shelter && <NoShelter />}
      {query.data?.shelter && <>
        {query.data.inventory && <InventorySummary inventory={query.data.inventory} />}
        <InventoryForm shelter={query.data.shelter} inventory={query.data.inventory}
          key={query.data.inventory?.updatedAt ?? 'new'} saved={() => { setSaved(true); query.reload() }} />
      </>}
    </div>
  </>
}

function InventorySummary({ inventory }: { inventory: Inventory }) {
  return <div className="flow">
    <div className="stats"><Stat icon={BedDouble} label="Available beds" value={inventory.availableBeds} />
      <Stat icon={PackageOpen} label="Available blankets" value={inventory.availableBlankets} />
      <Stat icon={CheckCircle2} label="Usable capacity" value={inventory.usableCapacity} /></div>
    <Card><div className="section-heading"><h2>Physical stock and commitments</h2><span className="hint">Updated {dateLabel(inventory.updatedAt)}</span></div>
      <dl className="grid grid-cols-2 gap-4 md:grid-cols-3">
        {([['Physical beds', inventory.beds], ['Physical blankets', inventory.blankets], ['Reserved beds', inventory.reservedBeds],
          ['Beds awaiting approval', inventory.protectedBeds], ['Blankets awaiting accommodation approval', inventory.protectedBlankets],
          ['Surplus awaiting transfer approval', inventory.protectedSurplus],
          ['Pending bed commitments', inventory.pendingBeds], ['Outgoing blanket holds', inventory.outgoingHeld],
          ['Transferable blankets', inventory.transferableBlankets]] as const).map(([label, value]) =>
          <div key={label}><dt className="hint">{label}</dt><dd className="text-lg font-bold">{value}</dd></div>)}
      </dl></Card>
  </div>
}

function InventoryForm({ shelter, inventory, saved }: { shelter: Shelter; inventory: Inventory | null; saved: () => void }) {
  const [beds, setBeds] = useState(inventory ? String(inventory.beds) : '')
  const [blankets, setBlankets] = useState(inventory ? String(inventory.blankets) : '')
  const action = useAction()
  const bedCount = wholeNumber(beds)
  const blanketCount = wholeNumber(blankets)
  return <Card className="max-w-3xl"><form className="form-stack" onSubmit={event => {
    event.preventDefault()
    if (bedCount !== null && blanketCount !== null) void action.run(async () => {
      await api.saveInventory(shelter.id, { beds: bedCount, blankets: blanketCount }, !!inventory); saved()
    })
  }}>
    <h2>{inventory ? 'Update physical stock' : 'Set up physical stock'}</h2>
    <div className="form-columns">
      <Field label="Physical beds">{id => <input id={id} required type="number" min={0} step={1} value={beds} onChange={e => setBeds(e.target.value)} />}</Field>
      <Field label="Physical blankets">{id => <input id={id} required type="number" min={0} step={1} value={blankets} onChange={e => setBlankets(e.target.value)} />}</Field>
    </div>
    <Problem error={action.error} />
    <div><Button type="submit" busy={action.busy} disabled={bedCount === null || blanketCount === null}>Save inventory</Button></div>
  </form></Card>
}

export function AllocationsPage() {
  const query = useLoad(coordinatorData)
  const [selected, setSelected] = useState<AllocationItem | null>(null)
  const [saved, setSaved] = useState(false)
  const action = useAction()
  return <>
    <Heading title="Allocation requests" subtitle="Accept placements independently of transfers. Beds are reserved immediately. Pending places need incoming blankets."
      action={<Button variant="secondary" disabled={query.loading} onClick={query.reload}><RefreshCw size={16} aria-hidden />Refresh</Button>} />
    <div className="flow"><Problem error={query.error} retry={query.reload} />{query.loading && <Loading />}
      {saved && <Notice tone="success">Allocation acceptance recorded.</Notice>}
      {query.data && !query.data.shelter && <NoShelter />}
      {query.data?.shelter && !query.data.allocations.length && <Card><Empty title="No allocations assigned" detail="New recommendations involving your shelter will appear here." /></Card>}
      {query.data?.shelter && query.data.allocations.map(item => <Card key={item.allocation.allocationId}>
        <div className="section-heading"><h2>{item.allocation.people} people projected</h2><Status status={item.planStatus} /></div>
        <p className="hint">Plan {shortId(item.planId)}{item.allocation.wheelchairUsers > 0 && <> · {item.allocation.wheelchairUsers} wheelchair users</>}</p>
        <p className="hint my-2">{item.allocation.committed
          ? <>{item.allocation.reservedBeds} resource-backed{item.allocation.pendingBeds > 0 && <> · {item.allocation.pendingBeds} pending</>}
              {item.allocation.acceptedAt && <><br />Approved {dateLabel(item.allocation.acceptedAt)}</>}</>
          : item.allocation.acceptedAt ? 'Conditional approval recorded' : 'Awaiting coordinator approval'}</p>
        {canAccept(item) && item.allocation.shelterId === query.data?.shelter?.id
          ? <Button onClick={() => { setSaved(false); action.clear(); setSelected(item) }}>Accept allocation</Button>
          : null}
      </Card>)}
    </div>
    {selected && <ConfirmDialog title="Accept this allocation?" detail={'Reserve beds and protect available blankets for ' + selected.allocation.people + ' people.'}
      confirmLabel="Confirm allocation acceptance" busy={action.busy} error={action.error}
      close={() => { setSelected(null); query.reload() }}
      confirm={() => void action.run(async () => { await api.acceptAllocation(selected.allocation.allocationId); setSelected(null); setSaved(true); query.reload() })} />}
  </>
}

const transferLabels: Record<TransferAction, { button: string; detail: string; confirmation: string }> = {
  'accept-incoming': { button: 'Accept incoming transfer', detail: 'Confirm your shelter can receive these blankets.', confirmation: 'Confirm incoming acceptance' },
  'accept-outgoing': { button: 'Accept outgoing transfer', detail: 'Confirm your shelter can send these blankets and transportation is available.', confirmation: 'Confirm outgoing acceptance' },
  dispatch: { button: 'Dispatch blankets', detail: 'Record dispatch only when the blankets have physically left your shelter.', confirmation: 'Confirm dispatch' },
  deliver: { button: 'Confirm delivery', detail: 'Confirm only after your shelter has received the blankets. The backend will reconcile reservations.', confirmation: 'Record delivery' },
}

export function TransfersPage() {
  const query = useLoad(coordinatorData)
  const [selected, setSelected] = useState<{ item: TransferItem; step: TransferAction } | null>(null)
  const [transport, setTransport] = useState(false)
  const [saved, setSaved] = useState(false)
  const action = useAction()
  const shelter = query.data?.shelter
  return <>
    <Heading title="Resource transfers" subtitle="Both transfer approvals and transport confirmation allow dispatch, even while accommodation approvals are outstanding."
      action={<Button variant="secondary" onClick={query.reload} disabled={query.loading}><RefreshCw size={16} aria-hidden />Refresh</Button>} />
    <div className="flow"><Problem error={query.error} retry={query.reload} />{query.loading && <Loading />}
      {saved && <Notice tone="success">Transfer updated.</Notice>}
      {query.data && !shelter && <NoShelter />}
      {shelter && !query.data?.transfers.length && <Card><Empty title="No transfers yet" detail="Transfers involving your shelter appear as recommendations are generated." /></Card>}
      {shelter && query.data?.transfers.map(item => {
        const transfer = item.transfer
        const incoming = transfer.recipientId === shelter.id
        const other = incoming ? transfer.donorName ?? 'Donor shelter' : transfer.recipientName ?? 'Recipient shelter'
        const step = transferAction(transfer, item.planStatus, shelter.id)
        return <Card key={transfer.transferId}>
          <div className="section-heading"><div><h2>{incoming ? 'Incoming blankets' : 'Outgoing blankets'}</h2>
            <p className="hint mt-1">Plan {shortId(item.planId)}</p></div><Status status={transfer.status} /></div>
          <TransferRoute donor={incoming ? other : shelter.name} recipient={incoming ? shelter.name : other} blankets={transfer.blankets} />
          <Lifecycle status={transfer.status} /><Approvals transfer={transfer} />
          {step && <div className="mt-3"><Button onClick={() => { action.clear(); setTransport(false); setSaved(false); setSelected({ item, step }) }}>
            {transferLabels[step].button}</Button></div>}
        </Card>
      })}
    </div>
    {selected && <ConfirmDialog title={transferLabels[selected.step].button + '?'} detail={transferLabels[selected.step].detail}
      confirmLabel={transferLabels[selected.step].confirmation} error={action.error} busy={action.busy}
      disabled={selected.step === 'accept-outgoing' && !transport} close={() => { setSelected(null); query.reload() }}
      confirm={() => void action.run(async () => {
        await api.transferAction(selected.item.transfer.transferId, selected.step); setSelected(null); setSaved(true); query.reload()
      })}>
      {selected.step === 'accept-outgoing' && <label className="checkbox"><input type="checkbox" checked={transport}
        onChange={e => setTransport(e.target.checked)} />Transportation is available for this transfer.</label>}
    </ConfirmDialog>}
  </>
}
