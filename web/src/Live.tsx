import { CatchUp, InboxSearch, hasFilters, initialFilters, searchAlerts } from './InboxSearch';
import { AlertGroups, DeliveryMonitor } from './AlertGroups';
import { NotificationAnalytics, NotificationSettings, useNotifications, type Notice } from './Notifications';
import { defaults, priceChanges, type Rules } from './WatchRules';
import { useEffect, useRef, useState } from 'react';
import type { Market, MarketDetail } from './api';
import { date, useRead } from './read';
import { Icon } from './Icon';

export function useLive() {
  const [state, setState] = useState('Connecting');
  useEffect(() => {
    let socket: WebSocket | undefined;
    let timer: number;
    let attempts = 0;
    let recovering = false;
    const exchange = () => window.dispatchEvent(new Event('forecast-refresh'));
    const practice = () => window.dispatchEvent(new Event('forecast-practice'));
    function refresh() {
      exchange();
      practice();
    }
    function stop() {
      clearTimeout(timer);
      const old = socket;
      socket = undefined;
      old?.close();
    }
    function retry() {
      stop();
      recovering = true;
      setState(navigator.onLine ? 'Polling' : 'Offline');
      if (navigator.onLine) timer = window.setTimeout(connect, Math.min(30000, 1000 * 2 ** attempts++) + Math.random() * 500);
    }
    function connect() {
      stop();
      if (!navigator.onLine) return retry();
      try {
        const ws = new WebSocket('/api/live');
        socket = ws;
        timer = window.setTimeout(retry, 8000);
        ws.onmessage = event => {
          if (socket !== ws) return;
          clearTimeout(timer);
          timer = window.setTimeout(retry, 30000);
          if (event.data === 'ready') {
            setState('Live');
            attempts = 0;
            if (recovering) refresh();
            recovering = false;
          } else if (event.data === 'market') exchange();
          else if (event.data === 'practice') practice();
        };
        ws.onclose = () => { if (socket === ws) retry(); };
      } catch { retry(); }
    }
    function resume() {
      if (document.hidden) return;
      refresh();
      if (!socket) connect();
    }
    connect();
    window.addEventListener('online', connect);
    window.addEventListener('offline', retry);
    document.addEventListener('visibilitychange', resume);
    return () => {
      stop();
      window.removeEventListener('online', connect);
      window.removeEventListener('offline', retry);
      document.removeEventListener('visibilitychange', resume);
    };
  }, []);
  return state;
}

export function useAlerts(markets: Market[] | undefined, stale: boolean, watched: string[] | undefined, trades: boolean, rules: Rules | undefined, reading: boolean, persistent: boolean) {
  const remote = useNotifications(persistent, watched);
  const [threshold, setThreshold] = useState(1);
  const [minutes, setMinutes] = useState(60);
  const [items, setItems] = useState<Notice[]>([]);

  const previous = useRef(new Map<string, Market>());
  const reminded = useRef(new Map<string, string>());
  useEffect(() => {
    if (persistent) return;
    if (stale) {
      previous.current.clear();
      return;
    }
    const now = Date.now();
    const next = new Map<string, Market>();
    const fresh: Notice[] = [];
    for (const market of markets ?? []) {
      const { id, closesAt, status } = market;
      if (!watched?.includes(id)) continue;
      next.set(id, market);
      const rule = rules?.[id] ?? defaults;
      if (rule.muted) continue;
      const reminder = rule.reminder < 0 ? minutes : rule.reminder;
      const kinds: string[] = [];
      const before = previous.current.get(id);
      const changes: string[] = [];
      const left = Date.parse(closesAt) - now;
      if (status === 'OPEN' && left > 0) {
        if (before) changes.push(...priceChanges(before, market, rule, threshold));
        if (changes.length) kinds.push('Prices');
        if (left <= reminder * 60000 && reminded.current.get(id) !== closesAt) {
          reminded.current.set(id, closesAt);
          kinds.push('Closing');
          changes.push('Closes soon · ' + date(closesAt));
        }
      } else if (reminder && before?.status === 'OPEN' && status === 'CLOSED') {
        kinds.push('Closing');
        changes.push('Market closed');
      }
      if (before && trades && market.volume > before.volume) {
        kinds.push('Trades');
        const count = market.volume - before.volume;
        changes.push(count.toLocaleString('en') + (count === 1 ? ' share traded' : ' shares traded'));
      }
      if (changes.length) fresh.push({ market, kinds, read: reading, message: changes.join(' · '), at: now });
    }
    previous.current = next;
    for (const id of reminded.current.keys()) if (!next.has(id)) reminded.current.delete(id);
    setItems(old => [...fresh, ...old.filter(n => next.has(n.market.id))
      .map(n => reading ? { ...n, read: true } : n)].slice(0, 30));
  }, [markets, watched, trades, threshold, minutes, reading, stale, rules, persistent]);
  const visible = stale ? [] : items;
  const local = { items: visible,
    unread: visible.filter(n => !n.read),
    mark: (notice: Notice, read: boolean) => setItems(old => old.map(n => n === notice ? { ...n, read } : n)),
    markAll: () => setItems(old => old.map(n => ({ ...n, read: true }))),
    remove: (notice: Notice) => setItems(old => old.filter(n => n !== notice)),
    clear: () => setItems([]) };
  return { ...(persistent ? remote : local), threshold, minutes, setThreshold, setMinutes, remote: persistent ? remote : undefined };
}

export function AlertCentre({ alerts, pilot, news }: { alerts: ReturnType<typeof useAlerts>; pilot: boolean; news: number }) {
  const [filters, setFilters] = useState(initialFilters);
  const filtered = !!alerts.remote && hasFilters(filters);
  const rows = searchAlerts(alerts.items, filters, Date.now());
  const matches = rows.filter(n => !n.read && !n.until);
  return <section className="card alert-centre">
    <div className="feed-title"><h2>{pilot ? 'Watchlist alerts' : 'Notification centre'}</h2>
      {!!alerts.items.length && !filtered && <button onClick={alerts.clear} aria-label="Clear alerts">Clear</button>}</div>
    {!pilot && <>
      <p className="muted" role="status">{alerts.unread.length} unread · Last 30 watchlist alerts {alerts.remote ? 'on your account' : 'in this tab'}</p>
      <div className="list-pills">
        <a href="#nigeria/news">News alerts ({news} unread)</a>
        {filtered ? !!matches.length && <button onClick={() => alerts.remote?.readGroup(matches)}>Mark matches as read</button>
          : !!alerts.unread.length && <button onClick={alerts.markAll}>Mark all as read</button>}
      </div>
      {alerts.remote ? alerts.remote.inbox && <>
        <CatchUp items={alerts.items} change={setFilters} />
        <InboxSearch items={alerts.items} filters={filters} change={setFilters} matches={rows.length} />
      </> : <div className="alert-options"><label>Show notifications<select value={filters.show}
        onChange={e => setFilters({ ...initialFilters, show: e.target.value })}>
        {['All', 'Unread', 'Prices', 'Closing', 'Trades'].map(kind => <option key={kind}>{kind}</option>)}
      </select></label></div>}
      {alerts.remote?.error && <p role="alert">{alerts.remote.error}</p>}
      {alerts.remote && !alerts.remote.inbox && !alerts.remote.error && <p>Loading notifications…</p>}
      {(!alerts.remote || alerts.remote.inbox) && !rows.length && <p>{alerts.items.length ? 'No matching notifications.' : 'No alerts yet. Save a market to follow its activity.'}</p>}
    </>}
    {alerts.remote ? alerts.remote.inbox && <NotificationSettings inbox={alerts.remote.inbox} save={alerts.remote.save} /> :
    <details className="alert-controls">
      <summary>Alert settings · this tab</summary>
      <p className="muted">Save a market to follow it here. Trade alerts follow your Account settings.</p>
      <div className="alert-options">
        <label>Ask change per update<select value={alerts.threshold} onChange={e => alerts.setThreshold(Number(e.target.value))}>
          <option value="1">Any change</option><option value="3">3+ credits</option><option value="5">5+ credits</option>
          <option value="10">10+ credits</option><option value="0">Off</option>
        </select></label>
        <label>Closing reminder<select value={alerts.minutes} onChange={e => alerts.setMinutes(Number(e.target.value))}>
          <option value="15">15 minutes before</option><option value="60">1 hour before</option>
          <option value="1440">1 day before</option><option value="0">Off</option>
        </select></label>
      </div>
    </details>}
    {alerts.remote?.inbox && <NotificationAnalytics entries={alerts.remote.inbox.entries} />}
    {alerts.remote?.inbox && <DeliveryMonitor remote={alerts.remote} />}
    {alerts.remote ? <AlertGroups remote={alerts.remote} rows={rows} /> : rows.length > 0 && <ol className="live-list" tabIndex={0} aria-label="Recent watchlist alerts">
      {rows.map(n => <li key={n.id ?? n.market.id + n.at}>
        <a href={'#market/' + n.market.id} onClick={() => alerts.mark(n, true)}>
          <span>{!pilot && !n.read && <b>Unread · </b>}{n.market.question}<strong>{n.message}</strong></span>
          <time>{n.id ? date(new Date(n.at).toISOString()) : new Date(n.at).toISOString().slice(11, 19) + ' UTC'}</time>
          {n.pending && <small>Delivery pending</small>}</a>
        {!pilot && <div className="list-pills">
          <button onClick={() => alerts.mark(n, !n.read)}>{n.read ? 'Mark unread' : 'Mark read'}</button>
          <button onClick={() => alerts.remove(n)}>Dismiss</button>
        </div>}
      </li>)}
    </ol>}
  </section>;
}

type Print = MarketDetail['prints'][number] & { marketId: string };

export function TradeTape({ catalogue, following, watched }: {
  catalogue: Map<string, Market>; following: boolean; watched: string[];
}) {
  const latest = useRead<Print[]>('/live/prints', 0);
  const rows = latest.value?.filter(p => catalogue.has(p.marketId) && (!following || watched.includes(p.marketId)));
  // A taker can produce multiple identical fills at the same timestamp.
  const occurrences = new Map<string, number>();
  function rowKey(p: Print) {
    const key = [p.marketId, p.acceptedAt, p.outcome, p.price, p.quantity].join(':');
    const count = occurrences.get(key) ?? 0;
    occurrences.set(key, count + 1);
    return key + ':' + count;
  }
  return <div className="trade-tape">
    <h3><Icon name="Pulse" /> Latest trades</h3>
    <p className="muted">Last 20 synthetic fills across the exchange · virtual credits</p>
    {latest.error ? <p>Trades unavailable. Retrying…</p> : !rows ? <p>Checking trades…</p> :
      !rows.length ? <p>{following ? 'No watched markets in the latest trades.' : 'No trades yet.'}</p> :
      <ol className="live-list" tabIndex={0} aria-label="Latest trades">
        {rows.map(p => <li key={rowKey(p)}>
          <a href={'#market/' + p.marketId}>
            <span>{catalogue.get(p.marketId)?.question}
              <strong data-outcome={p.outcome}>{p.outcome} · {p.quantity.toLocaleString('en')} × {p.price} credits</strong>
            </span><time dateTime={p.acceptedAt}>{date(p.acceptedAt)}</time>
          </a>
        </li>)}
      </ol>}
  </div>;
}
