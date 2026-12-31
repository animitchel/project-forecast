import { useState } from 'react';
import { date, useRead } from './read';
import { actions } from './versionActions';
import type { Change } from './VersionSearch';

export type Item = { id: string; name: string };
export type Kind = 'filter' | 'collection';
export type Operation = 'rename' | 'duplicate';
type Member = Pick<Change, 'version' | 'recordedAt' | 'action' | 'profileName'>;
type Page = { members: Member[]; nextBefore: number | null };

function Preview({ path, selected }: { path: string; selected: number[] }) {
  const [pages, navigate] = useState<number[]>([]);
  const [revision, reload] = useState(0);
  const before = pages.at(-1);
  const result = useRead<Page>(path + (before ? '?before=' + before : ''), revision, false);
  const page = result.value;
  const next = page?.nextBefore;
  return <div className="library-preview">
    <button onClick={() => { navigate([]); reload(n => n + 1); }}>Refresh preview</button>
    {result.error ? <p role="alert">Preview unavailable. Refresh to retry.</p>
      : !page ? <p role="status">Loading versions…</p> : <>
        <p aria-live="polite">{page.members.length ? 'Preview page ' + (pages.length + 1) : 'No matching versions.'}</p>
        <ul>{page.members.map(m => <li key={m.version}>
          <strong>Version {m.version} · {actions[m.action]}</strong>{selected.includes(m.version) && ' · Selected'}
          <br />{m.profileName ?? 'Live limits'} · {date(m.recordedAt)}
        </li>)}</ul>
        <div className="list-pills">
          {before && <button onClick={() => navigate(pages.slice(0, -1))}>Newer preview entries</button>}
          {next && <button onClick={() => navigate([...pages, next])}>Older preview entries</button>}
        </div>
      </>}
  </div>;
}

type Props = {
  item: Item; kind: Kind; selected: number[]; revision: number;
  manage(kind: Kind, item: Item, operation: Operation, name: string): void;
};

export function LibraryItem({ item, kind, selected, revision, manage }: Props) {
  const [preview, show] = useState(false);
  const [operation, edit] = useState<Operation>();
  const [name, change] = useState('');
  const label = kind === 'filter' ? 'saved filter' : 'collection';
  function start(action: Operation) {
    change(action === 'rename' ? item.name : '');
    edit(action);
  }
  return <div className="library-item">
    <div className="list-pills">
      <button aria-expanded={preview} onClick={() => show(!preview)}>
        {preview ? 'Hide preview' : kind === 'filter' ? 'Preview filter matches' : 'Preview collection members'}
      </button>
      <button onClick={() => start('rename')}>Rename {label}</button>
      <button onClick={() => start('duplicate')}>Duplicate {label}</button>
    </div>
    {operation && <div>
      <label>New name for {label}<input autoFocus maxLength={60} value={name} onChange={e => change(e.target.value)} /></label>
      {operation === 'duplicate' && <p className="muted">{kind === 'collection'
        ? 'The copy starts with the current members. Later membership changes are independent.'
        : 'The copy uses the same criteria and keeps any link to a collection.'}</p>}
      <div className="list-pills">
        <button disabled={!name.trim() || name.trim() === item.name}
          onClick={() => manage(kind, item, operation, name.trim())}>
          {operation === 'rename' ? 'Save new name' : 'Create copy'}
        </button>
        <button onClick={() => edit(undefined)}>Cancel {operation}</button>
      </div>
    </div>}
    {preview && <Preview key={revision} path={'/portfolio/risk/versions/library/' + kind + '/' + item.id + '/preview'}
      selected={selected} />}
  </div>;
}
