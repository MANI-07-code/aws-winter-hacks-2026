import { ArrowRight } from 'lucide-react'
import type { Transfer, TransferStatus } from '../types/api'
import { dateLabel, labels } from '../utils/domain'

const stages: TransferStatus[] = ['PROPOSED', 'INITIATED', 'IN_TRANSIT', 'DELIVERED']
export function TransferRoute({ donor, recipient, blankets }: { donor: string; recipient: string; blankets: number }) {
  return <div className="transfer-route" aria-label={donor + ' to ' + recipient + ', ' + blankets + ' blankets'}>
    <div className="route-site"><small>Donor</small><strong>{donor}</strong></div>
    <span className="route-arrow"><ArrowRight size={22} aria-hidden />{blankets} {blankets === 1 ? 'blanket' : 'blankets'}</span>
    <div className="route-site"><small>Recipient</small><strong>{recipient}</strong></div>
  </div>
}

export function Lifecycle({ status }: { status: TransferStatus }) {
  const current = stages.indexOf(status)
  return <ol className="lifecycle" aria-label="Transfer lifecycle">{stages.map((stage, index) =>
    <li key={stage} aria-current={index === current ? 'step' : undefined}
      className={index === current ? 'current' : index < current ? 'done' : ''}>{labels[stage]}</li>)}</ol>
}

export function Approvals({ transfer }: { transfer: Transfer }) {
  return <ul className="hint grid grid-cols-1 min-[540px]:grid-cols-3 gap-2">
    <li>Donor: {transfer.donorAcceptedAt ? 'Accepted' : 'Awaiting acceptance'}</li>
    <li>Recipient: {transfer.recipientAcceptedAt ? 'Accepted' : 'Awaiting acceptance'}</li>
    {(transfer.status === 'IN_TRANSIT' || transfer.status === 'DELIVERED') &&
      <li>Dispatched {transfer.dispatchedAt ? dateLabel(transfer.dispatchedAt) : 'time unavailable'}</li>}
    {transfer.status === 'DELIVERED' &&
      <li>Delivered {transfer.deliveredAt ? dateLabel(transfer.deliveredAt) : 'time unavailable'}</li>}
    <li>Transport: {transfer.transportationConfirmed ? 'Confirmed' : 'Awaiting confirmation'}</li>
  </ul>
}
