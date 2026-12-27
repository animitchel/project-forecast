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

type Notice = { market: Market; message: string; at: number };

export function useAlerts(markets: Market[] | undefined, stale: boolean, watched: string[] | undefined, trades: boolean, reading: boolean) {
  const [threshold, setThreshold] = useState(1);
  const [minutes, setMinutes] = useState(60);
  const [items, setItems] = useState<Notice[]>([]);
  const [unread, setUnread] = useState(false);
  const previous = useRef(new Map<string, Market>());
  const reminded = useRef(new Map<string, string>());
  useEffect(() => {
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
      const before = previous.current.get(id);
      const changes: string[] = [];
      const left = Date.parse(closesAt) - now;
      if (status === 'OPEN' && left > 0) {
        if (before && threshold) {
          for (const key of ['yesAsk', 'noAsk'] as const) {
            const from = before[key], to = market[key];
            if (from === to || (from !== null && to !== null && Math.abs(from - to) < threshold)) continue;
            if (threshold > 1 && (from === null || to === null)) continue;
            changes.push((key === 'yesAsk' ? 'YES' : 'NO') + ' ask ' + (from ?? '—') + ' → ' + (to ?? '—'));
          }
        }
        if (left <= minutes * 60000 && reminded.current.get(id) !== closesAt) {
          reminded.current.set(id, closesAt);
          changes.push('Closes soon · ' + date(closesAt));
        }
      } else if (minutes && before?.status === 'OPEN' && status === 'CLOSED') changes.push('Market closed');
      if (before && trades && market.volume > before.volume) {
        const count = market.volume - before.volume;
        changes.push(count.toLocaleString('en') + (count === 1 ? ' share traded' : ' shares traded'));
      }
      if (changes.length) fresh.push({ market, message: changes.join(' · '), at: now });
    }
    previous.current = next;
    for (const id of reminded.current.keys()) if (!next.has(id)) reminded.current.delete(id);
    setItems(old => [...fresh, ...old.filter(n => next.has(n.market.id))].slice(0, 30));
    if (reading || !next.size) setUnread(false);
    else if (fresh.length) setUnread(true);
  }, [markets, watched, trades, threshold, minutes, reading, stale]);
  return { items: stale ? [] : items, threshold, minutes, setThreshold, setMinutes, unread: unread && items.length > 0,
    dismiss: () => setUnread(false), clear: () => { setUnread(false); setItems([]); } };
}

export function AlertCentre({ alerts }: { alerts: ReturnType<typeof useAlerts> }) {
  return <section className="card alert-centre">
    <div className="feed-title"><h2>Watchlist alerts</h2>
      {!!alerts.items.length && <button onClick={alerts.clear} aria-label="Clear alerts">Clear</button>}</div>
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
    </details>
    {alerts.items.length > 0 && <ol className="live-list" tabIndex={0} aria-label="Recent watchlist alerts">
      {alerts.items.map(({ market, at, message }) => <li key={market.id + at}>
        <a href={'#market/' + market.id}><span>{market.question}<strong>{message}</strong></span>
          <time>{new Date(at).toISOString().slice(11, 19)} UTC</time></a>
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
