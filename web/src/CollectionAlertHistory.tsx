import { useLayoutEffect, useRef, useState } from 'react';
import { api, ApiError } from './api';
import { collectionAlertCsv, type AlertRow } from './collectionAlertReport';
import { downloadCsv } from './downloadCsv';
import { useRead } from './read';

const wat = new Intl.DateTimeFormat('en-GB', {
  dateStyle: 'medium', timeStyle: 'short', timeZone: 'Africa/Lagos',
});
export function lagosTime(value: string) {
  return wat.format(new Date(value)) + ' WAT';
}

type Event = {
  entry: number; name: string; recordedAt: string; undo: boolean;
  added: number; removed: number; unread: boolean;
};
type Summary = { total: number; unread: number; undos: number; added: number; removed: number; days: number };
type Page = { events: Event[]; next: number | null; summary: Summary };
type Collection = { id: string; name: string };
const empty = { collection: '', direction: '', unread: '', undo: '', from: '', to: '' };

function Reports({ summary, query }: { summary: Summary; query: string }) {
  const [busy, wait] = useState(false);
  const [message, tell] = useState('');
  const request = useRef<AbortController | null>(null);
  useLayoutEffect(() => () => request.current?.abort(), []);

  async function download(daily: boolean) {
    const controller = new AbortController();
    request.current = controller;
    wait(true);
    tell('');
    try {
      const rows = await api<AlertRow[]>('/portfolio/risk/versions/library/alerts/report?' + query,
        { signal: controller.signal });
      if (controller.signal.aborted) return;
      if (!rows.length) return tell('No alerts still match these filters.');
      downloadCsv(collectionAlertCsv(rows, daily), daily ? 'collection-alert-days.csv' : 'collection-alerts.csv');
      tell('Exported ' + rows.length + (rows.length === 1 ? ' alert.' : ' alerts.'));
    } catch (error) {
      if (!controller.signal.aborted) tell(error instanceof ApiError && error.status === 413
        ? 'More than 1,000 alerts. Narrow the filters to download.' : 'Alert report unavailable. Try again.');
    } finally {
      if (!controller.signal.aborted) wait(false);
    }
  }

  const { total, unread, undos, added, removed, days } = summary;
  return <section aria-label="Filtered alert summary">
    <h4>Matching alerts · {total.toLocaleString('en-GB')}</h4>
    <p>Unread {unread} · Cleared {total - unread} · Active days {days}<br />
      Edits {total - undos} · Undos {undos} · Additions {added} · Removals {removed}</p>
    <p className="muted">Totals cover all pages. Mixed alerts count once and include both notified directions.</p>
    {total > 1000 ? <p>Narrow the filters to 1,000 alerts or fewer to download.</p> : <>
      <p className="muted">Downloads use the latest matching alerts in Lagos time and omit collection names and IDs.</p>
      <div className="list-pills">
        <button disabled={busy} onClick={() => void download(false)}>Download alert history CSV</button>
        <button disabled={busy} onClick={() => void download(true)}>Download daily totals CSV</button>
      </div>
    </>}
    <span role="status">{busy ? 'Preparing report…' : message}</span>
  </section>;
}

function Timeline({ collections, revision }: { collections: Collection[]; revision: number }) {
  const [filters, edit] = useState(empty);
  const [pages, navigate] = useState<number[]>([]);
  const [retry, refresh] = useState(0);
  const invalid = !!filters.to && filters.from > filters.to;
  const query = new URLSearchParams(Object.entries(filters).filter(([, value]) => value));
  const reportQuery = query.toString();
  const before = pages.at(-1);
  if (before) query.set('before', String(before));
  const { value, error } = useRead<Page>(invalid ? undefined :
    '/portfolio/risk/versions/library/alerts/history?' + query, revision + retry);
  function change(next: typeof empty) {
    edit(next);
    navigate([]);
  }
  function picker(label: string, key: keyof typeof empty, options: [string, string][]) {
    return <label>{label}<select value={filters[key]} onChange={e => change({ ...filters, [key]: e.target.value })}>
      <option value="">All</option>
      {options.map(([id, text]) => <option key={id} value={id}>{text}</option>)}
    </select></label>;
  }
  return <div className="collection-timeline">
    <p>Matching changes, newest first. Cleared includes acknowledged alerts and changes cleared by a setting update.</p>
    <div className="alert-options">
      {picker('History collection', 'collection', collections.map(c => [c.id, c.name]))}
      {picker('Change direction', 'direction', [['ADDITIONS', 'Additions'], ['REMOVALS', 'Removals']])}
      {picker('Read status', 'unread', [['true', 'Unread'], ['false', 'Cleared']])}
      {picker('Alert action', 'undo', [['false', 'Edit'], ['true', 'Undo']])}
      <label>From (WAT)<input type="date" value={filters.from}
        onChange={e => change({ ...filters, from: e.target.value })} /></label>
      <label>Through (WAT)<input type="date" value={filters.to}
        onChange={e => change({ ...filters, to: e.target.value })} /></label>
    </div>
    <button onClick={() => change(empty)}>Clear alert history filters</button>
    {invalid ? <p role="alert">Choose an end date on or after the start date.</p>
      : error ? <p role="alert">Alert history unavailable. <button onClick={() => refresh(n => n + 1)}>Retry history</button></p>
      : !value ? <p role="status">Loading alert history…</p>
      : <>
        {value.summary.total > 0 && <Reports key={reportQuery} query={reportQuery} summary={value.summary} />}
        {!value.events.length && <p role="status">{before ? 'No older matching alerts.' : 'No matching collection alerts.'}</p>}
        {value.events.map(row => <div key={row.entry} className="pair-row">
          <strong>{row.name} · {row.unread ? 'Unread' : 'Cleared'}</strong>
          <span>{row.undo ? 'Undo' : 'Edit'} · {row.added} added · {row.removed} removed</span>
          <time dateTime={row.recordedAt}>{lagosTime(row.recordedAt)}</time>
        </div>)}
        <div className="list-pills">
          {!!before && <button onClick={() => navigate(pages.slice(0, -1))}>Newer alerts</button>}
          {value.next && <button onClick={() => navigate([...pages, value.next!])}>Older alerts</button>}
        </div>
      </>}
  </div>;
}

export function CollectionAlertHistory(props: { collections: Collection[]; revision: number }) {
  const [open, toggle] = useState(false);
  return <>
    <button aria-expanded={open} onClick={() => toggle(!open)}>Collection alert history</button>
    {open && <Timeline {...props} />}
  </>;
}
