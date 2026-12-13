/** Category dropdown, limited to the transaction's type (an expense can't go in "Salary"). */
export default function CategorySelect({ categories, type, value, onChange, emptyLabel = '— Uncategorised —', ...rest }) {
  const options = categories.filter((c) => !type || c.kind === type);
  return (
    <select value={value ?? ''} onChange={(e) => onChange(e.target.value ? Number(e.target.value) : null)} {...rest}>
      <option value="">{emptyLabel}</option>
      {options.map((c) => <option key={c.id} value={c.id}>{c.icon} {c.name}</option>)}
    </select>
  );
}
