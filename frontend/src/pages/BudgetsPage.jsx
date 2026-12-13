import { useCallback, useEffect, useState } from 'react';
import { api } from '../api.js';
import { useAuth } from '../auth.jsx';
import Alert from '../components/Alert.jsx';
import BudgetMeter from '../components/BudgetMeter.jsx';
import FieldError from '../components/FieldError.jsx';
import MonthPicker from '../components/MonthPicker.jsx';
import { currentMonth, formatMonth, money } from '../format.js';
import { useCategories } from '../hooks.js';

export default function BudgetsPage() {
  const { user } = useAuth();
  const cur = user.baseCurrency;
  const [month, setMonth] = useState(currentMonth());
  const [data, setData] = useState(null);
  const [alerts, setAlerts] = useState(null);
  const [categories] = useCategories();
  const [form, setForm] = useState({ categoryId: '', monthlyLimit: '' });
  const [editing, setEditing] = useState(null);
  const [error, setError] = useState(null);

  const load = useCallback(() => {
    api(`/api/budgets?month=${month}`).then(setData).catch(setError);
    api('/api/alerts').then(setAlerts).catch(() => {});
  }, [month]);
  useEffect(() => { load(); }, [load]);
  useEffect(() => { api('/api/alerts/read', { method: 'POST' }).catch(() => {}); }, []);

  const used = new Set(data?.budgets.map((b) => b.categoryId ?? 'all'));
  const available = categories.filter((c) => c.kind === 'EXPENSE' && !used.has(c.id));

  const create = async (e) => {
    e.preventDefault();
    setError(null);
    try {
      await api('/api/budgets', { method: 'POST', body: {
        categoryId: form.categoryId === 'all' ? null : Number(form.categoryId), monthlyLimit: Number(form.monthlyLimit) } });
      setForm({ categoryId: '', monthlyLimit: '' });
      load();
    } catch (err) {
      setError(err);
    }
  };

  const save = async (b) => {
    try {
      await api(`/api/budgets/${b.id}`, { method: 'PUT', body: { categoryId: b.categoryId, monthlyLimit: Number(editing.limit) } });
      setEditing(null);
      load();
    } catch (err) {
      setError(err);
    }
  };

  const remove = async (b) => {
    if (!window.confirm(`Remove the ${b.name} budget?`)) return;
    await api(`/api/budgets/${b.id}`, { method: 'DELETE' }).catch(setError);
    load();
  };

  return (
    <div className="stack-lg">
      <div className="page-head">
        <div>
          <h1>Budgets</h1>
          <p className="muted small">Monthly limits in {cur}. You'll get an alert at 80% and 100%
            {user.emailAlerts ? ' (by email too, if the server has email set up)' : ''}.</p>
        </div>
        <MonthPicker value={month} onChange={setMonth} />
      </div>
      <Alert error={error} />

      {data && data.daysElapsed > 0 && data.daysElapsed < data.daysInMonth && (
        <p className="muted small">Day {data.daysElapsed} of {data.daysInMonth}. “Expected by month end” adds what you usually spend
          in the rest of the month (based on the last 3 months) to what you've spent so far.</p>
      )}

      <div className="budget-grid">
        {data?.budgets.map((b) => (
          <section key={b.id} className="card stack">
            <BudgetMeter budget={b} currency={cur} />
            {editing?.id === b.id ? (
              <div className="row">
                <input type="number" min="1" step="1" value={editing.limit} aria-label="Monthly limit"
                       onChange={(e) => setEditing({ ...editing, limit: e.target.value })} />
                <button className="btn btn-primary btn-small" onClick={() => save(b)}>Save</button>
                <button className="btn btn-ghost btn-small" onClick={() => setEditing(null)}>Cancel</button>
              </div>
            ) : (
              <div className="row-end">
                <button className="btn btn-ghost btn-small" onClick={() => setEditing({ id: b.id, limit: b.monthlyLimit })}>Change limit</button>
                <button className="btn btn-ghost btn-small" onClick={() => remove(b)}>Remove</button>
              </div>
            )}
          </section>
        ))}
      </div>
      {data?.budgets.length === 0 && <div className="card empty"><p>No budgets yet. Add one below.</p></div>}

      <form className="card stack" onSubmit={create}>
        <h3>Add a budget</h3>
        <div className="grid-form">
          <label>For
            <select value={form.categoryId} onChange={(e) => setForm({ ...form, categoryId: e.target.value })} required>
              <option value="">— choose —</option>
              {!used.has('all') && <option value="all">📊 All spending</option>}
              {available.map((c) => <option key={c.id} value={c.id}>{c.icon} {c.name}</option>)}
            </select>
          </label>
          <label>Monthly limit ({cur})
            <input type="number" min="1" step="1" value={form.monthlyLimit} required
                   onChange={(e) => setForm({ ...form, monthlyLimit: e.target.value })} />
            <FieldError error={error} field="monthlyLimit" />
          </label>
          <div className="align-end"><button className="btn btn-primary">Add budget</button></div>
        </div>
      </form>

      <section className="card">
        <h3>Alert history</h3>
        {alerts?.alerts.length === 0 && <p className="muted">No alerts yet.</p>}
        <ul className="list">
          {alerts?.alerts.map((a) => (
            <li key={a.id} className="list-row">
              <span>
                <span className={`level level-${a.threshold >= 100 ? 'over' : 'warning'}`}>
                  {a.threshold >= 100 ? '✕ Over budget' : '▲ 80% used'}</span>{' '}
                <strong>{a.budgetName}</strong> · {formatMonth(a.month)}
              </span>
              <span className="muted small">{money(a.spent, cur)} of {money(a.monthlyLimit, cur)} · {new Date(a.createdAt).toLocaleDateString()}
                {a.emailed ? ' · ✉ emailed' : ''}</span>
            </li>
          ))}
        </ul>
      </section>
    </div>
  );
}
