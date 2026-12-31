import { useState } from 'react';
import { ApiError, post } from './api';
import { downloadCsv } from './downloadCsv';
import { historyCsv, type ReportRow } from './historyReport';
import { useRead } from './read';
import type { Filters, Change } from './VersionSearch';

export function criteria(f: Filters) {
  return { ...f, collection: f.collection || null,
    bookmarked: f.bookmarked ? f.bookmarked === 'yes' : null,
    hasNote: f.hasNote ? f.hasNote === 'yes' : null, from: f.from || null, to: f.to || null };
}

type Saved = { id: string; name: string; criteria: ReturnType<typeof criteria> };
type Library = { filters: Saved[]; collections: { id: string; name: string; count: number }[] };
type Picked = { id: string; revision: number; version: number };
const root = '/portfolio/risk/versions';

export function useLibrary() {
  const [revision, reload] = useState(0);
  const library = useRead<Library>(root + '/library', revision, false);
  const [selected, set] = useState<Picked[]>([]);
  function toggle(c: Change) {
    set(old => old.some(p => p.id === c.id) ? old.filter(p => p.id !== c.id)
      : [...old, { id: c.id, revision: c.annotation.revision, version: c.version }]);
  }
  return { ...library, selected, toggle, clear: () => set([]), refresh: () => reload(n => n + 1) };
}

type Props = {
  library: ReturnType<typeof useLibrary>; filters?: Filters; apply(f?: Filters): void; refresh(): void;
};

export function VersionLibrary({ library, filters, apply, refresh }: Props) {
  const [name, rename] = useState('');
  const [saved, choose] = useState('');
  const [collection, pick] = useState('');
  const [tags, change] = useState('');
  const [message, tell] = useState('');
  const [busy, wait] = useState(false);
  const selected = library.selected;
  const data = library.value;
  if (library.error) return <p role="alert">Library unavailable. <button onClick={library.refresh}>Retry library</button></p>;
  if (!data) return <p>Loading library…</p>;
  const filter = data.filters.find(f => f.id === saved);
  const group = data.collections.find(c => c.id === collection);
  function load(item: Saved) {
    const f = item.criteria;
    const choice = (v: boolean | null) => v == null ? '' : v ? 'yes' : 'no';
    apply({ text: f.text ?? '', target: f.target ?? '', action: f.action ?? '', tags: f.tags ?? '',
      matchAll: !!f.matchAll, from: f.from ?? '', to: f.to ?? '', collection: f.collection ?? '',
      bookmarked: choice(f.bookmarked), hasNote: choice(f.hasNote) });
    tell('Applied ' + item.name + '.');
  }
  async function run(task: () => Promise<string>, conflict = 'History changed. Refresh and try again.') {
    wait(true);
    tell('');
    try {
      tell(await task());
    } catch (error) {
      const status = error instanceof ApiError ? error.status : 0;
      tell(status === 413 ? 'Over 1,000 matches. Narrow the search before exporting.'
        : status === 409 ? conflict
        : status === 400 ? 'Check the filters and the limit of 8 tags of 32 characters each per version.'
        : 'Request failed. Refresh the library and check your selection.');
      library.refresh();
      refresh();
    } finally {
      wait(false);
    }
  }
  function create(isFilter: boolean) {
    void run(async () => {
      const id = await post<string>(root + '/library', { name, criteria: isFilter && filters ? criteria(filters) : null });
      if (isFilter) choose(id);
      else pick(id);
      rename('');
      library.refresh();
      return isFilter ? 'Filter saved.' : 'Collection created.';
    }, 'Choose a unique name. You can keep 20 saved filters and 20 collections.');
  }
  function remove(kind: 'collection' | 'filter', item: { id: string; name: string }) {
    if (!window.confirm('Delete ' + kind + ' “' + item.name + '”? All versions will be kept.')) return;
    void run(async () => {
      await post(root + '/library/' + kind + '/' + item.id + '/delete');
      if (kind === 'collection') {
        pick('');
        if (filters?.collection === item.id) apply();
      } else choose('');
      library.refresh();
      return 'Deleted ' + item.name + '.';
    }, 'Delete the saved filters that use this collection first.');
  }
  function bulk(membership: boolean, remove: boolean) {
    void run(async () => {
      await post(root + '/bulk', { picks: selected.map(({ id, revision }) => ({ id, revision })),
        collection: membership ? collection : null, tags: membership ? null : tags, remove });
      library.clear();
      library.refresh();
      refresh();
      return 'Processed ' + selected.length + (selected.length === 1 ? ' selected version.' : ' selected versions.');
    }, 'An annotation changed. Clear and reselect versions before editing tags again.');
  }
  async function report() {
    const rows = await post<ReportRow[]>(root + '/report', filters ? criteria(filters) : {});
    if (!rows.length) return 'No matching versions to download.';
    downloadCsv(historyCsv(rows), 'risk-history-' + rows[0]!.version + '-to-' + rows.at(-1)!.version + '.csv');
    return 'Exported ' + rows.length + (rows.length === 1 ? ' version.' : ' versions.');
  }
  return <div className="version-library">
    <details>
      <summary>Saved filters and collections · {selected.length} selected</summary>
      <fieldset disabled={busy}>
        <legend>Private library</legend>
        <label>New filter or collection name<input maxLength={60} value={name} onChange={e => rename(e.target.value)} /></label>
        <div className="list-pills">
          <button disabled={!name.trim() || !filters} onClick={() => create(true)}>Save applied filter</button>
          <button disabled={!name.trim()} onClick={() => create(false)}>Create collection</button>
        </div>
        <p className="muted">Search first to save the applied filter. Collections keep the versions you add.</p>
        <label>Saved filter<select value={saved} onChange={e => choose(e.target.value)}>
          <option value="">Choose a filter</option>
          {data.filters.map(f => <option key={f.id} value={f.id}>{f.name}</option>)}
        </select></label>
        <div className="list-pills">
          <button disabled={!filter} onClick={() => filter && load(filter)}>Apply saved filter</button>
          <button disabled={!filter} onClick={() => filter && remove('filter', filter)}>Delete saved filter</button>
        </div>
        <label>Manage collection<select value={collection} onChange={e => pick(e.target.value)}>
          <option value="">Choose a collection</option>
          {data.collections.map(c => <option key={c.id} value={c.id}>{c.name} ({c.count})</option>)}
        </select></label>
        <div className="list-pills">
          <button disabled={!group || !selected.length} onClick={() => bulk(true, false)}>Add to collection</button>
          <button disabled={!group || !selected.length} onClick={() => bulk(true, true)}>Remove from collection</button>
          <button disabled={!group} onClick={() => group && remove('collection', group)}>Delete collection</button>
        </div>
        <p>Select up to 50 versions across pages. {selected.length > 0 && 'Selected versions · ' + selected.map(p => p.version).join(', ')}</p>
        <label>Bulk tags<input maxLength={512} placeholder="Comma-separated tags" value={tags} onChange={e => change(e.target.value)} /></label>
        <div className="list-pills">
          <button disabled={!selected.length || !tags.trim()} onClick={() => bulk(false, false)}>Add tags</button>
          <button disabled={!selected.length || !tags.trim()} onClick={() => bulk(false, true)}>Remove tags</button>
          <button disabled={!selected.length} onClick={library.clear}>Clear selection</button>
        </div>
      </fieldset>
    </details>
    <button disabled={busy} onClick={() => void run(report)}>Download risk history CSV</button>
    <p className="muted">All pages of the applied search, up to 1,000 versions. Includes settings and profile names.
      Excludes notes, tags and collection names.</p>
    <p role="status">{message}</p>
  </div>;
}
