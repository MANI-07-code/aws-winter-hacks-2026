export function LocationLink({ latitude, longitude, label }: {
  latitude?: number | null; longitude?: number | null; label: string
}) {
  if (latitude == null || longitude == null) return <>{label}</>
  const query = encodeURIComponent(latitude + ',' + longitude)
  return <a className="text-link" href={'https://www.google.com/maps/search/?api=1&query=' + query}
    target="_blank" rel="noopener noreferrer" aria-label={label + ' (opens in a new tab)'}>{label}</a>
}
