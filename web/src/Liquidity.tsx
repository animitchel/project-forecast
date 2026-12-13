import type { Level, Order, Outcome, Side } from './api';

type Limit = { shares: number; limit: number };
type Quote = { outcome: Outcome; side: Side; price: number };

export function estimateDepth({ levels, orders, marketId, outcome, side, amount }: {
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
      return { selfTrade: true } as const;
    }
    const quantity = Math.min(level.quantity, remaining);
    credits += quantity * level.price;
    remaining -= quantity;
    if (!remaining) break;
  }
  return { selfTrade: false, remaining, credits, filled: amount.shares - remaining } as const;
}

export function DepthEstimate({ estimate, side }: {
  estimate: ReturnType<typeof estimateDepth>; side: Side;
}) {
  if (estimate.selfTrade) return <p className="depth-note">Your own order is at a crossing price. Self-trades are rejected.
    Check your open orders in Portfolio.</p>;
  const { remaining, credits, filled } = estimate;
  return <div className="depth-note" aria-label="Estimated execution" role="group">
    <strong>At displayed prices</strong>
    {filled === 0 ? <p>No match at this limit. Your order would wait in the book.</p> :
      <p>{filled} of {filled + remaining} could fill for {credits} credits
        {side === 'BUY' ? ' spent' : ' received'}. {remaining > 0 && remaining + ' would wait for a match.'}</p>}
    <small>Indicative only. Orders can change before confirmation.</small>
  </div>;
}

export function QuoteStrip({ levels, side, disabled, select }: {
  levels: Level[]; side: Side; disabled: boolean; select(quote: Quote): void;
}) {
  const buying = side === 'BUY';
  return <div className="quote-strip" role="group" aria-label={buying ? 'Best selling offers' : 'Best bids'}>
    {(['YES', 'NO'] as const).map(outcome => {
      const quote = levels.find(row => row.outcome === outcome && row.side !== side);
      return <button key={outcome} type="button" disabled={disabled || !quote}
        onClick={() => quote && select(quote)}>
        <span>{outcome} {buying ? 'ask' : 'bid'}</span>
        <strong>{quote ? quote.price : '—'}</strong>
        <small>{quote ? quote.quantity + (quote.quantity === 1 ? ' share' : ' shares')
          : buying ? 'No offer' : 'No bid'}</small>
      </button>;
    })}
  </div>;
}
