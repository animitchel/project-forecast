import { changesCsv, compareExposure } from './riskChanges';
import { useEffect, useRef, useState } from 'react';
import { api } from './api';
import { useRead } from './read';
import type { Result } from './exposure';
import { evaluate, riskCsv, stressCases, weight, type Report, type RiskDay, type Saved, type ScenarioMarket } from './riskReview';

const fmt = (n: bigint) => n.toLocaleString('en');
const signed = (n: bigint) => (n > 0n ? '+' : '') + fmt(n);

export function StressTest({ markets, draft, saved }: {
  markets: ScenarioMarket[]; draft: Map<string, Result>; saved?: Saved[];
}) {
  const [left, selectLeft] = useState('draft');
  const [right, selectRight] = useState('low');
  const [category, setCategory] = useState('');
  const cases = stressCases(markets, draft, saved ?? []);
  const categories = [...new Set(markets.map(m => m.category))].sort();
  const a = cases.find(c => c.id === left);
  const b = cases.find(c => c.id === right);
  function picker(label: string, id: string, choose: (value: string) => void) {
    return <label>{label}<select value={id} onChange={e => choose(e.target.value)}>
      {!cases.some(c => c.id === id) && <option value={id} disabled>Unavailable</option>}
      {cases.map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
    </select></label>;
  }
  const first = a && evaluate(markets, a.choices, category, draft);
  const second = b && evaluate(markets, b.choices, category, draft);
  return <details className="alert-controls stress-test">
    <summary>Stress test and compare scenarios</summary>
    <p>Compare two sets of gross payouts in virtual credits. Markets outside the selected category keep the
      current simulation’s choices. Independent extremes may be incompatible. No further fills are assumed.</p>
    <div className="alert-options">
      <label>Stress scope<select value={category} onChange={e => setCategory(e.target.value)}>
        <option value="">All eligible markets</option>
        {categories.map(name => <option key={name}>{name}</option>)}
      </select></label>
      {picker('Scenario A', left, selectLeft)}
      {picker('Scenario B', right, selectRight)}
    </div>
    {first && second ? <>
      <div className="stress-totals" aria-live="polite">
        <span>A payout<b>{fmt(first.total)}</b></span>
        <span>B payout<b>{fmt(second.total)}</b></span>
        <span>B minus A<b>{signed(second.total - first.total)}</b></span>
      </div>
      {markets.map((m, i) => {
        const x = first.rows[i]!, y = second.rows[i]!;
        return <article key={m.marketId}>
          <strong>{m.question}</strong>
          <p>A · {x.outcome} {fmt(x.amount)} / B · {y.outcome} {fmt(y.amount)}</p>
          <small>{category && m.category !== category ? 'Outside scope' : 'Difference · ' + signed(y.amount - x.amount) + ' credits'}</small>
        </article>;
      })}
    </> : <p>Choose an available scenario. Saved choices require matching holdings.</p>}
  </details>;
}

function downloadCsv(csv: string, filename: string) {
  const url = URL.createObjectURL(new Blob(['\uFEFF', csv], { type: 'text/csv;charset=utf-8' }));
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  link.click();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function RiskChanges({ days }: { days: RiskDay[] }) {
  const [start, setStart] = useState(0);
  const [end, setEnd] = useState(days.length - 1);
  const [marketView, setMarketView] = useState(true);
  const data = compareExposure(days[start]!, days[end]!);
  const partial = end === days.length - 1;
  const rows = marketView ? data.markets : data.categories;
  const largest = rows[0];
  const reversals = data.markets.filter(r => r.before && r.after && r.fromSide !== r.toSide).length;
  return <div className="risk-changes">
    <h3>What changed?</h3>
    <div className="alert-options">
      <label>From date (WAT)<select value={start} onChange={e => setStart(Number(e.target.value))}>
        {days.slice(0, end).map((day, i) => <option key={day.day} value={i}>{day.day}</option>)}
      </select></label>
      <label>To date (WAT)<select value={end} onChange={e => setEnd(Number(e.target.value))}>
        {days.map((day, i) => i > start && <option key={day.day} value={i}>
          {day.day}{i === days.length - 1 ? ' (partial)' : ''}
        </option>)}
      </select></label>
    </div>
    <div aria-live="polite">
      <p>Directional shares · {fmt(BigInt(data.from.directional))} → {fmt(BigInt(data.to.directional))}</p>
      <div className="stress-totals">
        <span>Market increases<b>{signed(data.increases)}</b></span>
        <span>Market decreases<b>{signed(-data.decreases)}</b></span>
        <span>Net change<b>{signed(data.net)}</b></span>
      </div>
    </div>
    <p>Only the two selected dates are compared. A switch between YES and NO can leave the share count unchanged.</p>
    <div className="list-pills">
      <button aria-pressed={marketView} onClick={() => setMarketView(true)}>By market</button>
      <button aria-pressed={!marketView} onClick={() => setMarketView(false)}>By category</button>
    </div>
    <div aria-live="polite">
      {!largest ? <p>No directional shares on either date.</p>
        : largest.change === 0n ? <p>No net change in any {marketView ? 'market' : 'category'}.</p>
        : <p>Largest {marketView ? 'market' : 'category'} change · <strong>{largest.label}</strong>
          {' · '}{signed(largest.change)} directional shares</p>}
      {reversals > 0 && <p>Markets that switched sides · {reversals}</p>}
    </div>
    {rows.map((r, i) => <article key={i}>
      <strong>{r.label}</strong>
      <p>{marketView && r.fromSide + ' '}{fmt(r.before)} → {marketView && r.toSide + ' '}{fmt(r.after)}
        {' · Change '}{signed(r.change)}</p>
    </article>)}
    <button onClick={() => downloadCsv(changesCsv(data, partial),
      'exposure-' + data.from.day + '-to-' + data.to.day + '.csv')}>Download changes CSV</button>
    <p className="muted">Private snapshot of both breakdowns. Refresh history for the latest holdings.</p>
  </div>;
}

function Trend({ days }: { days: RiskDay[] }) {
  const [span, setSpan] = useState(30);
  const [day, pick] = useState('');
  const rows = days.slice(-span);
  const first = rows[0], last = rows.at(-1);
  if (!first || !last) return <p>No fills yet. History begins with your first trade.</p>;
  const peak = rows.reduce((best, next) => BigInt(next.directional) > BigInt(best.directional) ? next : best);
  const selected = rows.find(d => d.day === day) ?? last;
  return <>
    <div className="list-pills">{[7, 30].map(n => <button key={n} aria-pressed={n === span}
      onClick={() => { setSpan(n); pick(''); }}>{n} days</button>)}</div>
    <p>Directional shares · {first.day} to {last.day} WAT. Today is partial.</p>
    <p>Peak {fmt(BigInt(peak.directional))} on {peak.day}
      {rows.length > 1 && ' · Change ' + signed(BigInt(last.directional) - BigInt(first.directional))}</p>
    <div className="risk-bars" aria-hidden="true">{rows.map(d => <i key={d.day} data-selected={selected === d}
      style={{ height: Number(1000n * BigInt(d.directional) / (BigInt(peak.directional) || 1n)) / 10 + '%' }} />)}</div>
    {rows.length > 1 && <label>Inspect risk day
      <input type="range" min={0} max={rows.length - 1} value={rows.indexOf(selected)} aria-valuetext={selected.day}
        onChange={e => pick(rows[e.target.valueAsNumber]!.day)} />
    </label>}
    <div aria-live="polite">
      <b>{selected.day} · {fmt(BigInt(selected.directional))} directional shares</b>
      <p>Largest market · {weight(selected.largestMarket, selected.directional)}<br />
        Largest category · {weight(selected.largestCategory, selected.directional)}</p>
    </div>
    <p className="muted">Day-end holdings from fills and redemptions. No percentage is shown for zero exposure.
      Intraday changes may be absent.</p>
    {rows.length > 1 ? <RiskChanges key={first.day + last.day} days={rows} />
      : <p>Compare changes once two days of history are available.</p>}
  </>;
}

export function RiskTools() {
  const [expanded, expand] = useState(false);
  const [revision, reload] = useState(0);
  const history = useRead<RiskDay[]>(expanded ? '/portfolio/risk/history' : undefined, revision, false);
  const [busy, setBusy] = useState(false);
  const [message, tell] = useState('');
  const request = useRef<AbortController | null>(null);
  useEffect(() => () => request.current?.abort(), []);
  async function download() {
    const controller = new AbortController();
    request.current = controller;
    setBusy(true);
    tell('');
    try {
      const report = await api<Report>('/portfolio/risk/report', { signal: controller.signal });
      if (controller.signal.aborted) return;
      const csv = riskCsv(report);
      downloadCsv(csv, 'portfolio-risk-' + report.asOf.slice(0, 10) + '.csv');
      tell('Risk report prepared.');
    } catch {
      if (!controller.signal.aborted) tell('Report unavailable. Please retry.');
    } finally {
      setBusy(false);
    }
  }
  return <>
    <details className="alert-controls risk-history" onToggle={e => expand(e.currentTarget.open)}>
      <summary>Historical risk trends</summary>
      <button onClick={() => reload(n => n + 1)}>Refresh history</button>
      {history.error ? <p role="alert">Risk history unavailable. Refresh to retry.</p>
        : history.value ? <Trend days={history.value} /> : <p>Loading risk history…</p>}
    </details>
    <details className="alert-controls">
      <summary>Portfolio risk report</summary>
      <p>Private CSV with holdings, limits, warnings, up to 30 days of history, whole-portfolio stress cases and saved scenario names and payouts. Unsaved choices are excluded.</p>
      <button disabled={busy} onClick={() => void download()}>{busy ? 'Preparing…' : 'Download risk CSV'}</button>
      <p aria-live="polite">{message}</p>
    </details>
  </>;
}
