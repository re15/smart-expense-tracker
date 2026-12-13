import { useCallback, useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { api, qs } from '../api.js';
import { useAuth } from '../auth.jsx';
import Alert from '../components/Alert.jsx';
import CategorySelect from '../components/CategorySelect.jsx';
import TransactionForm from '../components/TransactionForm.jsx';
import { download, formatDate, money, signed } from '../format.js';
import { useCategories } from '../hooks.js';

const FILTER_KEYS = ['from', 'to', 'categoryId', 'uncategorized', 'type', 'q', 'importBatchId'];

export default function TransactionsPage() {
  const { user } = useAuth();
  const cur = user.baseCurrency;
  const [params, setParams] = useSearchParams();
  const [categories] = useCategories();
  const [data, setData] = useState(null);
  const [error, setError] = useState(null);
  const [notice, setNotice] = useState(null);
  const [selected, setSelected] = useState(new Set());
  const [editing, setEditing] = useState(null); // null | 'new' | transaction
  const [search, setSearch] = useState(params.get('q') || '');
  const [offer, setOffer] = useState(null); // "remember this category?" prompt

  const filters = Object.fromEntries(FILTER_KEYS.map((k) => [k, params.get(k) || undefined]));
  const page = Number(params.get('page') || 0);
  const query = qs({ ...filters, page, size: 25 });

  const load = useCallback(() => {
    api(`/api/transactions?${query}`).then((d) => { setData(d); setError(null); }).catch(setError);
  }, [query]);
  useEffect(() => { load(); setSelected(new Set()); }, [load]);

  const setFilter = (key, value) => {
    const next = new URLSearchParams(params);
    if (value === undefined || value === null || value === '') next.delete(key); else next.set(key, value);
    if (key === 'categoryId') next.delete('uncategorized');
    next.delete('page');
    setParams(next);
  };

  useEffect(() => {
    const t = setTimeout(() => { if ((params.get('q') || '') !== search) setFilter('q', search); }, 350);
    return () => clearTimeout(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [search]);

  const goToPage = (p) => {
    const next = new URLSearchParams(params);
    if (p > 0) next.set('page', p); else next.delete('page');
    setParams(next);
  };

  const changeCategory = async (t, categoryId, remember = false) => {
    try {
      const res = await api(`/api/transactions/${t.id}/category`, { method: 'PATCH', body: { categoryId, remember } });
      if (remember) {
        setNotice(`Rule added: "${res.rule.keyword}" → ${res.rule.categoryIcon} ${res.rule.categoryName}. `
          + `${res.otherTransactionsUpdated} other transaction(s) updated.`);
        setOffer(null);
        load();
      } else {
        setData((d) => ({ ...d, items: d.items.map((x) => (x.id === t.id ? res.transaction : x)) }));
        const cat = categories.find((c) => c.id === categoryId);
        setOffer(categoryId && t.suggestedKeyword ? { t: res.transaction, cat } : null);
      }
    } catch (err) {
      setError(err);
    }
  };

  const bulk = async (action, categoryId) => {
    if (action === 'DELETE' && !window.confirm(`Delete ${selected.size} transactions?`)) return;
    try {
      const res = await api('/api/transactions/bulk', { method: 'POST', body: { ids: [...selected], action, categoryId } });
      setNotice(`${res.affected} transactions ${action === 'DELETE' ? 'deleted' : 'updated'}.`);
      load();
    } catch (err) {
      setError(err);
    }
  };

  const remove = async (t) => {
    if (!window.confirm(`Delete "${t.description}"?`)) return;
    await api(`/api/transactions/${t.id}`, { method: 'DELETE' }).catch(setError);
    load();
  };

  const exportCsv = async () => {
    try {
      download(await api(`/api/transactions/export?${qs(filters)}`, { raw: true }), 'transactions.csv');
    } catch (err) {
      setError(err);
    }
  };

  const toggle = (id) => setSelected((s) => { const n = new Set(s); if (n.has(id)) n.delete(id); else n.add(id); return n; });
  const allOnPage = data?.items.length > 0 && data.items.every((t) => selected.has(t.id));
  const selectedTypes = new Set(data?.items.filter((t) => selected.has(t.id)).map((t) => t.type));

  return (
    <div className="stack-lg">
      <div className="page-head">
        <h1>Transactions</h1>
        <div className="row">
          <button className="btn" onClick={exportCsv}>⬇ Export CSV</button>
          <button className="btn btn-primary" onClick={() => setEditing('new')}>+ Add transaction</button>
        </div>
      </div>

      {editing && (
        <TransactionForm transaction={editing === 'new' ? null : editing} categories={categories} baseCurrency={cur}
                         onCancel={() => setEditing(null)} onSaved={() => { setEditing(null); load(); }} />
      )}

      <div className="card filters">
        <input type="search" placeholder="Search description or notes" value={search} onChange={(e) => setSearch(e.target.value)} aria-label="Search" />
        <label className="inline">From <input type="date" value={filters.from || ''} onChange={(e) => setFilter('from', e.target.value)} /></label>
        <label className="inline">To <input type="date" value={filters.to || ''} onChange={(e) => setFilter('to', e.target.value)} /></label>
        <select value={filters.type || ''} onChange={(e) => setFilter('type', e.target.value)} aria-label="Type">
          <option value="">Income and expenses</option><option value="EXPENSE">Expenses</option><option value="INCOME">Income</option>
        </select>
        <select aria-label="Category" value={filters.uncategorized ? 'none' : filters.categoryId || ''}
                onChange={(e) => {
                  const next = new URLSearchParams(params);
                  next.delete('page'); next.delete('categoryId'); next.delete('uncategorized');
                  if (e.target.value === 'none') next.set('uncategorized', 'true');
                  else if (e.target.value) next.set('categoryId', e.target.value);
                  setParams(next);
                }}>
          <option value="">All categories</option>
          <option value="none">❔ Uncategorised</option>
          {categories.map((c) => <option key={c.id} value={c.id}>{c.icon} {c.name}</option>)}
        </select>
        {FILTER_KEYS.some((k) => params.get(k)) && (
          <button className="btn btn-ghost btn-small" onClick={() => { setSearch(''); setParams(new URLSearchParams()); }}>Clear filters</button>
        )}
      </div>

      <Alert error={error} />
      {notice && <Alert kind="success">{notice}</Alert>}
      {offer && (
        <div className="offer" role="status">
          <span>Always put <strong>“{offer.t.suggestedKeyword}”</strong> transactions in {offer.cat.icon} {offer.cat.name}?</span>
          <span className="row">
            <button className="btn btn-primary btn-small" onClick={() => changeCategory(offer.t, offer.cat.id, true)}>Yes, create a rule</button>
            <button className="btn btn-ghost btn-small" onClick={() => setOffer(null)}>Just this one</button>
          </span>
        </div>
      )}

      {selected.size > 0 && (
        <div className="bulk-bar">
          <strong>{selected.size} selected</strong>
          <CategorySelect categories={categories} type={selectedTypes.size === 1 ? [...selectedTypes][0] : undefined}
                          value={null} emptyLabel="Set category…" onChange={(v) => v && bulk('CATEGORIZE', v)} aria-label="Set category" />
          <button className="btn btn-danger-ghost btn-small" onClick={() => bulk('DELETE')}>Delete</button>
          <button className="btn btn-ghost btn-small" onClick={() => setSelected(new Set())}>Clear</button>
        </div>
      )}

      {data && (
        <section className="card table-card">
          <div className="totals">
            <span>{data.totalItems} transactions</span>
            <span>In <strong className="amount-in">{money(data.totalIncome, cur)}</strong></span>
            <span>Out <strong>{money(data.totalExpense, cur)}</strong></span>
            <span>Net <strong>{money(data.totalIncome - data.totalExpense, cur, { sign: true })}</strong></span>
          </div>
          <table className="table">
            <thead>
              <tr>
                <th><input type="checkbox" aria-label="Select all on this page" checked={allOnPage}
                           onChange={() => setSelected(allOnPage ? new Set() : new Set(data.items.map((t) => t.id)))} /></th>
                <th>Date</th><th>Description</th><th>Category</th><th className="num">Amount</th><th />
              </tr>
            </thead>
            <tbody>
              {data.items.map((t) => (
                <tr key={t.id} className={selected.has(t.id) ? 'selected' : ''}>
                  <td><input type="checkbox" checked={selected.has(t.id)} onChange={() => toggle(t.id)} aria-label={`Select ${t.description}`} /></td>
                  <td className="nowrap">{formatDate(t.date)}</td>
                  <td>
                    <div>{t.description}</div>
                    {t.notes && <div className="muted small">{t.notes}</div>}
                  </td>
                  <td>
                    <CategorySelect categories={categories} type={t.type} value={t.categoryId} className="inline-select"
                                    onChange={(v) => changeCategory(t, v)} aria-label={`Category for ${t.description}`} />
                  </td>
                  <td className="num">
                    <span className={`amount ${t.type === 'INCOME' ? 'amount-in' : ''}`}>{money(signed(t), t.currency, { sign: true })}</span>
                    {t.currency !== cur && <div className="muted small" title={`Rate ${t.fxRate}`}>≈ {money(t.amountBase, cur)}</div>}
                  </td>
                  <td className="row-actions">
                    <button className="btn btn-ghost btn-small" onClick={() => setEditing(t)}>Edit</button>
                    <button className="btn btn-ghost btn-small" onClick={() => remove(t)} aria-label={`Delete ${t.description}`}>✕</button>
                  </td>
                </tr>
              ))}
              {data.items.length === 0 && <tr><td colSpan={6} className="muted center">No transactions match these filters.</td></tr>}
            </tbody>
          </table>
          {data.totalPages > 1 && (
            <div className="row-end small">
              <button className="btn btn-small" disabled={page === 0} onClick={() => goToPage(page - 1)}>← Newer</button>
              <span className="muted">Page {page + 1} of {data.totalPages}</span>
              <button className="btn btn-small" disabled={page + 1 >= data.totalPages}
                      onClick={() => goToPage(page + 1)}>Older →</button>
            </div>
          )}
        </section>
      )}
    </div>
  );
}
