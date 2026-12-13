import type { Level, Order, Outcome, Side } from './api';

type Limit = { shares: number; limit: number };
type Quote = { outcome: Outcome; side: Side; price: number };

export function DepthEstimate({ levels, orders, marketId, outcome, side, amount }: {
  levels: Level[]; orders: Order[]; marketId: string; outcome: Outcome; side: Side; amount: Limit;
}) {
  // ExchangeReadModel supplies best-first levels. Do not interpolate the opposite outcome.
  let remaining = amount.shares;
  let credits = 0;
  for (const level of levels) {
    if (level.outcome !== outcome || level.side === side) continue;
    if (side === 'BUY' ? level.price > amount.limit : level.price < amount.limit) break;
    // Aggregated levels hide priority within a price. Avoid promising a match against ourselves.
    if (orders.some(o => o.marketId === marketId && o.outcome === outcome
      && o.side === level.side && o.price === level.price)) {
      return <p className="depth-note">Your own order is at a crossing price. Self-trades are rejected.
        Check your open orders in Portfolio.</p>;
    }
    const quantity = Math.min(level.quantity, remaining);
    credits += quantity * level.price;
    remaining -= quantity;
    if (!remaining) break;
  }
  return <div className="depth-note" aria-label="Estimated execution" role="group">
    <strong>At displayed prices</strong>
    {remaining === amount.shares ? <p>No match at this limit. Your order would wait in the book.</p> :
      <p>{amount.shares - remaining} of {amount.shares} could fill for {credits} credits
        {side === 'BUY' ? ' spent' : ' received'}. {remaining > 0 && remaining + ' would wait for a match.'}</p>}
    <small>Indicative only. Orders can change before confirmation.</small>
  </div>;
}

export function QuoteStrip({ levels, disabled, select }: {
  levels: Level[]; disabled: boolean; select(quote: Quote): void;
}) {
  return <div className="quote-strip" role="group" aria-label="Best selling offers">
    {(['YES', 'NO'] as const).map(outcome => {
      const ask = levels.find(row => row.outcome === outcome && row.side === 'SELL');
      return <button key={outcome} type="button" disabled={disabled || !ask}
        onClick={() => ask && select(ask)}>
        <span>{outcome} ask</span>
        <strong>{ask ? ask.price : '—'}</strong>
        <small>{ask ? ask.quantity + (ask.quantity === 1 ? ' share' : ' shares') : 'No offer'}</small>
      </button>;
    })}
  </div>;
}
