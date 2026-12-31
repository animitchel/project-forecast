import { criteria, VersionLibrary, type useLibrary } from './VersionLibrary';
import type { Annotation } from './VersionAnnotation';
import { useEffect, useState } from 'react';
import { VersionReplay } from './ProfileComparison';
import { post } from './api';
import { date, useRead } from './read';
import { downloadCsv } from './downloadCsv';
import { snapshotLabel, versionCsv, versionDiff, type Version } from './versionDiff';

export const actions = {
  DEFAULTS: 'Defaults changed', RULE: 'Rule saved', REMOVE_RULE: 'Rule removed',
  BATCH: 'Limits applied', CREATE: 'Profile created', UPDATE: 'Profile updated',
  DELETE: 'Profile deleted', ROLLBACK: 'Rollback',
};
export type Change = Version & {
  annotation: Annotation; action: keyof typeof actions; profileId: string | null; sourceVersion: number | null; sourceSide: string | null;
};
type Page = { head: number; changes: Change[]; nextBefore: number | null };
export type Filters = { collection: string; text: string; target: string; action: string; from: string; to: string;
  bookmarked: string; hasNote: string; tags: string; matchAll: boolean };

export function useVersionSearch(revision: number) {
  const [filters, setFilters] = useState<Filters>();
  const [cursors, setCursors] = useState<number[]>([]);
  const cursor = cursors.at(-1);
  const root = '/portfolio/risk/versions';
  const latest = useRead<Page>(filters ? undefined : root + (cursor ? '?before=' + cursor : ''), revision);
  const [result, setResult] = useState<{
    filters: Filters; cursor?: number; revision: number; value?: Page; error?: boolean;
  }>();
  useEffect(() => {
    if (!filters) return;
    let cancelled = false;
    const request = { filters, cursor, revision };
    void post<Page>(root + '/search', { ...criteria(filters), before: cursor })
      .then(value => { if (!cancelled) setResult({ ...request, value }); })
      .catch(() => { if (!cancelled) setResult({ ...request, error: true }); });
    return () => { cancelled = true; };
  }, [filters, cursor, revision]);
  const history = !filters ? latest :
    result?.filters === filters && result.cursor === cursor && result.revision === revision ? result : {};
  function search(next?: Filters) {
    setCursors([]);
    setFilters(next);
  }
  return { history, search, cursors, setCursors, filters };
}

export function SearchControls({ search, library, filters, refresh }: {
  search(filters?: Filters): void; library: ReturnType<typeof useLibrary>; filters?: Filters; refresh(): void;
}) {
  const empty: Filters = { collection: '', text: '', target: '', action: '', from: '', to: '', bookmarked: '', hasNote: '', tags: '', matchAll: false };
  const [draft, edit] = useState(empty);
  function apply(next?: Filters) {
    edit(next ?? empty);
    search(next);
  }
  const collections = library.value?.collections ?? [];
  return <><form className="version-search" onSubmit={e => {
    e.preventDefault();
    search(Object.values(draft).some(Boolean) ? { ...draft } : undefined);
  }}>
    <label>Search version history<input type="search" maxLength={120} value={draft.text}
      placeholder="Version, profile, rule, note or tag" onChange={e => edit({ ...draft, text: e.target.value })} /></label>
    <div className="alert-options">
      <label>Filter by collection<select value={draft.collection} onChange={e => edit({ ...draft, collection: e.target.value })}>
        <option value="">All versions</option>
        {draft.collection && !collections.some(c => c.id === draft.collection) &&
          <option disabled value={draft.collection}>Unavailable collection</option>}
        {collections.map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
      </select></label>
      <label>History target<select value={draft.target} onChange={e => edit({ ...draft, target: e.target.value })}>
        <option value="">All settings</option><option value="live">Live limits</option><option value="profile">Saved profiles</option>
      </select></label>
      <label>Change type<select value={draft.action} onChange={e => edit({ ...draft, action: e.target.value })}>
        <option value="">All changes</option>
        {Object.entries(actions).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
      </select></label>
      <label>Bookmark status<select value={draft.bookmarked} onChange={e => edit({ ...draft, bookmarked: e.target.value })}>
        <option value="">All versions</option><option value="yes">Bookmarked</option><option value="no">Not bookmarked</option>
      </select></label>
      <label>Private notes<select value={draft.hasNote} onChange={e => edit({ ...draft, hasNote: e.target.value })}>
        <option value="">Any note status</option><option value="yes">With notes</option><option value="no">Without notes</option>
      </select></label>
      <label>Filter by tags<input value={draft.tags} maxLength={512} placeholder="Comma-separated tags"
        onChange={e => edit({ ...draft, tags: e.target.value })} /></label>
      <label>Tag matching<select value={draft.matchAll ? 'all' : 'any'} onChange={e => edit({ ...draft, matchAll: e.target.value === 'all' })}>
        <option value="any">Any listed tag</option><option value="all">All listed tags</option>
      </select></label>
      <label>Changed from (WAT)<input type="date" max={draft.to || '9999-12-31'} value={draft.from}
        onChange={e => edit({ ...draft, from: e.target.value })} /></label>
      <label>Changed through (WAT)<input type="date" min={draft.from || '0001-01-01'} value={draft.to}
        onChange={e => edit({ ...draft, to: e.target.value })} /></label>
    </div>
    <div className="list-pills">
      <button type="submit">Search versions</button>
      <button type="button" onClick={() => { edit(empty); search(); }}>Clear filters</button>
    </div>
  </form>
    <VersionLibrary library={library} filters={filters} refresh={refresh} apply={apply} />
  </>;
}

export type Picks = { A?: Change; B?: Change };

export function VersionComparison({ picks, select }: { picks: Picks; select(next: Picks): void }) {
  const { A, B } = picks;
  if (!A && !B) return <p>Choose A and B on any two versions to compare them across pages.</p>;
  const changes = A && B ? versionDiff(A, B) : [];
  return <section aria-label="Version comparison" className="version-diff">
    <h3>Version comparison</h3>
    <div aria-live="polite">
      {(['A', 'B'] as const).map(slot => {
        const c = picks[slot];
        return <p key={slot}>{slot} · {c
          ? 'Version ' + c.version + ' · ' + (c.profileName ?? 'Live limits') + ' · ' + date(c.recordedAt) + ' · ' + snapshotLabel(c)
          : 'Choose a version'}</p>;
      })}
      {A && B && <strong>{changes.length ? 'Changed settings · ' + changes.length : 'No differences'}</strong>}
    </div>
    {changes.map((c, i) => <p key={i}><b>{c.scope} · {c.label}</b><br />A · {c.from}<br />B · {c.to}</p>)}
    <div className="list-pills">
      {A && B && <>
        <button onClick={() => select({ A: B, B: A })}>Swap A and B</button>
        <button onClick={() => downloadCsv(versionCsv(A, B),
          'risk-versions-' + A.version + '-to-' + B.version + '.csv')}>Download differences CSV</button>
      </>}
      <button onClick={() => select({})}>Clear comparison</button>
    </div>
    {A && B && <VersionReplay a={A} b={B} />}
  </section>;
}
