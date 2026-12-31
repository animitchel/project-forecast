import { useMemo, useState } from 'react';
import { date, useRead } from './read';
import { comparisonCsv, profileOptions, replay, type ComparisonSnapshot } from './replayLimits';
import { downloadCsv } from './downloadCsv';

function Results({ snapshot }: { snapshot: ComparisonSnapshot }) {
  const options = useMemo(() => profileOptions(snapshot), [snapshot]);
  const [left, pickLeft] = useState('current');
  const [right, pickRight] = useState(options[1]!.id);
  const [span, changeSpan] = useState(7);
  const [selected, inspect] = useState('');
  const compare = useMemo(() => [left, right].map(id => {
    const item = options.find(p => p.id === id);
    return item && replay(item, snapshot.history, span);
  }), [options, left, right, snapshot, span]);
  const [a, b] = compare;
  function picker(label: string, id: string, choose: (id: string) => void) {
    return <label>{label}<select value={id} onChange={e => choose(e.target.value)}>
      {!options.some(p => p.id === id) && <option value={id} disabled>Profile unavailable</option>}
      {options.map(p => <option key={p.id} value={p.id}>{p.name}</option>)}
    </select></label>;
  }
  if (!snapshot.history.length) return <p>No trading history yet. Comparisons begin with your first fill.</p>;
  const index = a?.days.findIndex(d => d.day === selected) ?? -1;
  const day = index < 0 ? (a?.days.length ?? 1) - 1 : index;
  return <>
    <p>Snapshot taken {date(snapshot.asOf)}. Each profile uses the same daily holdings. Templates keep
      your current total limit and individual rules.</p>
    <div className="alert-options">
      {picker('Profile A', left, pickLeft)}
      {picker('Profile B', right, pickRight)}
    </div>
    <div className="list-pills">{[7, 30].map(n => <button key={n} aria-pressed={span === n}
      onClick={() => { changeSpan(n); inspect(''); }}>{n} days</button>)}</div>
    {!a || !b || left === right ? <p>Choose two different available profiles.</p> : <>
      <p>{a.days[0]!.day} to {a.days.at(-1)!.day} WAT · Latest day partial.
        Daily snapshots can miss changes within a day.</p>
      <div className="comparison-grid" aria-live="polite">{[a, b].map((r, i) => {
        const limits = r.profile.limits;
        return <article key={r.profile.id}>
          <strong>{i ? 'B' : 'A'} · {r.profile.name}</strong>
          <p>Defaults · Market {limits.marketPercent}% · Category {limits.categoryPercent}% · Total {limits.totalShares.toLocaleString('en')} shares</p>
          <b>{r.daysAtLimit} of {r.days.length} days at a limit</b>
          <p>Distinct limits · {r.distinct}<br />New crossings · {r.crossings}</p>
          {r.distinct > 0 && <details>
            <summary>Limits met across the period</summary>
            {[...r.affected].map(([key, item]) => <p key={key}>
              <b>{item.count} {item.count === 1 ? 'day' : 'days'}</b> · First met {item.first} · {item.text}
            </p>)}
          </details>}
        </article>;
      })}</div>
      <p>A crossing starts when a limit is met after a day below it. Limits already met on the first day
        count as active, with no new crossing.</p>
      <label>Inspect comparison day<select value={day} onChange={e => inspect(a.days[Number(e.target.value)]!.day)}>
        {a.days.map((d, i) => <option key={d.day} value={i}>{d.day} · A {d.hits.length} · B {b.days[i]!.hits.length}</option>)}
      </select></label>
      <div aria-live="polite">
        <p>{BigInt(a.days[day]!.total).toLocaleString('en')} directional shares · Limits met</p>
        <div className="comparison-grid">{[a, b].map((r, i) => {
          const hits = r.days[day]!.hits;
          return <article key={r.profile.id}>
            <strong>{i ? 'B' : 'A'} · {hits.length} limits met</strong>
            {hits.map(h => <p key={h.key}><b>{h.state}</b> · {h.text}</p>)}
          </article>;
        })}</div>
      </div>
      <button onClick={() => downloadCsv(comparisonCsv(snapshot.asOf, a, b),
        'profile-comparison-' + a.days[0]!.day + '-to-' + a.days.at(-1)!.day + '.csv')}>Download comparison CSV</button>
      <p className="muted">Private export includes profile names, thresholds and daily results.</p>
    </>}
  </>;
}

function Snapshot() {
  const [revision, refresh] = useState(0);
  const result = useRead<ComparisonSnapshot>('/portfolio/risk/profiles/comparison', revision, false);
  return <>
    <button onClick={() => refresh(n => n + 1)}>Refresh comparison</button>
    {result.error ? <p role="alert">Comparison unavailable. Refresh to retry.</p>
      : result.value ? <Results snapshot={result.value} /> : <p>Loading comparison…</p>}
  </>;
}

export function ProfileComparison() {
  const [open, toggle] = useState(false);
  return <details className="alert-controls profile-comparison" onToggle={e => toggle(e.currentTarget.open)}>
    <summary>Compare risk profiles</summary>
    <p>See which limits would have been met, including muted rules. This comparison leaves settings and alerts unchanged.</p>
    {open && <Snapshot />}
  </details>;
}
