import { useState } from 'react';
import type { Outcome, Side } from './api';
import { orderAmount } from './OrderPreview';
import { date, useRead } from './read';

type Scenario = { market: string; side: Side; outcome: Outcome; limit: number; quantity: number };
type Report = {
  observedAt: string;
  quote: null | {
    available: number; fill: number; credits: number; best: number | null; last: number | null;
    next: number | null; average: number | null; slippage: number | null;
  };
  quality: {
    orders: number; requested: number; immediateShares: number; immediateFull: number; immediatePartial: number;
    completed: number; cancelled: number; expectedPrice: number | null; actualPrice: number | null;
    slippage: number | null; multiPriceOrders: number;
  };
  gaps: { drops: number; recovered: number; underFiveMinutes: number; lastRecoveryMillis: number | null };
};
const number = new Intl.NumberFormat('en', { maximumFractionDigits: 3 });
const fmt = (n: number | null) => n === null ? '—' : number.format(n);

function Results({ market, side, outcome, limit, quantity }: Scenario) {
  const params = new URLSearchParams({ market, side, outcome, limit: String(limit), quantity: String(quantity) });
  const { value, error } = useRead<Report>('/staff/market-liquidity/execution?' + params, 0, false);
  if (error) return <p role="alert">Analysis unavailable. {error}</p>;
  if (!value) return <p role="status">Checking depth and fills…</p>;
  const { quote, quality: q, gaps } = value;
  return <section className="execution-report" aria-label="Execution analysis">
    <p className="market-meta">{side} {outcome} · {date(value.observedAt)}</p>
    {quote ? <>
      <dl className="liquidity-stats">
        <div><dt>Within limit</dt><dd>{fmt(quote.available)} sh</dd></div>
        <div><dt>Expected fill</dt><dd>{fmt(quote.fill)} / {fmt(quantity)}</dd></div>
        <div><dt>Average price</dt><dd>{fmt(quote.average)}</dd></div>
        <div><dt>Slippage per share</dt><dd>{fmt(quote.slippage)}</dd></div>
      </dl>
      <p>{fmt(quantity - quote.fill)} shares would rest. Estimated {side === 'BUY' ? 'cost' : 'proceeds'} for
        the immediate fill · {fmt(quote.credits)} credits.</p>
      <p>Best {side === 'BUY' ? 'ask' : 'bid'} {fmt(quote.best)} · Last price used {fmt(quote.last)} ·
        Next quote {fmt(quote.next)}</p>
      <p>Price impact across levels · {quote.best !== null && quote.last !== null ?
        fmt(Math.abs(quote.last - quote.best)) + ' credits' : '—'}</p>
      <p className="muted">Assumes an eligible third party with sufficient collateral. Quotes can change.
        Prices are in credits. A dash means unavailable.</p>
    </> : <p>Closed market · no executable depth.</p>}
    <h4>Depth interruptions</h4>
    <p>Depth fell below {fmt(quantity)} shares within the limit {fmt(gaps.drops)} times.
      {' '}{fmt(gaps.recovered)} recovered, including {fmt(gaps.underFiveMinutes)} in under five minutes.</p>
    {gaps.lastRecoveryMillis !== null && <p>Last recovery · {fmt(gaps.lastRecoveryMillis / 1000)} seconds</p>}
    <h4>All accepted {side} {outcome} orders</h4>
    <p className="muted">Lifetime results across all limits and sizes. Prices cover immediate fills only.
      Slippage compares each fill with the best price at acceptance.</p>
    {q.orders === 0 ? <p>No orders for this side and outcome.</p> : <>
      <p>{fmt(q.orders)} orders · {fmt(q.immediateShares)} of {fmt(q.requested)} shares filled immediately.</p>
      <dl className="liquidity-stats">
        <div><dt>Expected average</dt><dd>{fmt(q.expectedPrice)}</dd></div>
        <div><dt>Actual average</dt><dd>{fmt(q.actualPrice)}</dd></div>
        <div><dt>Slippage per share</dt><dd>{fmt(q.slippage)}</dd></div>
        <div><dt>Multi-price orders</dt><dd>{fmt(q.multiPriceOrders)}</dd></div>
      </dl>
      <p>Immediate · {fmt(q.immediateFull)} full, {fmt(q.immediatePartial)} partial,
        {' '}{fmt(q.orders - q.immediateFull - q.immediatePartial)} unfilled.</p>
      <p>Current · {fmt(q.completed)} completed, {fmt(q.cancelled)} cancelled,
        {' '}{fmt(q.orders - q.completed - q.cancelled)} open.</p>
      <p className="muted">Expected prices use reconstructed books at acceptance. Earlier participant previews are unavailable.</p>
    </>}
  </section>;
}

export function ExecutionQuality({ id }: { id: string }) {
  const [side, setSide] = useState<Side>('BUY');
  const [outcome, setOutcome] = useState<Outcome>('YES');
  const [price, setPrice] = useState('50');
  const [size, setSize] = useState('5');
  const [revision, setRevision] = useState(0);
  const amount = orderAmount(price, size);
  return <details onToggle={e => { if (!e.currentTarget.open) setRevision(0); }}>
    <summary>Price depth and execution</summary>
    <form onChange={() => setRevision(0)} onSubmit={e => {
      e.preventDefault();
      if (amount) setRevision(n => n + 1);
    }}>
      <div className="execution-inputs">
        <label>Incoming side<select value={side} onChange={e => setSide(e.target.value as Side)}>
          <option>BUY</option><option>SELL</option>
        </select></label>
        <label>Outcome<select value={outcome} onChange={e => setOutcome(e.target.value as Outcome)}>
          <option>YES</option><option>NO</option>
        </select></label>
        <label>Limit (1–99)<input type="number" min="1" max="99" required value={price}
          onChange={e => setPrice(e.target.value)} /></label>
        <label>Shares<input type="number" min="1" max="1000000" required value={size}
          onChange={e => setSize(e.target.value)} /></label>
      </div>
      <button disabled={!amount}>Analyse execution</button>
      <p className="muted">Read-only estimate. No order will be placed.</p>
    </form>
    {amount && revision > 0 && <Results key={revision} market={id} side={side} outcome={outcome}
      limit={amount.limit} quantity={amount.shares} />}
  </details>;
}
