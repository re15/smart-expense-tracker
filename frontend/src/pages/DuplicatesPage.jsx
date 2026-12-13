import { useCallback, useEffect, useState } from 'react';
import { api } from '../api.js';
import Alert from '../components/Alert.jsx';
import { formatDate, money, signed } from '../format.js';

export default function DuplicatesPage() {
  const [groups, setGroups] = useState(null);
  const [error, setError] = useState(null);

  const load = useCallback(() => api('/api/transactions/duplicates').then(setGroups).catch(setError), []);
  useEffect(() => { load(); }, [load]);

  const remove = async (t) => {
    await api(`/api/transactions/${t.id}`, { method: 'DELETE' }).catch(setError);
    load();
  };
  const dismiss = async (g) => {
    await api('/api/transactions/duplicates/dismiss', { method: 'POST', body: { ids: g.transactions.map((t) => t.id) } }).catch(setError);
    load();
  };

  return (
    <div className="stack-lg">
      <div className="page-head">
        <div>
          <h1>Possible duplicates</h1>
          <p className="muted small">Transactions with the same amount within 3 days and the same description or merchant,
            for example a payment entered by hand and then imported, or a double charge.</p>
        </div>
      </div>
      <Alert error={error} />
      {groups?.length === 0 && <div className="card empty"><p>✓ No likely duplicates found.</p></div>}
      {groups?.map((g) => (
        <section key={g.transactions.map((t) => t.id).join('-')} className="card">
          <div className="row-between">
            <span className="muted small">{g.reason}</span>
            <button className="btn btn-ghost btn-small" onClick={() => dismiss(g)}>Not duplicates</button>
          </div>
          <ul className="list">
            {g.transactions.map((t) => (
              <li key={t.id} className="list-row">
                <div>
                  <strong>{t.description}</strong>
                  <div className="muted small">{formatDate(t.date)} · {t.importBatchId ? `imported (batch ${t.importBatchId})` : 'added by hand'}
                    {t.categoryName ? ` · ${t.categoryIcon} ${t.categoryName}` : ''}</div>
                </div>
                <span className="row">
                  <span className="amount">{money(signed(t), t.currency, { sign: true })}</span>
                  <button className="btn btn-danger-ghost btn-small" onClick={() => remove(t)}>Delete this one</button>
                </span>
              </li>
            ))}
          </ul>
        </section>
      ))}
    </div>
  );
}
