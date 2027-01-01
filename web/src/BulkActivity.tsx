import { useEffect, useState } from 'react';
import { ApiError, post } from './api';
import { date } from './read';
import { downloadCsv } from './downloadCsv';
import { cell } from './watchAnalytics';

const root = '/portfolio/risk/versions/bulk/activity';
const operations = {
  ADD_TAGS: 'Add tags', REMOVE_TAGS: 'Remove tags',
  MERGE_MEMBERS: 'Merge collections', SYNC_MEMBERS: 'Synchronise collections',
  ADD_MEMBERS: 'Add to collection', REMOVE_MEMBERS: 'Remove from collection',
};
type Entry = { entry: number; recordedAt: string; operation: keyof typeof operations; undo: boolean;
  original: number | null; collectionName: string | null; versions: number[] };
type Page = { entries: Entry[]; nextBefore: number | null };

function activityCsv(entries: Entry[]) {
  const rows = [['Activity', 'Recorded UTC', 'Event', 'Original operation', 'Original activity', 'Changed versions', 'Version numbers']];
  for (const e of entries) rows.push([String(e.entry), e.recordedAt, e.undo ? 'Undo' : 'Applied', operations[e.operation],
    String(e.original ?? ''), String(e.versions.length), e.versions.join(', ')]);
  return rows.map(row => row.map(cell).join(',')).join('\r\n') + '\r\n';
}

const empty = { operation: '', event: '', version: '' };
function Timeline() {
  const [draft, edit] = useState(empty);
  const [filter, setFilter] = useState(empty);
  const [pages, navigate] = useState<number[]>([]);
  const [revision, reload] = useState(0);
  const [result, show] = useState<Page | 'error'>();
  const [busy, wait] = useState(false);
  const [message, tell] = useState('');
  const before = pages.at(-1);
  const query = { operation: filter.operation, undo: filter.event ? filter.event === 'undo' : null,
    version: filter.version ? Number(filter.version) : null };
  useEffect(() => {
    let cancelled = false;
    void post<Page>(root, { ...query, before }).then(data => {
      if (!cancelled) show(data);
    }).catch(() => { if (!cancelled) show('error'); });
    return () => { cancelled = true; };
  }, [filter, before, revision]);
  function search(next: typeof empty, cursors: number[] = []) {
    show(undefined);
    tell('');
    setFilter(next);
    navigate(cursors);
    reload(n => n + 1);
  }
  async function download() {
    wait(true);
    tell('');
    try {
      const { entries } = await post<Page>(root + '?report=true', query);
      if (!entries.length) return tell('No matching activity to download.');
      downloadCsv(activityCsv(entries), 'bulk-activity.csv');
    } catch (error) {
      tell(error instanceof ApiError && error.status === 413
        ? 'Over 1,000 matches. Narrow the activity filters.' : 'Download unavailable. Try again.');
    } finally {
      wait(false);
    }
  }
  const page = result && result !== 'error' ? result : undefined;
  const next = page?.nextBefore;
  return <>
    <p>Completed library changes since activity tracking began. Only affected versions are listed.
      These filters are separate from the risk version search.</p>
    <form className="version-search" onSubmit={e => { e.preventDefault(); search(draft); }}>
      <div className="alert-options">
        <label>Original operation<select value={draft.operation} onChange={e => edit({ ...draft, operation: e.target.value })}>
          <option value="">All operations</option>
          {Object.entries(operations).map(([id, title]) => <option key={id} value={id}>{title}</option>)}
        </select></label>
        <label>Activity type<select value={draft.event} onChange={e => edit({ ...draft, event: e.target.value })}>
          <option value="">All activity</option><option value="apply">Applied</option><option value="undo">Undo</option>
        </select></label>
        <label>Affected version<input type="number" min="1" max={Number.MAX_SAFE_INTEGER} value={draft.version}
          onChange={e => edit({ ...draft, version: e.target.value })} /></label>
      </div>
      <div className="list-pills">
        <button disabled={busy} type="submit">Filter activity</button>
        <button disabled={busy} type="button" onClick={() => { edit(empty); search(empty); }}>Clear activity filters</button>
      </div>
    </form>
    {!result ? <p role="status">Loading activity…</p> : result === 'error'
      ? <p role="alert">Activity unavailable. <button onClick={() => search(filter)}>Retry activity</button></p>
      : !result.entries.length ? <p>No matching bulk activity.</p> : <>
        <p aria-live="polite">Page {pages.length + 1} · {operations[filter.operation as keyof typeof operations] ?? 'All operations'}
          {filter.event && (filter.event === 'undo' ? ' · Undo' : ' · Applied')}{filter.version && ' · Version ' + filter.version}</p>
        <ol className="bulk-events">{result.entries.map(e => <li key={e.entry}>
          <strong>#{e.entry} · {e.undo ? 'Undo' : 'Applied'} · {operations[e.operation]}</strong>
          <br />{date(e.recordedAt)}{e.operation.endsWith('_MEMBERS') && ' · ' + (e.collectionName ?? 'Deleted collection')}
          {e.undo && <div>{e.original ? 'Reverses activity #' + e.original : 'Original change predates tracking'}</div>}
          <div>Affected versions · {e.versions.join(', ')}</div>
        </li>)}</ol>
        <div className="list-pills">
          {before && <button disabled={busy} onClick={() => search(filter, pages.slice(0, -1))}>Newer activity</button>}
          {next && <button disabled={busy} onClick={() => search(filter, [...pages, next])}>Older activity</button>}
          <button disabled={busy} onClick={() => void download()}>Download activity CSV</button>
        </div>
        <p className="muted">Exports all filtered pages up to 1,000 events. Names, notes and tags are excluded.</p>
        {message && <p role="alert">{message}</p>}
      </>}
  </>;
}

export function BulkActivity({ revision }: { revision: number }) {
  const [open, toggle] = useState(false);
  return <details className="bulk-activity" onToggle={e => toggle(e.currentTarget.open)}>
    <summary>Bulk activity history</summary>
    {open && <Timeline key={revision} />}
  </details>;
}
