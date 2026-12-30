import { useEffect, useRef, useState } from 'react';
import { api, type Market } from './api';
import { reportCsv, suggestions, type Sample } from './watchAnalytics';

export function WatchReport({ markets }: { markets: Market[] }) {
  const [hours, setHours] = useState(0);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const request = useRef<AbortController | null>(null);
  useEffect(() => () => request.current?.abort(), []);
  async function download() {
    const controller = new AbortController();
    request.current = controller;
    setBusy(true);
    setMessage('');
    try {
      const records = await api<Record<string, Sample[]>>('/notifications/report', { signal: controller.signal });
      if (controller.signal.aborted) return;
      const now = Date.now();
      const csv = reportCsv(markets, records, hours, now);
      const url = URL.createObjectURL(new Blob(['\uFEFF', csv], { type: 'text/csv;charset=utf-8' }));
      const link = document.createElement('a');
      link.href = url;
      link.download = 'watchlist-' + new Date(now).toISOString().slice(0, 10) + '.csv';
      link.click();
      window.setTimeout(() => URL.revokeObjectURL(url), 1000);
      setMessage('Report prepared for ' + markets.length + (markets.length === 1 ? ' market.' : ' markets.'));
    } catch {
      if (!controller.signal.aborted) setMessage('Report unavailable. Refresh your watchlist and try again.');
    } finally {
      setBusy(false);
    }
  }
  return <details className="alert-controls watch-report">
    <summary>Download watchlist report</summary>
    <p>Both outcomes for {markets.length} {markets.length === 1 ? 'market' : 'markets'} matching your filters.
      Fixed periods include the preceding window. Times are UTC. Blank metrics have insufficient data.</p>
    <div className="alert-options">
      <label>Report period<select value={hours} disabled={busy} onChange={e => { setHours(Number(e.target.value)); setMessage(''); }}>
        <option value="0">All retained</option><option value="1">Last hour</option>
        <option value="24">Last 24 hours</option><option value="168">Last 7 days</option>
      </select></label>
      <button className="primary" disabled={busy} onClick={() => void download()}>{busy ? 'Preparing…' : 'Download CSV'}</button>
    </div>
    <p role="status">{message}</p>
  </details>;
}

export function WatchSuggestions({ catalogue, watched, markets, topics, now }: {
  catalogue: Market[]; watched: string[]; markets: Market[]; topics: string[]; now: number;
}) {
  const picks = suggestions(catalogue, watched, markets, topics, now);
  if (!picks.length) return null;
  return <section className="watch-suggestions" aria-label="Suggested markets">
    <h3>More markets for you</h3>
    <div>{picks.map(({ market, count, topic }) => <article key={market.id}>
      <small>{market.category} · {topic ? 'A topic you chose' : count + (count === 1 ? ' similar saved market' : ' similar saved markets')}</small>
      <a href={'#market/' + market.id}>{market.question}</a>
    </article>)}</div>
  </section>;
}
