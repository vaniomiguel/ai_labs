const euros = new Intl.NumberFormat('pt-PT', { style: 'currency', currency: 'EUR' });

export function money(value: string | null) {
  if (!value) return '—';
  const [whole, fraction] = value.split('.');
  return euros.formatToParts(BigInt(whole ?? '0')).map(part =>
    part.type === 'fraction' ? (fraction ?? '').padEnd(2, '0') : part.value
  ).join('');
}

export function dateLabel(iso: string | null) {
  if (!iso) return '—';
  return iso.split('-').reverse().join('/');
}
