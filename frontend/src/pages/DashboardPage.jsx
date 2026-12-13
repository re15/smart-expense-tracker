import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api, qs } from '../api.js';
import { useAuth } from '../auth.jsx';
import Alert from '../components/Alert.jsx';
import BudgetMeter from '../components/BudgetMeter.jsx';
import { CategoryChart, MonthlyChart } from '../components/Charts.jsx';
import MonthPicker from '../components/MonthPicker.jsx';
import { change, currentMonth, formatDate, formatMonth, money, monthRange, signed } from '../format.js';

function Tile({ label, value, raw, previous, goodWhenUp, sub }) {
  const delta = previous === undefined ? null : change(raw, previous);
  let deltaEl = null;
  if (delta !== null && Math.abs(delta) < 0.5) {
    deltaEl = <span className="delta muted">Same as last month</span>;
  } else if (delta !== null) {
    const up = delta > 0;
    const good = up === goodWhenUp;
    deltaEl = (
      <span className={`delta ${good ? 'delta-good' : 'delta-bad'}`}>
        {up ? '▲' : '▼'} {Math.abs(delta).toFixed(0)}% vs last month
      </span>
    );
  }
  return (
    <div className="tile">
      <span className="tile-label">{label}</span>
      <span className="tile-value">{value}</span>
      {deltaEl}
      {sub && <span className="tile-sub">{sub}</span>}
    </div>
  );
}

export default function DashboardPage() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [month, setMonth] = useState(currentMonth());
  const [summary, setSummary] = useState(null);
  const [categories, setCategories] = useState([]);
  const [monthly, setMonthly] = useState([]);
  const [budgets, setBudgets] = useState(null);
  const [recent, setRecent] = useState([]);
  const [alerts, setAlerts] = useState(null);
  const [error, setError] = useState(null);
  const cur = user.baseCurrency;

  useEffect(() => {
    setError(null);
    api(`/api/reports/summary?month=${month}`).then(setSummary).catch(setError);
    api(`/api/reports/categories?month=${month}`).then(setCategories).catch(() => {});
    api(`/api/budgets?month=${month}`).then(setBudgets).catch(() => {});
    api(`/api/transactions?${qs({ ...monthRange(month), size: 6 })}`).then((p) => setRecent(p.items)).catch(() => {});
  }, [month]);

  useEffect(() => {
    api(`/api/reports/monthly?months=12`).then(setMonthly).catch(() => {});
    api('/api/alerts').then(setAlerts).catch(() => {});
  }, []);

  const unreadAlerts = alerts?.alerts.filter((a) => !a.read) || [];
  const dismissAlerts = async () => {
    await api('/api/alerts/read', { method: 'POST' });
    setAlerts({ ...alerts, unread: 0, alerts: alerts.alerts.map((a) => ({ ...a, read: true })) });
  };

  return (
    <div className="stack-lg">
      <div className="page-head">
        <div>
          <h1>Overview</h1>
          <p className="muted small">All amounts in {cur}, converted at each transaction's date</p>
        </div>
        <MonthPicker value={month} onChange={setMonth} />
      </div>
      <Alert error={error} />

      {unreadAlerts.length > 0 && (
        <div className="alert-banner" role="status">
          <div>
            {unreadAlerts.slice(0, 3).map((a) => (
              <div key={a.id}>
                <strong>{a.threshold >= 100 ? '✕ Over budget' : '▲ Budget warning'}:</strong> {a.budgetName} reached {a.threshold}%
                ({money(a.spent, cur)} of {money(a.monthlyLimit, cur)}){a.emailed ? ' · emailed' : ''}
              </div>
            ))}
          </div>
          <button className="btn btn-ghost btn-small" onClick={dismissAlerts}>Dismiss</button>
        </div>
      )}

      {summary && (
        <div className="tiles">
          <Tile label="Income" value={money(summary.income, cur)} raw={summary.income} previous={summary.previousIncome} goodWhenUp />
          <Tile label="Spending" value={money(summary.expense, cur)} raw={summary.expense} previous={summary.previousExpense} goodWhenUp={false} />
          <Tile label="Net savings" value={money(summary.net, cur, { sign: true })}
                sub={summary.savingsRate !== null ? `${summary.savingsRate}% of income saved` : 'No income this month'} />
          <Tile label="Average per day" value={money(summary.averageDailySpend, cur)} sub={`${summary.transactions} transactions`} />
        </div>
      )}

      {summary?.uncategorized > 0 && (
        <Link to="/transactions?uncategorized=true" className="nudge">
          🏷️ {summary.uncategorized} transactions have no category. Sort them in a few clicks →
        </Link>
      )}

      <div className="grid-dashboard">
        <section className="card">
          <div className="row-between"><h3>Spending by category</h3><span className="muted small">{formatMonth(month)}</span></div>
          {categories.length === 0
            ? <p className="muted">No spending recorded for this month.</p>
            : <CategoryChart data={categories} currency={cur}
                             onSelect={(c) => navigate(`/transactions?${qs({ ...monthRange(month), type: 'EXPENSE',
                               ...(c.categoryId ? { categoryId: c.categoryId } : { uncategorized: true }) })}`)} />}
        </section>
        <section className="card">
          <div className="row-between"><h3>Budgets</h3><Link to="/budgets" className="small">Manage →</Link></div>
          {budgets?.budgets.length === 0 && <p className="muted">No budgets yet. <Link to="/budgets">Set one</Link> to get alerts.</p>}
          <div className="stack">
            {budgets?.budgets.slice(0, 5).map((b) => <BudgetMeter key={b.id} budget={b} currency={cur} compact />)}
          </div>
        </section>
      </div>

      <section className="card">
        <div className="row-between"><h3>Income and spending, last 12 months</h3>
          <span className="muted small">Click a month to open it</span></div>
        <MonthlyChart data={monthly} currency={cur} selected={month} onSelect={setMonth} />
      </section>

      <section className="card">
        <div className="row-between"><h3>Latest in {formatMonth(month)}</h3>
          <Link to={`/transactions?${qs(monthRange(month))}`} className="small">All transactions →</Link></div>
        {recent.length === 0 && <p className="muted">Nothing yet. <Link to="/import">Import a bank CSV</Link> to get started.</p>}
        <ul className="list">
          {recent.map((t) => (
            <li key={t.id} className="list-row">
              <div>
                <strong>{t.description}</strong>
                <div className="muted small">{formatDate(t.date)} · {t.categoryName ? `${t.categoryIcon} ${t.categoryName}` : 'Uncategorised'}</div>
              </div>
              <span className={`amount ${t.type === 'INCOME' ? 'amount-in' : ''}`}>{money(signed(t), t.currency, { sign: true })}</span>
            </li>
          ))}
        </ul>
      </section>
    </div>
  );
}
