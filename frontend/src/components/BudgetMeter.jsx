import { money } from '../format.js';

// Status is never colour alone: each level has an icon and a label.
const LEVELS = {
  OK: { icon: '✓', label: 'On track', cls: 'ok' },
  WARNING: { icon: '▲', label: 'Almost used', cls: 'warning' },
  OVER: { icon: '✕', label: 'Over budget', cls: 'over' },
};

export default function BudgetMeter({ budget, currency, compact = false }) {
  const level = LEVELS[budget.level];
  const fill = Math.min(100, budget.percentUsed);
  const projectedPct = budget.projected != null ? (budget.projected / budget.monthlyLimit) * 100 : null;
  const headingOver = budget.level !== 'OVER' && budget.projectedLevel === 'OVER';
  return (
    <div className={`meter-block${compact ? ' compact' : ''}`}>
      <div className="row-between">
        <span className="meter-name"><span aria-hidden>{budget.icon}</span> {budget.name}</span>
        <span className={`level level-${level.cls}`}><span aria-hidden>{level.icon}</span> {level.label}</span>
      </div>
      <div className={`meter meter-${level.cls}`} role="meter" aria-valuemin={0} aria-valuemax={100}
           aria-valuenow={Math.round(budget.percentUsed)} aria-label={`${budget.name}: ${budget.percentUsed}% used`}>
        <div className="meter-fill" style={{ width: `${fill}%` }} />
        {projectedPct !== null && projectedPct > fill && projectedPct < 100 && (
          <div className="meter-projection" style={{ left: `${projectedPct}%` }}
               title={`Expected by month end: ${money(budget.projected, currency)}`} />
        )}
      </div>
      <div className="row-between small">
        <span><strong>{money(budget.spent, currency)}</strong> <span className="muted">of {money(budget.monthlyLimit, currency)} · {budget.percentUsed}%</span></span>
        <span className={budget.remaining < 0 ? 'text-over' : 'muted'}>
          {budget.remaining < 0 ? `${money(-budget.remaining, currency)} over` : `${money(budget.remaining, currency)} left`}
        </span>
      </div>
      {compact && headingOver && (
        <div className="small text-warning-strong">▲ On pace to go over (about {money(budget.projected, currency)} by month end)</div>
      )}
      {!compact && budget.projected != null && (
        <div className="small muted">
          Expected by month end: <strong className={budget.projectedLevel === 'OVER' ? 'text-over' : ''}>
            {money(budget.projected, currency)}</strong>
          {budget.projectedLevel === 'OVER' && ' (over budget at the usual pace)'}
        </div>
      )}
    </div>
  );
}
