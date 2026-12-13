import { useEffect, useState } from 'react';
import { Link, Navigate, NavLink, Route, Routes, useLocation } from 'react-router-dom';
import { api } from './api.js';
import { useAuth } from './auth.jsx';
import AuthPage from './pages/AuthPage.jsx';
import BudgetsPage from './pages/BudgetsPage.jsx';
import DashboardPage from './pages/DashboardPage.jsx';
import DuplicatesPage from './pages/DuplicatesPage.jsx';
import ImportPage from './pages/ImportPage.jsx';
import RulesPage from './pages/RulesPage.jsx';
import SettingsPage from './pages/SettingsPage.jsx';
import TransactionsPage from './pages/TransactionsPage.jsx';

function RequireAuth({ children }) {
  const { user, loading } = useAuth();
  const location = useLocation();
  if (loading) return <div className="page-loading">Loading…</div>;
  if (!user) return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  return children;
}

function NavBar() {
  const { user, logout } = useAuth();
  const location = useLocation();
  const [unread, setUnread] = useState(0);
  useEffect(() => {
    if (user) api('/api/alerts').then((a) => setUnread(a.unread)).catch(() => {});
  }, [user, location.pathname]);
  return (
    <header className="navbar">
      <Link to="/" className="brand"><span className="brand-mark">▮▮</span> Smart Expense Tracker</Link>
      {user && (
        <>
          <nav className="nav-links">
            <NavLink to="/" end>Overview</NavLink>
            <NavLink to="/transactions">Transactions</NavLink>
            <NavLink to="/import">Import CSV</NavLink>
            <NavLink to="/budgets">Budgets{unread > 0 && <span className="nav-badge" aria-label={`${unread} unread alerts`}>{unread}</span>}</NavLink>
            <NavLink to="/rules">Rules</NavLink>
            <NavLink to="/duplicates">Duplicates</NavLink>
          </nav>
          <nav className="nav-right">
            <NavLink to="/settings" className="small">{user.displayName} · {user.baseCurrency}</NavLink>
            <button className="btn btn-ghost" onClick={logout}>Log out</button>
          </nav>
        </>
      )}
    </header>
  );
}

export default function App() {
  const page = (el) => <RequireAuth>{el}</RequireAuth>;
  return (
    <>
      <NavBar />
      <main className="container">
        <Routes>
          <Route path="/login" element={<AuthPage mode="login" />} />
          <Route path="/register" element={<AuthPage mode="register" />} />
          <Route path="/" element={page(<DashboardPage />)} />
          <Route path="/transactions" element={page(<TransactionsPage />)} />
          <Route path="/import" element={page(<ImportPage />)} />
          <Route path="/budgets" element={page(<BudgetsPage />)} />
          <Route path="/rules" element={page(<RulesPage />)} />
          <Route path="/duplicates" element={page(<DuplicatesPage />)} />
          <Route path="/settings" element={page(<SettingsPage />)} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </main>
    </>
  );
}
