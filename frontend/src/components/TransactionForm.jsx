import { useState } from 'react';
import { api } from '../api.js';
import { useCurrencies } from '../hooks.js';
import Alert from './Alert.jsx';
import CategorySelect from './CategorySelect.jsx';
import FieldError from './FieldError.jsx';

const today = () => new Date().toISOString().slice(0, 10);

export default function TransactionForm({ transaction, categories, baseCurrency, onSaved, onCancel }) {
  const currencies = useCurrencies();
  const [form, setForm] = useState(() => transaction ? {
    date: transaction.date, description: transaction.description, type: transaction.type,
    amount: transaction.amount, currency: transaction.currency, categoryId: transaction.categoryId,
    notes: transaction.notes || '',
  } : { date: today(), description: '', type: 'EXPENSE', amount: '', currency: baseCurrency, categoryId: null, notes: '' });
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);
  const set = (key) => (e) => setForm({ ...form, [key]: e.target.value });

  const submit = async (e) => {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const body = { ...form, amount: Number(form.amount), notes: form.notes || null };
      const saved = await api(transaction ? `/api/transactions/${transaction.id}` : '/api/transactions',
        { method: transaction ? 'PUT' : 'POST', body });
      onSaved(saved);
    } catch (err) {
      setError(err);
    } finally {
      setBusy(false);
    }
  };

  return (
    <form className="card stack" onSubmit={submit}>
      <h3>{transaction ? 'Edit transaction' : 'Add a transaction'}</h3>
      <div className="segmented" role="radiogroup" aria-label="Type">
        {['EXPENSE', 'INCOME'].map((t) => (
          <button key={t} type="button" role="radio" aria-checked={form.type === t} className={form.type === t ? 'active' : ''}
                  onClick={() => setForm({ ...form, type: t, categoryId: null })}>{t === 'EXPENSE' ? 'Expense' : 'Income'}</button>
        ))}
      </div>
      <div className="grid-form">
        <label>Date<input type="date" value={form.date} onChange={set('date')} required />
          <FieldError error={error} field="date" /></label>
        <label className="span-2">Description<input value={form.description} onChange={set('description')} required maxLength={255}
                                    placeholder="e.g. LIDL or Salary" />
          <FieldError error={error} field="description" /></label>
        <label>Amount<input type="number" step="0.01" min="0.01" value={form.amount} onChange={set('amount')} required />
          <FieldError error={error} field="amount" /></label>
        <label>Currency
          <select value={form.currency} onChange={set('currency')}>
            {Object.keys(currencies).map((c) => <option key={c}>{c}</option>)}
          </select></label>
        <label>Category
          <CategorySelect categories={categories} type={form.type} value={form.categoryId}
                          emptyLabel="Pick automatically" onChange={(v) => setForm({ ...form, categoryId: v })} /></label>
        <label className="span-3">Notes<input value={form.notes} onChange={set('notes')} maxLength={500} /></label>
      </div>
      {form.currency !== baseCurrency && (
        <p className="muted small">💱 Will be converted to {baseCurrency} at the ECB rate for {form.date}.</p>
      )}
      <Alert error={error && !Object.keys(error.fieldErrors || {}).length ? error : null} />
      <div className="row-end">
        <button type="button" className="btn btn-ghost" onClick={onCancel}>Cancel</button>
        <button className="btn btn-primary" disabled={busy}>{busy ? 'Saving…' : 'Save'}</button>
      </div>
    </form>
  );
}
