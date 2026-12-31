import { actions } from './versionActions';
import { useEffect, useMemo, useState } from 'react';
import { ApiError, post } from './api';
import { date } from './read';
import type { Filters } from './VersionSearch';
import { criteria } from './VersionLibrary';
import { historyAnalytics } from './historyStats';
import type { ReportRow } from './historyReport';

function Activity({ rows }: { rows: ReportRow[] }) {
  const { days, live, saved, rollbacks, ranking } = useMemo(() => historyAnalytics(rows), [rows]);
  const [index, select] = useState(0);
  if (!rows.length) return <p>No matching versions to analyse.</p>;
  const [day, versions] = days[index]!;
  const max = Math.max(...days.map(([, list]) => list.length));
  return <>
    <p><b>{rows.length} matching {rows.length === 1 ? 'version' : 'versions'}</b> · Live {live} · Saved {saved}
      {' '}· Active days {days.length} · Rollbacks {rollbacks.length}</p>
    <h4>Daily changes</h4>
    <p className="muted">Active dates only, newest first. Select a date to inspect its versions.</p>
    <div className="history-days">{days.map(([stamp, list], i) =>
      <button key={stamp} aria-pressed={i === index} onClick={() => select(i)}>
        {stamp}<span aria-hidden="true" style={{ width: (list.length / max * 100) + '%' }} />
        {list.length}
      </button>)}</div>
    <div aria-live="polite">
      <h4>{day} WAT</h4>
      {versions.map(v => <p key={v.version}><b>Version {v.version} · {actions[v.action]}</b>
        <br />{v.profileName ?? 'Live limits'} · {date(v.recordedAt)}
        {v.sourceVersion && <> · Restored from {v.sourceSide} version {v.sourceVersion}</>}</p>)}
    </div>
    <h4>Most edited limits</h4>
    <p className="muted">Counts threshold changes across live settings and saved profiles.
      Profile creation, deletion and notification-only edits do not count.</p>
    {ranking.length ? <ol>{ranking.slice(0, 10).map(item =>
      <li key={item.key}>{item.label} · <b>{item.versions.length}</b> · Latest version {item.versions[0]}</li>
    )}</ol> : <p>No threshold edits in these versions.</p>}
    {rollbacks.length > 0 && <details>
      <summary>Rollback activity ({rollbacks.length})</summary>
      {rollbacks.map(v => <p key={v.version}>Version {v.version} · {v.profileName ?? 'Live limits'} · {date(v.recordedAt)}
        <br />Restored from {v.sourceSide} version {v.sourceVersion}</p>)}
    </details>}
  </>;
}

function Snapshot({ filters }: { filters?: Filters }) {
  const [result, set] = useState<ReportRow[] | string>();
  const [revision, refresh] = useState(0);
  useEffect(() => {
    let cancelled = false;
    void post<ReportRow[]>('/portfolio/risk/versions/report', filters ? criteria(filters) : {})
      .then(rows => { if (!cancelled) set(rows); })
      .catch(error => {
        if (!cancelled) set(error instanceof ApiError && error.status === 413
          ? 'Over 1,000 matches. Narrow the search to analyse these versions.'
          : 'History analytics unavailable. Refresh to retry.');
      });
    return () => { cancelled = true; };
  }, [filters, revision]);
  return <>
    <p>Snapshot of all pages of the applied search, up to 1,000 versions. Refresh for later changes.</p>
    <button disabled={!result} onClick={() => { set(undefined); refresh(n => n + 1); }}>Refresh analytics</button>
    {typeof result === 'string' ? <p role="alert">{result}</p>
      : result ? <Activity rows={result} /> : <p role="status">Loading analytics…</p>}
  </>;
}

export function HistoryAnalytics({ filters, available }: { filters?: Filters; available: boolean }) {
  const [open, expand] = useState(false);
  return <details className="history-analytics" onToggle={e => {
    if (e.target === e.currentTarget) expand(e.currentTarget.open);
  }}>
    <summary>Risk history analytics</summary>
    {open && available && <Snapshot key={JSON.stringify(filters)} filters={filters} />}
  </details>;
}
