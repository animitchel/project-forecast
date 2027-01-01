import { useState } from 'react';
import { downloadCsv } from './downloadCsv';
import { useRead } from './read';
import { cell } from './watchAnalytics';

type Day = {
  date: string; opening: number; additions: number; removals: number;
  closing: number; operations: number; undos: number;
};

function exportDays(days: Day[]) {
  const rows = [
    ['Date WAT', 'Today so far', 'Opening', 'Additions', 'Removals', 'Net', 'Closing', 'Operations', 'Undos'],
    ...days.map((d, i) => [d.date, i === days.length - 1 ? 'Yes' : 'No', d.opening, d.additions,
      d.removals, d.closing - d.opening, d.closing, d.operations, d.undos]),
  ];
  downloadCsv(rows.map(row => row.map(cell).join(',')).join('\r\n') + '\r\n', 'collection-activity.csv');
}

function Trend({ path }: { path: string }) {
  const { value: days, error } = useRead<Day[]>(path, 0, false);
  const [selected, select] = useState(0);
  if (error) return <p role="alert">Collection activity unavailable. Refresh to try again.</p>;
  if (!days) return <p role="status">Loading collection activity…</p>;
  if (!days.length) return <p>No tracked days yet.</p>;
  const opening = days[0]!.opening;
  const newest = [...days].reverse();
  const current = newest[0]!.closing;
  const day = newest[selected]!;
  const peak = Math.max(1, ...days.map(d => d.closing));
  const sum = (key: 'additions' | 'removals' | 'operations' | 'undos') =>
    days.reduce((total, d) => total + d[key], 0);
  return <>
    <p><b>{opening} → {current} versions</b> · Net change {current - opening}<br />
      Additions {sum('additions')} · Removals {sum('removals')} · Operations {sum('operations')} · Undos {sum('undos')}</p>
    <button onClick={() => exportDays(days)}>Download collection activity CSV</button>
    <h4>Daily membership</h4>
    <p className="muted">Closing counts in Lagos time (WAT), newest first. Today is still in progress.
      Select a day to inspect its changes.</p>
    <div className="history-days">{newest.map((d, i) =>
      <button key={d.date} aria-pressed={selected === i} onClick={() => select(i)}>
        {d.date}<span aria-hidden="true" style={{ width: (d.closing / peak * 100) + '%', minWidth: 0 }} />
        {d.closing}
      </button>)}</div>
    <p aria-live="polite"><b>{day.date} WAT{selected === 0 && ' · Today so far'}</b><br />
      Opening {day.opening} · Added {day.additions} · Removed {day.removals} · Closing {day.closing}<br />
      Operations {day.operations} · Undos {day.undos}</p>
  </>;
}

export function CollectionAnalytics({ collections, revision }: {
  collections: { id: string; name: string }[]; revision: number;
}) {
  const [open, toggle] = useState(false);
  const [id, choose] = useState('');
  const [days, change] = useState('7');
  const [request, refresh] = useState(0);
  const active = collections.some(c => c.id === id) ? id : '';
  return <details className="collection-analytics" onToggle={e => toggle(e.currentTarget.open)}>
    <summary>Collection activity analytics</summary>
    {open && (collections.length ? <>
      <p>The chart starts on the first tracked day within the selected window.
        Existing and copied versions count towards opening membership. Undoing an addition counts as a removal, and vice versa.</p>
      <div className="alert-options">
        <label>Tracked collection<select value={active} onChange={e => choose(e.target.value)}>
          <option value="">Choose a collection</option>
          {collections.map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
        </select></label>
        <label>Activity window<select value={days} onChange={e => change(e.target.value)}>
          <option value="7">Last 7 days</option><option value="30">Last 30 days</option>
        </select></label>
        <button disabled={!active} onClick={() => refresh(request + 1)}>Refresh collection activity</button>
      </div>
      {active && <Trend key={[active, days, request, revision].join(':')}
        path={'/portfolio/risk/versions/library/collection/' + active + '/analytics?days=' + days} />}
    </> : <p>Create a collection to track its membership.</p>)}
  </details>;
}
