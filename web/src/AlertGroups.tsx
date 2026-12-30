import { useState } from 'react';
import type { Delivery, Notice, useNotifications } from './Notifications';

type Remote = ReturnType<typeof useNotifications>;
const times = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', hour: '2-digit',
  minute: '2-digit', timeZone: 'Africa/Lagos' });
const wat = (time: string | number) => times.format(new Date(time)) + ' WAT';
const reasons = ['Routine', 'Price and trade', 'Large price move', 'Closing update'];

function ChannelStatus({ name, channel }: { name: string; channel?: Delivery }) {
  if (!channel) return null;
  return <p><b>{name}</b> · {channel.state}
    {channel.attempts > 0 && ' · ' + channel.attempts + ' of 3 attempts'}
    {channel.changed && <small>Updated {wat(channel.changed)}</small>}
    {channel.next && <small>Next eligible {wat(channel.next)}</small>}
  </p>;
}

export function deliveryIssue(n: Notice) {
  return [n.email, n.push].some(c =>
    c && ['Failed', 'Unconfirmed', 'Device expired', 'Expired'].includes(c.state));
}

export function DeliveryMonitor({ remote }: { remote: Remote }) {
  const failures = remote.items.filter(deliveryIssue);
  return <>
    {remote.inbox?.snoozes?.map(s => <div key={s.marketId} className="pause-info">
      <span>{s.question}<small>Snoozed until {wat(s.until)}</small></span>
      <button onClick={() => void remote.snooze(s.marketId, 0)}>Resume now</button>
    </div>)}
    <details className="alert-controls delivery-log">
      <summary>Delivery monitor{failures.length > 0 && ' · ' + failures.length + ' need attention'}</summary>
      <p>{remote.items.filter(n => n.pending).length} pending · {failures.length} with delivery issues</p>
      <p className="muted">Email and push for retained alerts. Accepted means the service took the request. Receipt is unconfirmed.</p>
      {remote.items.map(n => <details key={n.id}>
        <summary>{n.market.question} · {wat(n.at)}</summary>
        <p>{n.message}</p>
        <ChannelStatus name="Email" channel={n.email} />
        <ChannelStatus name="Push" channel={n.push} />
      </details>)}
    </details>
  </>;
}

function AlertRow({ item, remote }: { item: Notice; remote: Remote }) {
  return <div className="alert-row">
    <small data-urgent={(item.priority ?? 0) >= 2}>{!item.read && 'Unread · '}{item.priority === 2 && item.kinds.includes('Targets')
      ? 'Price target reached' : reasons[item.priority ?? 0]}</small>
    <a href={'#market/' + item.market.id} onClick={() => remote.mark(item, true)}>
      <strong>{item.message}</strong><time>{wat(item.at)}</time>
    </a>
    <div className="list-pills">
      <button onClick={() => remote.mark(item, !item.read)}>{item.read ? 'Mark unread' : 'Mark read'}</button>
      <button onClick={() => remote.remove(item)}>Dismiss</button>
    </div>
  </div>;
}

export function alertGroups(rows: Notice[], timeline: boolean): Notice[][] {
  // The browser truncates PostgreSQL timestamps to milliseconds. Compare decimal
  // identity strings without losing precision on same-millisecond inserts.
  if (timeline) return [...rows].sort((a, b) => {
    const left = a.id ?? '', right = b.id ?? '';
    return b.at - a.at || right.length - left.length || right.localeCompare(left);
  }).map(n => [n]);
  const groups = new Map<string, Notice[]>();
  // The inbox API ranks unread entries by priority and recency.
  for (const row of rows) {
    const group = groups.get(row.market.id);
    if (group) group.push(row);
    else groups.set(row.market.id, [row]);
  }
  return [...groups.values()].sort((a, b) => Number(!!a[0]?.until) - Number(!!b[0]?.until));
}

export function AlertGroups({ rows, remote }: { rows: Notice[]; remote: Remote }) {
  const [timeline, setTimeline] = useState(false);
  if (!rows.length) return null;
  return <>
    <div className="alert-options"><label>Inbox view<select value={timeline ? 'time' : 'priority'}
      onChange={event => setTimeline(event.target.value === 'time')}>
      <option value="priority">Priority by market</option>
      <option value="time">Newest first</option>
    </select></label></div>
    <ol className="live-list alert-groups" tabIndex={0} aria-label="Recent watchlist alerts">
      {alertGroups(rows, timeline).map(group => {
        const first = group[0]!;
        const unread = group.filter(n => !n.read).length;
        return <li key={timeline ? first.id : first.market.id}>
          <a className="alert-market" href={'#market/' + first.market.id} onClick={() => remote.mark(first, true)}>
            {first.market.question}
          </a>
          {first.until && <small>Snoozed until {wat(first.until)}</small>}
          {group.length > 1 && <div className="list-pills">
            <span>{group.length} alerts · {unread} unread</span>
            {!!unread && <button onClick={() => remote.readGroup(group)}>Mark group read</button>}
          </div>}
          <AlertRow item={first} remote={remote} />
          {group.length > 1 && <details className="alert-controls">
            <summary>More alerts ({group.length - 1})</summary>
            {group.slice(1).map(n => <AlertRow key={n.id} item={n} remote={remote} />)}
          </details>}
          {!first.until && <details className="alert-controls">
            <summary>Snooze market</summary>
            <p className="muted">Pause banners, email and push. Alerts still appear here.</p>
            <div className="list-pills">{[15, 60, 1440].map((m, i) =>
              <button key={m} onClick={() => void remote.snooze(first.market.id, m)}>
                {['15 minutes', '1 hour', '1 day'][i]}
              </button>)}</div>
          </details>}
        </li>;
      })}
    </ol>
  </>;
}
