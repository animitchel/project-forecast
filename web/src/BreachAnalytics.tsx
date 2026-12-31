import { useState } from 'react';
import { date, useRead } from './read';
import { downloadCsv } from './downloadCsv';
import { cell } from './watchAnalytics';

type Metrics = {
  episodes: number; active: number; recovered: number; changed: number; disabled: number;
  averageSeconds: number | null; longestSeconds: number | null;
};
type Snapshot = {
  asOf: string; start: string; today: string; summary: Metrics;
  days: (Metrics & { day: string })[];
  subjects: (Metrics & { scope: string; label: string })[];
};

function duration(seconds: number | null) {
  if (seconds == null) return '—';
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor(seconds / 60) % 60;
  return (hours ? hours + 'h ' : '') + (minutes ? minutes + 'm ' : '') + seconds % 60 + 's';
}

export function analyticsCsv(data: Snapshot) {
  const lines: string[] = [];
  function row(...fields: (string | number | undefined)[]) {
    lines.push(fields.map(cell).join(','));
  }
  row('Exposure breach analytics', 'Start WAT', data.start, 'End WAT (partial)', data.today, 'As of', data.asOf);
  row('Scope', 'Label or detection day WAT', 'Detected', 'Still active', 'Recovered', 'Limit changed',
    'Limit disabled', 'Average recovery seconds', 'Longest recovery seconds');
  function metrics(scope: string, label: string, m: Metrics) {
    row(scope, label, m.episodes, m.active, m.recovered, m.changed, m.disabled,
      m.averageSeconds ?? undefined, m.longestSeconds ?? undefined);
  }
  metrics('Summary', 'All scopes', data.summary);
  for (const day of data.days) metrics('Day', day.day, day);
  for (const item of data.subjects) metrics(item.scope, item.label, item);
  return lines.join('\r\n') + '\r\n';
}

function SnapshotView({ data }: { data: Snapshot }) {
  const [index, select] = useState(data.days.length - 1);
  const day = data.days[index]!;
  const m = data.summary;
  const peak = Math.max(1, ...data.days.map(d => d.episodes));
  const recurring = data.subjects.filter(s => s.episodes > 1);
  return <>
    <p>{data.start} to {data.today} WAT · Last day partial. Snapshot taken {date(data.asOf)}.</p>
    <p>Counts each limit first breached in this period. One trade can affect several limits.</p>
    <div className="stress-totals">
      <span>Detected<b>{m.episodes}</b></span>
      <span>Still active<b>{m.active}</b></span>
      <span>Recovered<b>{m.recovered}</b></span>
    </div>
    {m.episodes === 0 ? <p>No breaches detected in this period.</p> : <>
      <p>Limit changed · {m.changed} · Limit disabled · {m.disabled}</p>
      <h4>Observed recovery time</h4>
      {m.averageSeconds == null ? <p>No timed recoveries in this period.</p> :
        <p>Average · {duration(m.averageSeconds)} · Longest · {duration(m.longestSeconds)}</p>}
      <p>Measured from detection to recovery. Changing or disabling a limit is excluded.</p>
      <h4>Daily breaches</h4>
      <div className="risk-bars" aria-hidden="true">{data.days.map(d => <i key={d.day}
        data-selected={day === d} style={{ height: d.episodes * 100 / peak + '%' }} />)}</div>
      <label>Inspect detection day<input type="range" min="0" max={data.days.length - 1}
        value={index} aria-valuetext={day.day} onChange={e => select(e.target.valueAsNumber)} /></label>
      <p aria-live="polite">{day.day} · Detected {day.episodes} · Still active {day.active} · Recovered {day.recovered}</p>
      <h4>Recurring breaches</h4>
      {!recurring.length && <p>No repeated breaches in this period.</p>}
      {recurring.map((s, i) => <article key={i}>
        <strong>{s.scope} · {s.label}</strong>
        <p>{s.episodes} breaches · {s.recovered} recovered · {s.active} active</p>
        {s.averageSeconds != null && <p>Average recovery · {duration(s.averageSeconds)}</p>}
      </article>)}
    </>}
    <button onClick={() => downloadCsv(analyticsCsv(data), 'breach-analytics-' + data.start + '-to-' + data.today + '.csv')}>
      Download breach CSV</button>
    <p className="muted">Private report with daily counts and all affected limits.</p>
  </>;
}

export function BreachAnalytics() {
  const [open, expand] = useState(false);
  const [span, setSpan] = useState(7);
  const [revision, refresh] = useState(0);
  const result = useRead<Snapshot>(open ? '/portfolio/risk/breaches/analytics/' + span : undefined, revision, false);
  return <details className="alert-controls breach-analytics" onToggle={e => expand(e.currentTarget.open)}>
    <summary>Risk alert analytics</summary>
    <div className="list-pills">{[7, 30].map(n => <button key={n} aria-pressed={span === n}
      onClick={() => setSpan(n)}>{n} days</button>)}
      <button onClick={() => refresh(n => n + 1)}>Refresh analytics</button>
    </div>
    {result.error ? <p role="alert">Risk analytics unavailable. Refresh to retry.</p>
      : result.value ? <SnapshotView key={span} data={result.value} /> : <p>Loading risk analytics…</p>}
  </details>;
}
