import { CollectionAlertHistory, lagosTime } from './CollectionAlertHistory';
import { useState } from 'react';
import { ApiError, post } from './api';
import { useRead } from './read';

const library = '/portfolio/risk/versions/library/';
type Shortcut = {
  id: string; left: string; right: string;
  addedA: number; removedA: number; addedB: number; removedB: number;
};
const modes = { OFF: 'Off', ADDITIONS: 'Additions only', REMOVALS: 'Removals only', BOTH: 'Additions and removals' };
type Alert = {
  id: string; name: string; mode: keyof typeof modes; added: number; removed: number; through: number;
  snoozedUntil: string | null; digest: 'OFF' | 'DAILY' | 'WEEKLY';
  events: number; digestAdded: number; digestRemoved: number;
};

function useTracking<T>(path: string, enabled: boolean, revision: number) {
  const [reload, refresh] = useState(0);
  const [busy, wait] = useState(false);
  const [error, fail] = useState('');
  const result = useRead<T[]>(enabled ? library + path : undefined, revision + reload);
  async function update(suffix: string, data?: unknown) {
    wait(true);
    fail('');
    try {
      await post(library + path + suffix, data);
    } catch (e) {
      fail(e instanceof ApiError && e.status === 409 ? 'Pair already saved or shortcut limit reached.'
        : 'Could not confirm the change. Check the latest settings and try again.');
    } finally {
      wait(false);
      refresh(n => n + 1);
    }
  }
  const status = result.error ? <p role="alert">Collection settings unavailable.
    <button onClick={() => refresh(n => n + 1)}>Retry {path}</button></p>
    : error ? <p role="alert">{error}</p> : !result.value ? <p role="status">Loading {path}…</p> : null;
  return { reload, rows: result.error ? undefined : result.value, busy, update, status };
}

export function useShortcuts(enabled: boolean, revision: number) {
  return useTracking<Shortcut>('shortcuts', enabled, revision);
}
type Shortcuts = ReturnType<typeof useShortcuts>;

export function SavedPairs({ shortcuts, collections, open }: {
  shortcuts: Shortcuts; collections: { id: string; name: string }[]; open(pair: Shortcut): void;
}) {
  const names = new Map(collections.map(c => [c.id, c.name]));
  return <div className="saved-pairs">
    <h4>Saved comparisons · {shortcuts.rows?.length ?? '…'}/20</h4>
    {shortcuts.status}
    {shortcuts.rows?.length === 0 && <p>Compare two collections below to save a shortcut.</p>}
    {!!shortcuts.rows?.length && <p className="muted">Changes since saving or marking reviewed include undo. Opening keeps changes unread.</p>}
    {shortcuts.rows?.map(pair => {
      const label = names.get(pair.left) + ' → ' + names.get(pair.right);
      const changed = pair.addedA + pair.removedA + pair.addedB + pair.removedB > 0;
      return <div className="pair-row" key={pair.id}>
        {names.has(pair.left) && names.has(pair.right)
          ? <button onClick={() => open(pair)}>Open {label}</button>
          : <p>Reopen version history to reload collections.</p>}
        {changed ? <strong>A +{pair.addedA} −{pair.removedA} · B +{pair.addedB} −{pair.removedB}</strong>
          : <span>No membership changes</span>}
        <button aria-label={'Remove shortcut ' + label} disabled={shortcuts.busy}
          onClick={() => void shortcuts.update('/' + pair.id + '/remove')}>Remove shortcut</button>
      </div>;
    })}
  </div>;
}

export function SavePair({ shortcuts, left, right, through }: {
  shortcuts: Shortcuts; left: string; right: string; through: number;
}) {
  if (!shortcuts.rows) return null;
  const saved = shortcuts.rows.find(p => p.left === left && p.right === right);
  if (!saved) return <button disabled={shortcuts.busy || shortcuts.rows.length >= 20}
    onClick={() => void shortcuts.update('', { left, right, through })}>Save comparison</button>;
  return <button disabled={shortcuts.busy || !(saved.addedA + saved.removedA + saved.addedB + saved.removedB)}
    onClick={() => void shortcuts.update('/' + saved.id + '/review', { through })}>Mark snapshot reviewed</button>;
}

function Settings({ row, busy, save }: { row: Alert; busy: boolean; save(mode: string): void }) {
  const [mode, choose] = useState<string>(row.mode);
  return <div className="alert-options">
    <label>Notify me about<select value={mode} onChange={e => choose(e.target.value)}>
      {Object.entries(modes).map(([value, text]) => <option key={value} value={value}>{text}</option>)}
    </select></label>
    <button disabled={busy || mode === row.mode} onClick={() => save(mode)}>Save collection alerts</button>
  </div>;
}

function Timing({ row, busy, update }: {
  row: Alert; busy: boolean; update(suffix: string, data: unknown): Promise<void>;
}) {
  const [hours, duration] = useState('1');
  const [digest, select] = useState<string>(row.digest);
  return <>
    <div className="alert-options">
      <label>In-app digest<select value={digest} onChange={e => select(e.target.value)}>
        <option value="OFF">Off</option><option value="DAILY">Daily</option><option value="WEEKLY">Weekly</option>
      </select></label>
      <button disabled={busy || digest === row.digest}
        onClick={() => void update('/' + row.id + '/digest', { digest })}>Save digest</button>
    </div>
    <p className="muted">Snooze pauses reminders and digests. Changes stay in history and return as unread when alerts resume.</p>
    {row.snoozedUntil ? <div className="pair-row">
      <strong>Snoozed until {lagosTime(row.snoozedUntil)}</strong>
      <button disabled={busy} onClick={() => void update('/' + row.id + '/snooze', { hours: 0 })}>Resume alerts</button>
    </div> : <div className="alert-options">
      <label>Snooze for<select value={hours} onChange={e => duration(e.target.value)}>
        <option value="1">1 hour</option><option value="24">1 day</option><option value="168">1 week</option>
      </select></label>
      <button disabled={busy} onClick={() => void update('/' + row.id + '/snooze', { hours: Number(hours) })}>
        Snooze collection alerts
      </button>
    </div>}
  </>;
}

export function CollectionAlerts({ revision = 0 }: { revision?: number }) {
  const [selected, choose] = useState('');
  const { rows, busy, status, update, reload } = useTracking<Alert>('alerts', true, revision);
  const digests = rows?.filter(r => r.digest !== 'OFF' && !r.snoozedUntil);
  const paused = rows?.filter(r => r.snoozedUntil);
  const pending = rows?.filter(r => r.added || r.removed);
  const current = rows?.find(r => r.id === selected) ?? rows?.[0];
  return <details className="collection-alerts">
    <summary>Collection alerts{pending?.length ? ' · ' + pending.length + ' unread' : ''}
      {paused?.length ? ' · ' + paused.length + ' snoozed' : ''}</summary>
    {status}
    {pending?.map(row => <div className="pair-row" key={row.id}>
      <strong>{row.name}</strong>
      <span>{[row.added && row.added + ' added', row.removed && row.removed + ' removed'].filter(Boolean).join(' · ')}</span>
      <button disabled={busy} aria-label={'Acknowledge ' + row.name}
        onClick={() => void update('/' + row.id + '/acknowledge', { through: row.through })}>Acknowledge</button>
    </div>)}
    {current ? <>
      {!pending?.length && <p>No unread collection changes.</p>}
      {!!paused?.length && <div className="list-pills">{paused.map(r =>
        <button key={r.id} onClick={() => choose(r.id)}>Snoozed · {r.name}</button>)}</div>}
      {!!digests?.length && <div className="collection-digests">
        <h4>Your collection digests</h4>
        <p className="muted">Live totals include cleared alerts. Days start at midnight in Lagos and weeks start on Monday.</p>
        {digests.map(r => <div className="pair-row" key={r.id}>
          <strong>{r.name} · {r.digest === 'DAILY' ? 'Today' : 'This week'}</strong>
          <span>{r.events} {r.events === 1 ? 'alert' : 'alerts'} · {r.digestAdded} added · {r.digestRemoved} removed</span>
        </div>)}
      </div>}
      <CollectionAlertHistory collections={rows!} revision={revision + reload} />
      <h4>Alert settings</h4>
      <p className="muted">In-app alerts appear here and in Updates. Changing a setting clears that collection’s unread alerts and tracks future edits, including undo. Turning alerts off also resets snooze and digest settings.</p>
      <label>Alert collection<select value={current.id} onChange={e => choose(e.target.value)}>
        {rows?.map(r => <option key={r.id} value={r.id}>{r.name}</option>)}
      </select></label>
      <Settings key={current.id + current.mode} row={current} busy={busy}
        save={mode => void update('/' + current.id, { mode })} />
      {current.mode !== 'OFF' && <Timing key={current.id + current.digest} row={current} busy={busy} update={update} />}
    </> : rows && <p>Create a collection in Risk version history to set alerts.</p>}
  </details>;
}
