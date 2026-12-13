import {
  Bar, BarChart, CartesianGrid, Cell, LabelList, Legend, ResponsiveContainer, Tooltip, XAxis, YAxis,
} from 'recharts';
import { change, formatMonth, formatShortMonth, money } from '../format.js';

// Categorical slots 1 and 2 (validated palette); status colours are reserved for budget state.
const SERIES_1 = '#257de0';
const SERIES_2 = '#f47230';
const GRID = '#e7e7e7';
const AXIS = '#c2c2c2';
const tick = { fontSize: 12, fill: '#64707d' };

function CategoryTooltip({ active, payload, currency }) {
  if (!active || !payload?.length) return null;
  const c = payload[0].payload;
  const delta = change(c.total, c.previousTotal);
  return (
    <div className="chart-tooltip">
      <strong>{c.icon} {c.name}</strong>
      <div>{money(c.total, currency)} · {c.share}% of spending</div>
      <div className="small muted">{c.transactions} transactions</div>
      {delta !== null && <div className="small">{delta > 0 ? '▲' : '▼'} {Math.abs(delta).toFixed(0)}% vs last month</div>}
    </div>
  );
}

/** Spending per category, sorted. One series, so no legend; values are labelled at the bar ends. */
export function CategoryChart({ data, currency, onSelect }) {
  const rows = data.map((c) => ({ ...c, label: `${c.icon} ${c.name}`, total: Number(c.total) }));
  return (
    <ResponsiveContainer width="100%" height={Math.max(160, rows.length * 34 + 20)}>
      <BarChart data={rows} layout="vertical" margin={{ top: 0, right: 84, bottom: 0, left: 0 }} barCategoryGap={6}>
        <CartesianGrid stroke={GRID} horizontal={false} />
        <XAxis type="number" tick={tick} stroke={AXIS} tickFormatter={(v) => money(v, currency, { compact: true })} />
        <YAxis type="category" dataKey="label" width={150} tick={{ ...tick, fill: '#1f2937' }} stroke={AXIS} />
        <Tooltip content={<CategoryTooltip currency={currency} />} cursor={{ fill: 'rgba(0,0,0,0.04)' }} />
        <Bar dataKey="total" fill={SERIES_1} radius={[0, 4, 4, 0]} isAnimationActive={false}
             onClick={(d) => onSelect?.(d)} cursor={onSelect ? 'pointer' : undefined}>
          <LabelList dataKey="total" position="right" formatter={(v) => money(v, currency)}
                     style={{ fontSize: 12, fill: '#1f2937' }} />
        </Bar>
      </BarChart>
    </ResponsiveContainer>
  );
}

function MonthTooltip({ active, payload, currency }) {
  if (!active || !payload?.length) return null;
  const m = payload[0].payload;
  return (
    <div className="chart-tooltip">
      <strong>{formatMonth(m.month)}</strong>
      <div><span className="swatch" style={{ background: SERIES_1 }} /> Income {money(m.income, currency)}</div>
      <div><span className="swatch" style={{ background: SERIES_2 }} /> Spending {money(m.expense, currency)}</div>
      <div className="small">Net {money(m.net, currency, { sign: true })}</div>
    </div>
  );
}

/** Income vs spending per month: two series on one axis, with a legend. */
export function MonthlyChart({ data, currency, selected, onSelect }) {
  const rows = data.map((m) => ({ ...m, income: Number(m.income), expense: Number(m.expense) }));
  return (
    <ResponsiveContainer width="100%" height={260}>
      <BarChart data={rows} margin={{ top: 8, right: 8, bottom: 0, left: 0 }} barGap={2} barCategoryGap="22%"
                onClick={(e) => e?.activeLabel && onSelect?.(e.activeLabel)}>
        <CartesianGrid stroke={GRID} vertical={false} />
        <XAxis dataKey="month" tickFormatter={formatShortMonth} tick={tick} stroke={AXIS} />
        <YAxis tick={tick} stroke={AXIS} width={64} tickFormatter={(v) => money(v, currency, { compact: true })} />
        <Tooltip content={<MonthTooltip currency={currency} />} cursor={{ fill: 'rgba(0,0,0,0.04)' }} />
        <Legend verticalAlign="top" align="right" height={28} iconType="circle" iconSize={9}
                formatter={(v) => <span style={{ color: '#1f2937', fontSize: 13 }}>{v}</span>} />
        <Bar name="Income" dataKey="income" fill={SERIES_1} radius={[4, 4, 0, 0]} isAnimationActive={false}>
          {rows.map((m) => <Cell key={m.month} fillOpacity={!selected || m.month === selected ? 1 : 0.45} />)}
        </Bar>
        <Bar name="Spending" dataKey="expense" fill={SERIES_2} radius={[4, 4, 0, 0]} isAnimationActive={false}>
          {rows.map((m) => <Cell key={m.month} fillOpacity={!selected || m.month === selected ? 1 : 0.45} />)}
        </Bar>
      </BarChart>
    </ResponsiveContainer>
  );
}
