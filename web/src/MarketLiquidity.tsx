import { SamplingHealth } from './SamplingHealth';
import { ExecutionQuality } from './ExecutionQuality';
import { LiquidityHistory } from './LiquidityHistory';
import { useState } from 'react';
import { categories, useRead } from './read';
import type { Outcome } from './api';

type Activity = {
  id: string; category: string; question: string; closed: boolean; accepted: number; traders: number;
  openOrders: number; cancelled: number; fullOrders: number; partialOrders: number; fills: number;
  matchedShares: number; meanSeconds: number | null; medianSeconds: number | null;
};
type Book = { bid: number | null; ask: number | null; bidShares: number; askShares: number };
type Market = { activity: Activity; books: Partial<Record<Outcome, Book>> };
type Snapshot = { observedAt: string; markets: Market[] };
const count = new Intl.NumberFormat('en');
const percent = new Intl.NumberFormat('en', { style: 'percent', maximumFractionDigits: 1 });
const seconds = new Intl.NumberFormat('en', { maximumFractionDigits: 3 });
const filled = (a: Activity) => a.fullOrders + a.partialOrders;
const fillRate = (a: Activity) => a.accepted ? filled(a) / a.accepted : -1;

function elapsed(value: number | null) {
  return value === null ? '—' : seconds.format(value) + ' s';
}

function MarketCard({ activity: a, books }: Market) {
  const rate = (n: number) => a.accepted ? percent.format(n / a.accepted) : '—';
  return <article className="card liquidity-market" aria-labelledby={'liquidity-' + a.id}>
    <div className="market-meta">{a.category} · {a.closed ? 'Closed' : 'Open'}</div>
    <h3 id={'liquidity-' + a.id}>{a.question}</h3>
    <dl className="liquidity-stats">
      <div><dt>Matched shares</dt><dd>{count.format(a.matchedShares)}</dd></div>
      <div><dt>Order fill rate</dt><dd>{rate(filled(a))}</dd></div>
      <div><dt>Traders</dt><dd>{count.format(a.traders)}</dd></div>
      <div><dt>Open orders</dt><dd>{count.format(a.openOrders)}</dd></div>
    </dl>
    {a.closed ? <p className="muted">Closed · no executable depth</p> :
      <table aria-label="Current depth in credits and shares">
        <thead><tr><th scope="col">Outcome</th><th scope="col">Bid</th><th scope="col">Ask</th><th scope="col">Spread</th></tr></thead>
        <tbody>{(['YES', 'NO'] as const).map(outcome => {
          const book = books[outcome];
          return <tr key={outcome}>
            <th scope="row">{outcome}</th>
            <td>{book?.bid ?? '—'}<small>{count.format(book?.bidShares ?? 0)} sh</small></td>
            <td>{book?.ask ?? '—'}<small>{count.format(book?.askShares ?? 0)} sh</small></td>
            <td>{book?.bid != null && book.ask != null ? book.ask - book.bid : '—'}</td>
          </tr>;
        })}</tbody>
      </table>}
    <details>
      <summary>Order breakdown</summary>
      <p>{count.format(a.accepted)} accepted orders · {count.format(a.fills)} fills</p>
      <p>Fully filled {count.format(a.fullOrders)} ({rate(a.fullOrders)}) · Partially filled {count.format(a.partialOrders)} ({rate(a.partialOrders)})</p>
      <p>Cancelled {count.format(a.cancelled)} ({rate(a.cancelled)})</p>
      <p>Time to first execution ({count.format(filled(a))} orders)</p>
      <p>Mean {elapsed(a.meanSeconds)} · Median {elapsed(a.medianSeconds)}</p>
    </details>
    <ExecutionQuality id={a.id} />
    <LiquidityHistory id={a.id} />
  </article>;
}

export function MarketLiquidityView() {
  const [expanded, setExpanded] = useState(false);
  const [revision, setRevision] = useState(0);
  const [category, setCategory] = useState('');
  const [sort, setSort] = useState('volume');
  const { value, error } = useRead<Snapshot>(expanded ? '/staff/market-liquidity' : undefined, revision, false);
  const markets = value?.markets.filter(({ activity }) => !category || activity.category === category)
    .sort(({ activity: a }, { activity: b }) => {
      if (sort === 'name') return a.question.localeCompare(b.question);
      if (sort === 'rate') return fillRate(b) - fillRate(a);
      if (sort === 'open') return b.openOrders - a.openOrders;
      return b.matchedShares - a.matchedShares;
    });
  return <details className="card liquidity" onToggle={event => setExpanded(event.currentTarget.open)}>
    <summary id="liquidity-summary">Market liquidity · synthetic fixtures</summary>
    {expanded && <section aria-label="Market liquidity" className="stack">
      <p>Lifetime activity in published practice markets. Pilot orders are excluded. Traders are distinct accounts that placed orders.</p>
      <div className="liquidity-controls">
        <label>Market category<select value={category} onChange={e => setCategory(e.target.value)}>
          <option value="">All categories</option>
          {categories.map(name => <option key={name} value={name.toUpperCase()}>{name}</option>)}
        </select></label>
        <label>Sort markets<select value={sort} onChange={e => setSort(e.target.value)}>
          <option value="volume">Most shares matched</option><option value="rate">Highest fill rate</option>
          <option value="open">Most open orders</option><option value="name">Question A–Z</option>
        </select></label>
        <button onClick={() => setRevision(n => n + 1)}>Refresh snapshot</button>
      </div>
      <SamplingHealth revision={revision} />
      {error ? <p role="alert">Snapshot unavailable. {error}</p> : !value || !markets ? <p>Loading market activity…</p> : <>
        <p className="muted" aria-live="polite">{markets.length} {markets.length === 1 ? 'market' : 'markets'} · Observed {new Date(value.observedAt).toUTCString()}</p>
        <p className="muted">Bid and ask show best prices in credits. Shares (sh) total all prices on that side.
          A dash means unavailable. Fill rate includes partial fills. Cancelling the remainder counts in both rates.</p>
        {!markets.length && <p>No markets match this filter.</p>}
        <div className="liquidity-grid">{markets.map(m => <MarketCard key={m.activity.id} {...m} />)}</div>
      </>}
    </section>}
  </details>;
}
