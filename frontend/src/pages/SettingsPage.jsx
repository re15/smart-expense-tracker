import { useState } from 'react';
import { api, qs } from '../api.js';
import { useAuth } from '../auth.jsx';
import Alert from '../components/Alert.jsx';
import { money } from '../format.js';
import { useCurrencies } from '../hooks.js';

function Converter({ base }) {
  const currencies = useCurrencies();
  const [form, setForm] = useState({ amount: 100, from: 'USD', to: base, date: new Date().toISOString().slice(0, 10) });
  const [result, setResult] = useState(null);
  const [error, setError] = useState(null);
  const convert = async (e) => {
    e.preventDefault();
    setError(null);
    try {
      setResult(await api(`/api/fx/convert?${qs(form)}`));
    } catch (err) {
      setError(err);
      setResult(null);
    }
  };
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value });
  return (
    <form className="card stack" onSubmit={convert}>
      <h3>Currency converter</h3>
      <p className="muted small">European Central Bank reference rates via the free Frankfurter API. Historical dates work too.</p>
      <div className="grid-form">
        <label>Amount<input type="number" min="0.01" step="0.01" value={form.amount} onChange={set('amount')} required /></label>
        <label>From<select value={form.from} onChange={set('from')}>{Object.keys(currencies).map((c) => <option key={c}>{c}</option>)}</select></label>
        <label>To<select value={form.to} onChange={set('to')}>{Object.keys(currencies).map((c) => <option key={c}>{c}</option>)}</select></label>
        <label>On<input type="date" value={form.date} onChange={set('date')} max={new Date().toISOString().slice(0, 10)} /></label>
        <div className="align-end"><button className="btn btn-primary">Convert</button></div>
      </div>
      <Alert error={error} />
      {result && (
        <p className="conversion"><strong>{money(result.amount, result.from)}</strong> = <strong>{money(result.converted, result.to)}</strong>
          <span className="muted small"> · 1 {result.from} = {Number(result.rate).toFixed(4)} {result.to} on {result.date}</span></p>
      )}
    </form>
  );
}

export default function SettingsPage() {
  const { user, setUser } = useAuth();
  const currencies = useCurrencies();
  const [form, setForm] = useState({ displayName: user.displayName, baseCurrency: user.baseCurrency, emailAlerts: user.emailAlerts });
  const [error, setError] = useState(null);
  const [notice, setNotice] = useState(null);
  const [busy, setBusy] = useState(false);

  const save = async (e) => {
    e.preventDefault();
    if (form.baseCurrency !== user.baseCurrency && !window.confirm(
      `Switch to ${form.baseCurrency}? Every transaction is re-converted at its own date's rate and budget limits at today's rate.`)) return;
    setBusy(true); setError(null); setNotice(null);
    try {
      setUser(await api('/api/auth/me', { method: 'PATCH', body: form }));
      setNotice('Settings saved.');
    } catch (err) {
      setError(err);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="stack-lg narrow">
      <h1>Settings</h1>
      <form className="card stack" onSubmit={save}>
        <label>Name<input value={form.displayName} onChange={(e) => setForm({ ...form, displayName: e.target.value })} required maxLength={100} /></label>
        <label>Main currency
          <select value={form.baseCurrency} onChange={(e) => setForm({ ...form, baseCurrency: e.target.value })}>
            {Object.entries(currencies).map(([code, name]) => <option key={code} value={code}>{code}: {name}</option>)}
          </select>
          <span className="muted small">Totals, budgets and reports use this currency.</span>
        </label>
        <label className="checkbox"><input type="checkbox" checked={form.emailAlerts} onChange={(e) => setForm({ ...form, emailAlerts: e.target.checked })} />
          Email me when a budget reaches 80% or 100% (needs SMTP set up on the server)</label>
        <Alert error={error} />
        {notice && <Alert kind="success">{notice}</Alert>}
        <div className="row-end"><button className="btn btn-primary" disabled={busy}>{busy ? 'Saving…' : 'Save settings'}</button></div>
      </form>
      <Converter base={user.baseCurrency} />
    </div>
  );
}
