import { SavePair, SavedPairs, useShortcuts } from './CollectionTracking';
import { CollectionTransfer } from './CollectionTransfer';
import type { Undo } from './BulkReview';
import { useEffect, useMemo, useState } from 'react';
import { ApiError, post } from './api';
import { collectionCsv, compareCollections, groups, type Group, type Snapshot } from './collectionReport';
import { downloadCsv } from './downloadCsv';
import { date } from './read';
import { actions } from './versionActions';

type Collection = { id: string; name: string };
const pageSize = 10;

function Results({ snapshot, swap }: { snapshot: Snapshot; swap: boolean }) {
  const view = useMemo(() => compareCollections(snapshot, swap), [snapshot, swap]);
  const [group, filter] = useState<Group>('All');
  const [start, move] = useState(0);
  const [names, include] = useState(false);
  const rows = view.matching(group);
  const end = Math.min(start + pageSize, rows.length);
  function download(differences: boolean) {
    downloadCsv(collectionCsv(view, differences, names), differences ? 'membership-differences.csv' : 'collection-comparison.csv');
  }
  return <>
    <div className="comparison-grid">
      <p><strong>A · {view.a}</strong><br />Members · {view.totalA}</p>
      <p><strong>B · {view.b}</strong><br />Members · {view.totalB}</p>
    </div>
    <p aria-live="polite">{!view.counts.All ? 'Both collections are empty.'
      : !view.counts.Differences ? 'Both collections contain the same versions.'
      : !view.counts.Shared ? 'No versions in common.'
      : view.counts.Shared + ' shared · ' + view.counts.Differences + ' different'}</p>
    <div className="list-pills">{groups.map(g =>
      <button key={g} aria-pressed={group === g} onClick={() => { filter(g); move(0); }}>{g} ({view.counts[g]})</button>
    )}</div>
    <p aria-live="polite">{rows.length ? group + ' · ' + (start + 1) + '–' + end + ' of ' + rows.length : 'No versions in this group.'}</p>
    <ul>{rows.slice(start, end).map(r => <li key={r.version}>
      <strong>Version {r.version} · {r.membership}</strong><br />
      {actions[r.action]} · {r.profileName ?? 'Live limits'} · {date(r.recordedAt)}
    </li>)}</ul>
    <div className="list-pills">
      {start > 0 && <button onClick={() => move(start - pageSize)}>Newer members</button>}
      {end < rows.length && <button onClick={() => move(end)}>Older members</button>}
    </div>
    <p className="muted">Reports cover all pages and include profile names. Private notes and tags are excluded.</p>
    <label className="version-pick"><input type="checkbox" checked={names}
      onChange={e => include(e.target.checked)} />Include collection names in CSV</label>
    <div className="list-pills">
      <button onClick={() => download(false)}>Download full comparison CSV</button>
      <button onClick={() => download(true)}>Download membership differences CSV</button>
    </div>
  </>;
}

type Updates = { undo: Undo | null; refresh(): void };

type Readout = Snapshot & { through: number };

function Comparison({ shortcuts, left, right, swap, reverse, undo, refresh }: Updates & {
  shortcuts: ReturnType<typeof useShortcuts>; left: string; right: string; swap: boolean; reverse(): void;
}) {
  const [state, set] = useState<Readout | string>();
  const [revision, reload] = useState(0);

  useEffect(() => {
    let cancelled = false;
    void post<Readout>('/portfolio/risk/versions/library/compare', { left, right })
      .then(result => { if (!cancelled) set(result); })
      .catch(error => {
        if (!cancelled) set(error instanceof ApiError && error.status === 413
          ? 'Over 1,000 distinct versions. Choose smaller collections.'
          : 'Comparison unavailable. Refresh or choose another pair.');
      });
    return () => { cancelled = true; };
  }, [left, right, revision]);
  return <>
    <div className="list-pills">
      <button disabled={!state} onClick={() => { set(undefined); reload(n => n + 1); }}>Refresh comparison</button>
      {state && typeof state !== 'string' && <SavePair shortcuts={shortcuts} left={swap ? right : left}
        right={swap ? left : right} through={state.through} />}
      <button disabled={!state || typeof state === 'string'} onClick={reverse}>Swap collections</button>
    </div>
    {!state ? <p role="status">Loading comparison…</p> : typeof state === 'string' ? <p role="alert">{state}</p>
      : <>
        <Results key={String(swap)} snapshot={state} swap={swap} />
        <CollectionTransfer source={swap ? right : left} target={swap ? left : right} undo={undo} refresh={refresh} />
      </>}
  </>;
}

export function CollectionComparison({ collections, revision, undo, refresh }: Updates & { collections: Collection[]; revision: number }) {
  const [open, toggle] = useState(false);
  const shortcuts = useShortcuts(open && collections.length >= 2, revision);
  const [request, reload] = useState(0);
  const [left, first] = useState('');
  const [right, second] = useState('');
  const [swap, reverse] = useState(false);
  function picker(label: string, value: string, other: string, choose: (id: string) => void) {
    return <label>{label}<select value={collections.some(c => c.id === value) ? value : ''} onChange={e => choose(e.target.value)}>
      <option value="">Choose a collection</option>
      {collections.map(c => <option key={c.id} value={c.id} disabled={c.id === other}>{c.name}</option>)}
    </select></label>;
  }
  const ready = left !== right && [left, right].every(id => collections.some(c => c.id === id));
  return <details className="collection-comparison" onToggle={e => toggle(e.currentTarget.open)}>
    <summary>Compare collections</summary>
    {collections.length < 2 ? <p>Create two collections in Saved filters and collections to compare membership.</p> : <>
      {open && <SavedPairs shortcuts={shortcuts} collections={collections} open={pair => {
        first(pair.left);
        second(pair.right);
        reverse(false);
        reload(n => n + 1);
      }} />}
      <p>Choose two collections with up to 1,000 distinct versions. This snapshot ignores search filters and bulk selections.</p>
      <div className="alert-options">
        {picker('Collection A', swap ? right : left, swap ? left : right, swap ? second : first)}
        {picker('Collection B', swap ? left : right, swap ? right : left, swap ? first : second)}
      </div>
      {open && ready && <Comparison shortcuts={shortcuts} key={[left, right, revision, request].join(':')} undo={undo} refresh={refresh} left={left} right={right} swap={swap} reverse={() => reverse(!swap)} />}
    </>}
  </details>;
}
