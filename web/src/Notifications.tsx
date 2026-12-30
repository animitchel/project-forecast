import { useState } from 'react';
import { post } from './api';
import { useRead } from './read';

type Settings = {
  movement: number; reminder: number; email: boolean; smart: boolean;
  quietStart: string; quietEnd: string; digestAt: string;
};
export type Delivery = { state: string; attempts: number; changed: string | null; next: string | null };
type Entry = {
  priority: number; email: Delivery; push: Delivery;
  id: string; marketId: string; question: string; occurredAt: string;
  kinds: string; message: string; seen: boolean; pending: boolean; emailBatch: string | null; pushBatch: string | null;
};
type Inbox = {
  snoozes: { marketId: string; question: string; until: string }[];
  settings: Settings; emailAvailable: boolean; publicKey: string | null; subscribed: boolean; entries: Entry[];
};
export type Notice = {
  id?: string; market: { id: string; question: string }; at: number; message: string;
  priority?: number; until?: string; email?: Delivery; push?: Delivery;
  read: boolean; kinds: string[]; pending?: boolean;
};

export function useNotifications(enabled: boolean, watched: string[] | undefined) {
  const [revision, reload] = useState(0);
  const [error, setError] = useState('');
  const result = useRead<Inbox>(enabled ? '/notifications' : undefined, revision);
  const inbox = result.error ? undefined : result.value;
  const pauses = new Map(inbox?.snoozes?.map(s => [s.marketId, s.until]));
  const items: Notice[] = (inbox?.entries ?? []).filter(e => watched?.includes(e.marketId)).map(e => ({
    priority: e.priority, until: pauses.get(e.marketId), email: e.email, push: e.push,
    id: e.id, market: { id: e.marketId, question: e.question }, at: Date.parse(e.occurredAt),
    message: e.message, kinds: e.kinds.split(','), read: e.seen, pending: e.pending,
  }));

  async function save(path: string, body: unknown) {
    setError('');
    try {
      await post('/notifications/' + path, body);
      reload(n => n + 1);
      return true;
    } catch {
      setError('Could not confirm this change. Check your notification settings and try again.');
      return false;
    }
  }
  function change(action: string, rows: Notice[]) {
    if (rows.length) void save('actions', { action, ids: rows.map(n => n.id) });
  }
  const unread = items.filter(n => !n.read && !n.until);
  return { inbox, items, unread, save,
    snooze: (marketId: string, minutes: number) => save('snooze', { marketId, minutes }),
    readGroup: (group: Notice[]) => change('read', group.filter(n => !n.read)),
    error: result.error ? 'Notifications unavailable. Retrying…' : error,
    mark: (n: Notice, read: boolean) => change(read ? 'read' : 'unread', [n]),
    markAll: () => change('read', unread), clear: () => change('dismiss', items),
    remove: (n: Notice) => change('dismiss', [n]) };
}

export function NotificationSettings({ inbox, save }: { inbox: Inbox; save: ReturnType<typeof useNotifications>['save'] }) {
  const [draft, setDraft] = useState<Settings>();
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const value = draft ?? inbox.settings;
  const quiet = !!(value.quietStart || value.quietEnd);
  const invalid = quiet && (!value.quietStart || !value.quietEnd || value.quietStart === value.quietEnd);
  function edit(change: Partial<Settings>) {
    setDraft({ ...value, ...change });
    setMessage('');
  }
  async function apply() {
    setBusy(true);
    const saved = await save('settings', value);
    setBusy(false);
    setMessage(saved ? 'Notification preferences saved.' : '');
    if (saved) setDraft(undefined);
  }
  const supported = 'Notification' in window && 'PushManager' in window && 'serviceWorker' in navigator;
  async function device() {
    setBusy(true);
    setMessage('');
    try {
      if (inbox.subscribed) {
        if (await save('device', { endpoint: '' })) setMessage('Push disabled for this account.');
        return;
      }
      if (!inbox.publicKey || !supported) return;
      if (await Notification.requestPermission() !== 'granted') {
        setMessage('Permission was not granted. You can change this in your browser settings.');
        return;
      }
      await navigator.serviceWorker.register('/notification-worker.js', { scope: '/' });
      const registration = await navigator.serviceWorker.ready;
      const subscription = await registration.pushManager.subscribe({
        userVisibleOnly: true, applicationServerKey: inbox.publicKey,
      });
      if (await save('device', { endpoint: subscription.endpoint })) setMessage('Push enabled on this browser.');
    } catch {
      setMessage('Could not register this browser. Check its permissions and push support.');
    } finally { setBusy(false); }
  }

  return <details className="alert-controls delivery-settings">
    <summary>Notification preferences</summary>
    <fieldset disabled={busy}>
      <legend>Watchlist defaults</legend>
      <p className="muted">Individual market settings take priority. Manage trade updates in Account.</p>
      <div className="alert-options">
        <label>Ask change per update<select value={value.movement} onChange={e => edit({ movement: Number(e.target.value) })}>
          <option value="1">Any change</option><option value="3">3+ credits</option><option value="5">5+ credits</option>
          <option value="10">10+ credits</option><option value="0">Off</option>
        </select></label>
        <label>Closing reminder<select value={value.reminder} onChange={e => edit({ reminder: Number(e.target.value) })}>
          <option value="15">15 minutes before</option><option value="60">1 hour before</option>
          <option value="1440">1 day before</option><option value="0">Off</option>
        </select></label>
      </div>
      <h3>Delivery schedule</h3>
      <p className="muted">All times are in Lagos (WAT). The inbox updates immediately.</p>
      <label className="check"><input type="checkbox" checked={!!value.smart}
        onChange={e => edit({ smart: e.target.checked })} />Smart scheduling</label>
      <p className="muted">Group routine alerts every five minutes. Closing reminders skip the wait outside quiet hours.</p>
      <label className="check"><input type="checkbox" checked={quiet}
        onChange={e => edit(e.target.checked ? { quietStart: '22:00', quietEnd: '07:00' } : { quietStart: '', quietEnd: '' })} />
        Quiet hours</label>
      {quiet && <>
        <div className="alert-options">
          <label>Quiet from<input type="time" required value={value.quietStart}
            onChange={e => edit({ quietStart: e.target.value })} /></label>
          <label>Resume at<input type="time" required value={value.quietEnd}
            onChange={e => edit({ quietEnd: e.target.value })} /></label>
        </div>
        {invalid ? <p className="error" role="alert">Choose two different times.</p> :
          <p className="muted">Email and push pause until {value.quietEnd}{value.quietStart > value.quietEnd ? ' the next day' : ''}.</p>}
      </>}
      <h3>Email</h3>
      <label className="check"><input type="checkbox" checked={value.email} disabled={!inbox.emailAvailable && !value.email}
        onChange={e => edit({ email: e.target.checked })} />Email watchlist alerts</label>
      <p className="muted">{inbox.emailAvailable ? 'Only your local simulation mailbox receives email.' : 'Local email delivery is disabled.'}</p>
      <div className="alert-options">
        <label>Email frequency<select value={value.digestAt ? 'daily' : 'alerts'}
          onChange={e => edit({ digestAt: e.target.value === 'daily' ? '08:00' : '' })}>
          <option value="alerts">Follow alert schedule</option><option value="daily">Daily digest</option>
        </select></label>
        {value.digestAt && <label>Digest time<input type="time" value={value.digestAt} required
          onChange={e => { if (e.target.value) edit({ digestAt: e.target.value }); }} /></label>}
      </div>
      {value.digestAt && <p className="muted">One summary of your watchlist changes. Quiet hours delay the digest.
        {!value.email && ' Enable email to receive it.'}</p>}
      <button disabled={!draft || invalid} onClick={() => void apply()}>Save notification preferences</button>
    </fieldset>
    <h3>Browser push</h3>
    <p className="muted">{!inbox.publicKey ? 'Push delivery is disabled on this server.' : !supported ?
      'This browser does not support push.' : inbox.subscribed ? 'One browser is registered. Disable push before changing devices.' :
      'Receive a private reminder even when this tab is closed. Use a personal device.'}</p>
    <button disabled={busy || (!inbox.subscribed && (!inbox.publicKey || !supported))} onClick={() => void device()}>
      {inbox.subscribed ? 'Disable push' : 'Enable push on this browser'}
    </button>
    <p role="status">{message}</p>
  </details>;
}

export function NotificationAnalytics({ entries }: { entries: Entry[] }) {
  const read = entries.filter(e => e.seen).length;
  const batches = (key: 'emailBatch' | 'pushBatch') => new Set(entries.map(e => e[key]).filter(Boolean)).size;
  return <details className="alert-controls notification-stats">
    <summary>Notification analytics</summary>
    {!entries.length ? <p>Save a market to start tracking your alerts.</p> : <>
      <p><strong>{read} of {entries.length} read</strong> · {Math.round(100 * read / entries.length)}%</p>
      <dl>
        {['Prices', 'Targets', 'Closing', 'Trades'].map(kind =>
          <div key={kind}><dt>{kind}</dt><dd>{entries.filter(e => e.kinds.split(',').includes(kind)).length}</dd></div>)}
        <div><dt>Pending alerts</dt><dd>{entries.filter(e => e.pending).length}</dd></div>
        <div><dt>Emails accepted</dt><dd>{batches('emailBatch')}</dd></div>
        <div><dt>Push requests accepted</dt><dd>{batches('pushBatch')}</dd></div>
      </dl>
      <p className="muted">Only alerts still in your inbox count. One alert can cover several types.
        A digest counts once. Acceptance by a delivery service does not confirm receipt or opening.</p>
    </>}
  </details>;
}
