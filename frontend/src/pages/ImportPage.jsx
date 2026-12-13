import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api, qs } from '../api.js';
import { useAuth } from '../auth.jsx';
import Alert from '../components/Alert.jsx';
import { formatDate } from '../format.js';
import { useCurrencies } from '../hooks.js';

const DATE_FORMATS = ['yyyy-MM-dd', 'dd/MM/yyyy', 'MM/dd/yyyy', 'dd.MM.yyyy', 'dd-MM-yyyy', 'yyyy/MM/dd',
  'd MMM yyyy', 'MMM d, yyyy', 'dd/MM/yy', 'MM/dd/yy'];

function ColumnSelect({ label, headers, value, onChange, optional }) {
  return (
    <label>{label}
      <select value={value || ''} onChange={(e) => onChange(e.target.value || null)}>
        <option value="">{optional ? '— none —' : '— choose —'}</option>
        {headers.map((h) => <option key={h} value={h}>{h}</option>)}
      </select>
    </label>
  );
}

function ResultSummary({ result }) {
  return (
    <div className="tiles tiles-4">
      <div className="tile"><span className="tile-label">{result.dryRun ? 'Will import' : 'Imported'}</span>
        <span className="tile-value text-good">{result.imported}</span>
        <span className="tile-sub">{result.categorized} categorised automatically</span></div>
      <div className="tile"><span className="tile-label">Already imported</span><span className="tile-value">{result.duplicates}</span>
        <span className="tile-sub">skipped as duplicates</span></div>
      <div className="tile"><span className="tile-label">Problems</span>
        <span className={`tile-value${result.failed ? ' text-over' : ''}`}>{result.failed}</span>
        <span className="tile-sub">rows that couldn't be read</span></div>
      <div className="tile"><span className="tile-label">Period</span>
        <span className="tile-value small-value">{result.firstDate ? `${formatDate(result.firstDate)} – ${formatDate(result.lastDate)}` : '—'}</span>
        <span className="tile-sub">{Object.entries(result.byCurrency || {}).map(([c, n]) => `${n} ${c}`).join(' · ')}</span></div>
    </div>
  );
}

export default function ImportPage() {
  const { user } = useAuth();
  const currencies = useCurrencies();
  const [file, setFile] = useState(null);
  const [preview, setPreview] = useState(null);
  const [mapping, setMapping] = useState(null);
  const [check, setCheck] = useState(null);
  const [result, setResult] = useState(null);
  const [history, setHistory] = useState([]);
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);

  const loadHistory = () => api('/api/imports').then(setHistory).catch(() => {});
  useEffect(() => { loadHistory(); }, []);

  const choose = async (f) => {
    setFile(f); setPreview(null); setMapping(null); setCheck(null); setResult(null); setError(null);
    if (!f) return;
    const form = new FormData();
    form.append('file', f);
    try {
      const p = await api('/api/imports/preview', { method: 'POST', body: form });
      setPreview(p);
      setMapping({ ...p.suggested, defaultCurrency: user.baseCurrency });
    } catch (err) {
      setError(err);
    }
  };

  const run = async (dryRun) => {
    setBusy(true); setError(null);
    const form = new FormData();
    form.append('file', file);
    form.append('mapping', new Blob([JSON.stringify(mapping)], { type: 'application/json' }));
    try {
      const res = await api(`/api/imports?${qs({ dryRun })}`, { method: 'POST', body: form });
      if (dryRun) setCheck(res); else { setResult(res); setCheck(null); loadHistory(); }
    } catch (err) {
      setError(err);
    } finally {
      setBusy(false);
    }
  };

  const undo = async (b) => {
    if (!window.confirm(`Remove the ${b.imported} transactions imported from ${b.fileName}?`)) return;
    await api(`/api/imports/${b.id}`, { method: 'DELETE' }).catch(setError);
    loadHistory();
  };

  const set = (key) => (value) => { setMapping({ ...mapping, [key]: value }); setCheck(null); };
  const mapped = mapping ? new Set([mapping.dateColumn, mapping.descriptionColumn, mapping.amountColumn,
    mapping.debitColumn, mapping.creditColumn, mapping.currencyColumn].filter(Boolean)) : new Set();
  const amountMode = mapping?.amountColumn ? 'single' : 'split';

  return (
    <div className="stack-lg">
      <div className="page-head">
        <div>
          <h1>Import a bank statement</h1>
          <p className="muted small">Export transactions as CSV from your online banking and drop the file here. Importing the same
            file twice is safe: rows already imported are skipped.</p>
        </div>
      </div>

      <label className={`dropzone${file ? ' has-file' : ''}`}
             onDragOver={(e) => e.preventDefault()}
             onDrop={(e) => { e.preventDefault(); choose(e.dataTransfer.files[0]); }}>
        <input type="file" accept=".csv,text/csv" onChange={(e) => choose(e.target.files[0])} />
        <span className="dropzone-icon" aria-hidden>📄</span>
        {file ? <span><strong>{file.name}</strong> · {(file.size / 1024).toFixed(1)} KB · choose another</span>
          : <span><strong>Choose a CSV file</strong> or drag it here (max 5 MB, 5,000 rows)</span>}
      </label>
      <p className="muted small">No file handy? Try a sample: <a href="/samples/uk-bank-statement.csv" download>UK bank (debit/credit columns)</a> ·{' '}
        <a href="/samples/german-bank-statement.csv" download>German bank (semicolons, 1.234,56)</a> ·{' '}
        <a href="/samples/multi-currency-card.csv" download>Card with USD/GBP</a></p>
      <Alert error={error} />

      {preview && mapping && !result && (
        <section className="card stack">
          <h3>1. Check the columns</h3>
          <p className="muted small">Detected {preview.totalRows} rows, separated by “{preview.delimiter === '\t' ? 'tab' : preview.delimiter}”.
            The columns below were guessed; change them if needed.</p>
          <div className="grid-form">
            <ColumnSelect label="Date" headers={preview.headers} value={mapping.dateColumn} onChange={set('dateColumn')} />
            <label>Date format
              <select value={mapping.dateFormat || ''} onChange={(e) => set('dateFormat')(e.target.value)}>
                <option value="">— choose —</option>
                {DATE_FORMATS.map((f) => <option key={f}>{f}</option>)}
              </select>
            </label>
            <ColumnSelect label="Description" headers={preview.headers} value={mapping.descriptionColumn} onChange={set('descriptionColumn')} />
            <label>Amounts are in
              <select value={amountMode} onChange={(e) => setMapping({ ...mapping, amountColumn: e.target.value === 'single' ? preview.headers[2] : null,
                debitColumn: null, creditColumn: null })}>
                <option value="single">One column (negative = money out)</option>
                <option value="split">Separate “money out” and “money in” columns</option>
              </select>
            </label>
            {amountMode === 'single'
              ? <ColumnSelect label="Amount" headers={preview.headers} value={mapping.amountColumn} onChange={set('amountColumn')} />
              : <>
                <ColumnSelect label="Money out (debit)" headers={preview.headers} value={mapping.debitColumn} onChange={set('debitColumn')} optional />
                <ColumnSelect label="Money in (credit)" headers={preview.headers} value={mapping.creditColumn} onChange={set('creditColumn')} optional />
              </>}
            <ColumnSelect label="Currency column" headers={preview.headers} value={mapping.currencyColumn} onChange={set('currencyColumn')} optional />
            {!mapping.currencyColumn && (
              <label>All amounts are in
                <select value={mapping.defaultCurrency} onChange={(e) => set('defaultCurrency')(e.target.value)}>
                  {Object.keys(currencies).map((c) => <option key={c}>{c}</option>)}
                </select>
              </label>
            )}
          </div>
          <div className="row wrap">
            <label className="checkbox"><input type="checkbox" checked={mapping.decimalComma} onChange={(e) => set('decimalComma')(e.target.checked)} />
              Numbers use a decimal comma (1.234,56)</label>
            {amountMode === 'single' && (
              <label className="checkbox"><input type="checkbox" checked={mapping.positiveIsExpense} onChange={(e) => set('positiveIsExpense')(e.target.checked)} />
                Positive amounts are spending (credit-card exports)</label>
            )}
          </div>
          {preview.dateFormatAmbiguous && (
            <Alert kind="warning">⚠ Dates like 03/04 could be 3 April or 4 March. Check the format matches your bank's.</Alert>
          )}
          <div className="table-scroll">
            <table className="table preview-table">
              <thead><tr>{preview.headers.map((h) => <th key={h} className={mapped.has(h) ? 'mapped' : ''}>{h}</th>)}</tr></thead>
              <tbody>{preview.sampleRows.map((r, i) => (
                <tr key={i}>{preview.headers.map((h, j) => <td key={h} className={mapped.has(h) ? 'mapped' : 'muted'}>{r[j]}</td>)}</tr>
              ))}</tbody>
            </table>
          </div>
          <div className="row-end">
            <button className="btn" disabled={busy} onClick={() => run(true)}>{busy && !check ? 'Checking…' : '2. Check the file'}</button>
            <button className="btn btn-primary" disabled={busy || !check || check.imported === 0} onClick={() => run(false)}>
              {check ? `3. Import ${check.imported} transactions` : '3. Import'}
            </button>
          </div>
          {check && (
            <>
              <ResultSummary result={check} />
              {check.errors.length > 0 && <RowErrors errors={check.errors} />}
            </>
          )}
        </section>
      )}

      {result && (
        <section className="card stack">
          <h3>✓ Import complete</h3>
          <ResultSummary result={result} />
          {result.errors.length > 0 && <RowErrors errors={result.errors} />}
          <div className="row">
            <Link className="btn btn-primary" to={`/transactions?importBatchId=${result.batchId}`}>Review imported transactions</Link>
            <button className="btn" onClick={() => choose(null)}>Import another file</button>
          </div>
        </section>
      )}

      <section className="card">
        <h3>Import history</h3>
        {history.length === 0 && <p className="muted">No imports yet.</p>}
        <table className="table">
          {history.length > 0 && <thead><tr><th>File</th><th>When</th><th className="num">Imported</th><th className="num">Skipped</th><th className="num">Problems</th><th /></tr></thead>}
          <tbody>
            {history.map((b) => (
              <tr key={b.id}>
                <td><Link to={`/transactions?importBatchId=${b.id}`}>{b.fileName}</Link></td>
                <td className="muted">{new Date(b.createdAt).toLocaleString()}</td>
                <td className="num">{b.imported}</td><td className="num">{b.duplicates}</td><td className="num">{b.failed}</td>
                <td className="row-actions"><button className="btn btn-ghost btn-small" onClick={() => undo(b)}>Undo</button></td>
              </tr>
            ))}
          </tbody>
        </table>
      </section>
    </div>
  );
}

function RowErrors({ errors }) {
  return (
    <details className="row-errors" open={errors.length <= 5}>
      <summary>{errors.length} row{errors.length === 1 ? '' : 's'} will be skipped</summary>
      <table className="table">
        <thead><tr><th>Row</th><th>Problem</th></tr></thead>
        <tbody>{errors.map((e) => <tr key={e.row}><td>{e.row}</td><td>{e.message}</td></tr>)}</tbody>
      </table>
    </details>
  );
}
