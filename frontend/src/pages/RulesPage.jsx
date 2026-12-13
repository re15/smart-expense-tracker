import { useCallback, useEffect, useState } from 'react';
import { api } from '../api.js';
import Alert from '../components/Alert.jsx';
import CategorySelect from '../components/CategorySelect.jsx';
import FieldError from '../components/FieldError.jsx';
import { useCategories } from '../hooks.js';

export default function RulesPage() {
  const [rules, setRules] = useState([]);
  const [categories, reloadCategories] = useCategories();
  const [form, setForm] = useState({ keyword: '', categoryId: null, applyToExisting: true });
  const [newCategory, setNewCategory] = useState({ name: '', kind: 'EXPENSE', icon: '' });
  const [filter, setFilter] = useState('');
  const [error, setError] = useState(null);
  const [notice, setNotice] = useState(null);

  const load = useCallback(() => api('/api/rules').then(setRules).catch(setError), []);
  useEffect(() => { load(); }, [load]);

  const addRule = async (e) => {
    e.preventDefault();
    setError(null);
    try {
      const res = await api('/api/rules', { method: 'POST', body: form });
      setNotice(`Rule saved: "${res.rule.keyword}" → ${res.rule.categoryName}.`
        + (form.applyToExisting ? ` ${res.transactionsUpdated} uncategorised transaction(s) updated.` : ''));
      setForm({ ...form, keyword: '' });
      load();
      reloadCategories();
    } catch (err) {
      setError(err);
    }
  };

  const applyAll = async () => {
    const res = await api('/api/rules/apply', { method: 'POST' }).catch(setError);
    if (res) { setNotice(`${res.transactionsUpdated} uncategorised transaction(s) categorised.`); load(); reloadCategories(); }
  };

  const removeRule = async (r) => {
    await api(`/api/rules/${r.id}`, { method: 'DELETE' }).catch(setError);
    load();
  };

  const addCategory = async (e) => {
    e.preventDefault();
    setError(null);
    try {
      await api('/api/categories', { method: 'POST', body: newCategory });
      setNewCategory({ name: '', kind: newCategory.kind, icon: '' });
      reloadCategories();
    } catch (err) {
      setError(err);
    }
  };

  const removeCategory = async (c) => {
    if (!window.confirm(`Delete "${c.name}"? Its ${c.transactionCount} transactions become uncategorised and its rules are removed.`)) return;
    await api(`/api/categories/${c.id}`, { method: 'DELETE' }).catch(setError);
    reloadCategories();
    load();
  };

  const shown = rules
    .filter((r) => !filter || r.keyword.includes(filter.toLowerCase()) || r.categoryName.toLowerCase().includes(filter.toLowerCase()))
    .sort((a, b) => b.matchingTransactions - a.matchingTransactions || a.keyword.localeCompare(b.keyword));

  return (
    <div className="stack-lg">
      <div className="page-head">
        <div>
          <h1>Categories and rules</h1>
          <p className="muted small">A rule puts every transaction whose description contains the keyword (as whole words) into a category.
            When several rules match, the longest keyword wins, so “amazon prime” beats “amazon”.</p>
        </div>
        <button className="btn" onClick={applyAll}>Run rules on uncategorised</button>
      </div>
      <Alert error={error} />
      {notice && <Alert kind="success">{notice}</Alert>}

      <form className="card stack" onSubmit={addRule}>
        <h3>Add a rule</h3>
        <div className="grid-form">
          <label>When the description contains
            <input value={form.keyword} onChange={(e) => setForm({ ...form, keyword: e.target.value })} required minLength={2}
                   placeholder="e.g. bvg or dm drogerie" />
            <FieldError error={error} field="keyword" />
          </label>
          <label>Put it in
            <CategorySelect categories={categories} value={form.categoryId} emptyLabel="— choose —" required
                            onChange={(v) => setForm({ ...form, categoryId: v })} />
          </label>
          <div className="align-end"><button className="btn btn-primary">Save rule</button></div>
        </div>
        <label className="checkbox"><input type="checkbox" checked={form.applyToExisting}
                                           onChange={(e) => setForm({ ...form, applyToExisting: e.target.checked })} />
          Also apply to transactions that don't have a category yet</label>
      </form>

      <div className="grid-dashboard">
        <section className="card">
          <div className="row-between">
            <h3>Rules ({rules.length})</h3>
            <input type="search" placeholder="Filter" value={filter} onChange={(e) => setFilter(e.target.value)} aria-label="Filter rules" className="input-small" />
          </div>
          <table className="table">
            <thead><tr><th>Keyword</th><th>Category</th><th className="num">Matches</th><th /></tr></thead>
            <tbody>
              {shown.map((r) => (
                <tr key={r.id}>
                  <td><code>{r.keyword}</code></td>
                  <td>{r.categoryIcon} {r.categoryName}</td>
                  <td className="num">{r.matchingTransactions || <span className="muted">0</span>}</td>
                  <td className="row-actions"><button className="btn btn-ghost btn-small" onClick={() => removeRule(r)} aria-label={`Delete rule ${r.keyword}`}>✕</button></td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>

        <section className="card stack">
          <h3>Categories</h3>
          {['EXPENSE', 'INCOME'].map((kind) => (
            <div key={kind}>
              <h4 className="muted">{kind === 'EXPENSE' ? 'Spending' : 'Income'}</h4>
              <ul className="list">
                {categories.filter((c) => c.kind === kind).map((c) => (
                  <li key={c.id} className="list-row">
                    <span>{c.icon} {c.name}</span>
                    <span className="row"><span className="muted small">{c.transactionCount}</span>
                      <button className="btn btn-ghost btn-small" onClick={() => removeCategory(c)} aria-label={`Delete ${c.name}`}>✕</button></span>
                  </li>
                ))}
              </ul>
            </div>
          ))}
          <form className="row wrap" onSubmit={addCategory}>
            <input className="input-icon" value={newCategory.icon} onChange={(e) => setNewCategory({ ...newCategory, icon: e.target.value })}
                   placeholder="🏷️" maxLength={4} aria-label="Icon" />
            <input value={newCategory.name} onChange={(e) => setNewCategory({ ...newCategory, name: e.target.value })} placeholder="New category"
                   required maxLength={60} aria-label="Category name" />
            <select value={newCategory.kind} onChange={(e) => setNewCategory({ ...newCategory, kind: e.target.value })} aria-label="Type">
              <option value="EXPENSE">Spending</option><option value="INCOME">Income</option>
            </select>
            <button className="btn">Add</button>
          </form>
        </section>
      </div>
    </div>
  );
}
