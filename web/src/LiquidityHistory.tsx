import { useState } from 'react';
import { date, useRead } from './read';
import type { Outcome } from './api';

type Sample = {
  observedAt: string; closed: boolean; matchedShares: number; filledOrders: number; cancelled: number;
  bid: number | null; ask: number | null; bidShares: number; askShares: number;
};
const states = {
  HEALTHY: 'Healthy', LIMITED: 'Limited', LOW: 'Low liquidity', ONE_SIDED: 'One-sided',
  EMPTY: 'Empty', CLOSED: 'Closed', INSUFFICIENT: 'Insufficient evidence',
};
type History = {
  endBucket: number; intervalSeconds: number; samples: Sample[];
  health: { state: keyof typeof states; reason: string };
};
const labels = {
  bidShares: 'Bid depth · shares', askShares: 'Ask depth · shares', spread: 'Spread · credits',
  matchedShares: 'New matched shares', filledOrders: 'Newly filled orders', cancelled: 'New cancellations',
};
type Metric = keyof typeof labels;
const time = new Intl.DateTimeFormat('en-GB', { timeZone: 'UTC', hour: '2-digit', minute: '2-digit' });

function measure(metric: Metric, current?: Sample, prior?: Sample) {
  if (!current) return null;
  if (metric === 'bidShares' || metric === 'askShares') return current.closed ? null : current[metric];
  if (metric === 'spread') return current.bid == null || current.ask == null ? null : current.ask - current.bid;
  return prior && current[metric] >= prior[metric] ? current[metric] - prior[metric] : null;
}

function state(s?: Sample) {
  if (!s) return 'Missing';
  if (s.closed) return 'Closed';
  if (s.bid == null) return s.ask == null ? 'Empty' : 'Asks only';
  return s.ask == null ? 'Bids only' : 'Two-sided';
}

function Trend({ history, hours, metric, outcome }: {
  history: History; hours: number; metric: Metric; outcome: Outcome;
}) {
  const step = history.intervalSeconds * 1000;
  const samples = new Map(history.samples.map(s => [Math.floor(Date.parse(s.observedAt) / step), s]));
  const size = hours * 3600000 / step;
  const rows = Array.from({ length: size }, (_, i) => {
    const bucket = history.endBucket - size + 1 + i;
    const sample = samples.get(bucket);
    return { bucket, sample, value: measure(metric, sample, samples.get(bucket - 1)) };
  });
  const observed = rows.filter(r => r.sample).length;
  if (!observed) return <p role="status">No observations in this window. Refresh after the next sample.</p>;
  const peak = Math.max(0, ...rows.map(r => r.value ?? 0));
  const numeric = rows.filter(r => r.value !== null).length;
  const latest = rows.at(-1)!;
  let streak = 0;
  const last = state(latest.sample);
  if (last === 'Bids only' || last === 'Asks only') {
    for (let i = rows.length - 1; i >= 0 && state(rows[i]?.sample) === last; i--) streak++;
  }
  const width = 576 / size;
  const side = ['bidShares', 'askShares', 'spread'].includes(metric);
  return <>
    <p className="market-meta">{outcome} · {last}{streak > 1 && ' for ' + streak + ' consecutive samples'}</p>
    <figure className="sample-chart">
      <figcaption>{side ? outcome : 'Market'} · {labels[metric]}</figcaption>
      <p aria-live="polite">Latest {latest.value ?? '—'} · Peak {numeric ? peak : '—'} · {observed}/{size} samples</p>
      <svg viewBox="0 0 576 132" aria-hidden="true">
        {[4, 66, 128].map(y => <path key={y} d={`M0 ${y}H576`} stroke="var(--line)" />)}
        {rows.map(({ value, bucket }, i) => {
          if (value === null) return null;
          const height = peak ? 122 * value / peak : 0;
          return <rect key={bucket} x={i * width + width * .08} y={128 - height}
            width={width * .84} height={height + 3} fill="var(--yes)" />;
        })}
      </svg>
      <div><span>{time.format((history.endBucket - size + 1) * step)}</span><span>UTC</span>
        <span>{time.format(history.endBucket * step)}</span></div>
    </figure>
    <p className="muted">Five-minute slots. Blanks mean missing or unavailable. A baseline mark means zero.
      {!side && ' Market changes use consecutive samples across both outcomes. Filled orders include partial fills.'}</p>
    <details>
      <summary>Exact observations</summary>
      <div className="sample-rows" tabIndex={0} role="region" aria-label="Historical observations">
        <table aria-label={labels[metric]}>
          <thead><tr><th scope="col">Time UTC</th><th scope="col">{outcome} book</th><th scope="col">Value</th></tr></thead>
          <tbody>{rows.reverse().map(({ bucket, sample, value }) => <tr key={bucket}>
            <th scope="row">{sample ? date(sample.observedAt) : time.format(bucket * step)}</th>
            <td>{state(sample)}</td><td>{value ?? '—'}</td>
          </tr>)}</tbody>
        </table>
      </div>
    </details>
  </>;
}

function HistoryPanel({ id }: { id: string }) {
  const [outcome, setOutcome] = useState<Outcome>('YES');
  const [hours, setHours] = useState(1);
  const [metric, setMetric] = useState<Metric>('bidShares');
  const [revision, setRevision] = useState(0);
  const path = '/staff/market-liquidity/history?market=' + encodeURIComponent(id) + '&outcome=' + outcome;
  const { value, error } = useRead<History>(path, revision, false);
  return <>
    <div className="sample-controls">
      <label>Book<select value={outcome} onChange={e => setOutcome(e.target.value as Outcome)}>
        <option>YES</option><option>NO</option>
      </select></label>
      <label>Window<select value={hours} onChange={e => setHours(Number(e.target.value))}>
        <option value="1">1 hour</option><option value="6">6 hours</option><option value="24">24 hours</option>
      </select></label>
      <label>History metric<select value={metric} onChange={e => setMetric(e.target.value as Metric)}>
        {Object.entries(labels).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
      </select></label>
    </div>
    {error ? <p role="alert">History unavailable. {error}</p> : value ?
      <>
        <div className="sample-health" data-state={value.health.state} role="status">
          <strong>{outcome} · {states[value.health.state]}</strong>
          <p>{value.health.reason}</p>
          <small>Provisional · {value.samples.length ? 'Last sample ' + date(value.samples.at(-1)!.observedAt) : 'No samples'}</small>
        </div>
        <details>
          <summary>How to read the indicator</summary>
          <p>Three consecutive five-minute samples confirm a healthy, low or one-sided book.
            A healthy book has at least five shares on each side and a spread of at most four credits.
            Low liquidity means fewer than two shares on a side or a spread of at least ten credits.</p>
          <p>Depth includes all prices. Orders may change between samples, and a fill at the best price is never guaranteed.
            Refresh history to check the latest observation.</p>
        </details>
        <Trend history={value} hours={hours} metric={metric} outcome={outcome} />
      </> : <p>Loading history…</p>}
    <button onClick={() => setRevision(n => n + 1)}>Refresh history</button>
  </>;
}

export function LiquidityHistory({ id }: { id: string }) {
  const [open, setOpen] = useState(false);
  return <details onToggle={e => setOpen(e.currentTarget.open)}>
    <summary>Liquidity history</summary>
    {open && <HistoryPanel id={id} />}
  </details>;
}
