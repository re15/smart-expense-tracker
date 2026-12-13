import { currentMonth, formatMonth, shiftMonth } from '../format.js';

export default function MonthPicker({ value, onChange }) {
  const isCurrent = value >= currentMonth();
  return (
    <div className="month-picker">
      <button className="btn btn-ghost btn-icon" aria-label="Previous month" onClick={() => onChange(shiftMonth(value, -1))}>‹</button>
      <span className="month-label">{formatMonth(value)}</span>
      <button className="btn btn-ghost btn-icon" aria-label="Next month" disabled={isCurrent}
              onClick={() => onChange(shiftMonth(value, 1))}>›</button>
    </div>
  );
}
