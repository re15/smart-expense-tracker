const moneyFormats = new Map();

/** 1234.5 -> "€1,234.50". Cached per currency because Intl formatters are expensive to build. */
export function money(value, currency = 'EUR', { sign = false, compact = false } = {}) {
  if (value === null || value === undefined) return '—';
  const key = `${currency}|${sign}|${compact}`;
  if (!moneyFormats.has(key)) {
    moneyFormats.set(key, new Intl.NumberFormat(undefined, {
      style: 'currency', currency, signDisplay: sign ? 'exceptZero' : 'auto',
      notation: compact ? 'compact' : 'standard', maximumFractionDigits: compact ? 1 : 2,
    }));
  }
  return moneyFormats.get(key).format(Number(value));
}

export const signed = (t) => (t.type === 'INCOME' ? Number(t.amount) : -Number(t.amount));
export const signedBase = (t) => (t.type === 'INCOME' ? Number(t.amountBase) : -Number(t.amountBase));

const monthFormat = new Intl.DateTimeFormat(undefined, { month: 'long', year: 'numeric' });
const shortMonth = new Intl.DateTimeFormat(undefined, { month: 'short' });
const dayFormat = new Intl.DateTimeFormat(undefined, { day: 'numeric', month: 'short', year: 'numeric' });

export const currentMonth = () => new Date().toISOString().slice(0, 7);
export const formatMonth = (ym) => monthFormat.format(new Date(`${ym}-01T00:00:00`));
export const formatShortMonth = (ym) => shortMonth.format(new Date(`${ym}-01T00:00:00`));
export const formatDate = (iso) => dayFormat.format(new Date(`${iso}T00:00:00`));

export function shiftMonth(ym, delta) {
  const [y, m] = ym.split('-').map(Number);
  const d = new Date(Date.UTC(y, m - 1 + delta, 1));
  return d.toISOString().slice(0, 7);
}

export function monthRange(ym) {
  const [y, m] = ym.split('-').map(Number);
  const last = new Date(Date.UTC(y, m, 0)).getUTCDate();
  return { from: `${ym}-01`, to: `${ym}-${String(last).padStart(2, '0')}` };
}

/** "+12.3%" change vs a previous value, or null when there's nothing to compare. */
export function change(current, previous) {
  const c = Number(current);
  const p = Number(previous);
  if (!p) return null;
  return ((c - p) / p) * 100;
}

export function download(blob, filename) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}
