import { pressure, relatedMarkets } from './intelligence';
import type { Market } from './api';
import { useState } from 'react';
import type { MarketDetail, Outcome } from './api';
import { date, useRead } from './read';

type Day = { day: string; outcome: Outcome; fills: number; shares: string; buyShares: string; turnover: string; low: number; high: number };
type History = { asOf: string; days: Day[] };

function hundredths(value: bigint, shares: bigint) {
  const rounded = ((value < 0n ? -value : value) * 100n + shares / 2n) / shares;
  return (value < 0n && rounded ? '−' : '') + rounded / 100n + '.' + String(rounded % 100n).padStart(2, '0');
}
const average = (d: Day) => hundredths(BigInt(d.turnover), BigInt(d.shares));

function Series({ history, outcome, span }: { history: History; outcome: Outcome; span: number }) {
  const today = Date.parse(history.asOf);
  const dates = Array.from({ length: span }, (_, i) =>
    new Date(today - (span - i - 1) * 86400000).toISOString().slice(0, 10));
  const days = history.days.filter(d => d.outcome === outcome && dates.includes(d.day));
  const first = days[0], last = days.at(-1);
  if (!first || !last) return <p>No fills for {outcome} in this period.</p>;
  const shares = days.reduce((n, d) => n + BigInt(d.shares), 0n);
  const fills = days.reduce((n, d) => n + d.fills, 0);
  const buys = days.reduce((n, d) => n + BigInt(d.buyShares), 0n);
  const turnover = days.reduce((n, d) => n + BigInt(d.turnover), 0n);
  const peak = days.reduce((n, d) => BigInt(d.shares) > n ? BigInt(d.shares) : n, 1n);
  const change = BigInt(last.turnover) * BigInt(first.shares) - BigInt(first.turnover) * BigInt(last.shares);
  const movement = hundredths(change, BigInt(first.shares) * BigInt(last.shares));
  return <>
    <dl className="trend-stats">
      <div><dt>Shares</dt><dd>{shares.toLocaleString('en')}</dd></div>
      <div><dt>Fills</dt><dd>{fills}</dd></div>
      <div><dt>Price range</dt><dd>{Math.min(...days.map(d => d.low))}–{Math.max(...days.map(d => d.high))}</dd></div>
      <div><dt>Weighted price</dt><dd>{hundredths(turnover, shares)} cr</dd></div>
    </dl>
    <section className="flow-sentiment" aria-label="Market sentiment">
      <h3>Market sentiment · {outcome}</h3>
      <strong>{pressure(fills, buys, shares)}</strong>
      <div aria-hidden="true"><i style={{ width: Number(buys * 10000n / shares) / 100 + '%' }} /></div>
      <p>Buyer-initiated {buys.toLocaleString('en')} · Seller-initiated {(shares - buys).toLocaleString('en')}</p>
      <p className="muted">Shares by the side that initiated each trade. A direction needs at least five fills
        and over 60% of volume on one side. A single order can produce multiple fills.
        This describes simulated trades only. Public opinion and outcome odds are unknown.</p>
    </section>
    <h3>Daily share volume</h3>
    <div className="trend-bars" aria-hidden="true">{dates.map(day => {
      const row = days.find(d => d.day === day);
      return <div key={day}>{row && <i style={{ height: Number(BigInt(row.shares) * 10000n / peak) / 100 + '%' }}
        title={day + ' · ' + row.shares + ' shares'} />}</div>;
    })}</div>
    <div className="trend-ends"><span>{dates[0]}</span><span>{dates.at(-1)}</span></div>
    <p>{days.length} of {span} days had fills. {days.length === 1 ? 'A daily comparison needs two active days.' :
      <>Weighted price change from {first.day} to {last.day} · <strong>{change > 0n && movement !== '0.00' ? '+' : ''}
        {movement} cr</strong></>}</p>
    <details><summary>Daily breakdown</summary>
      <ol className="trend-rows">{days.map(d => <li key={d.day}>
        <time dateTime={d.day}>{d.day}</time> · {d.fills} {d.fills === 1 ? 'fill' : 'fills'} · {d.shares} shares
        <br />Range {d.low}–{d.high} · Weighted price {average(d)} cr
      </li>)}</ol>
    </details>
  </>;
}

export function MarketTrends({ detail }: { detail: MarketDetail }) {
  const [expanded, expand] = useState(false);
  const [span, range] = useState(7);
  const [outcome, select] = useState<Outcome>('YES');
  const history = useRead<History>(expanded ? '/markets/' + detail.market.id + '/trends' : undefined, 0);
  const depth = (side: string) => detail.levels.filter(l => l.outcome === outcome && l.side === side)
    .reduce((n, l) => n + BigInt(l.quantity), 0n).toLocaleString('en');
  return <section className="card trends" aria-label="Market analytics">
    <button aria-expanded={expanded} onClick={() => expand(!expanded)}>Historical trends and depth</button>
    {expanded && <>
      <div className="trend-controls">
        <label>Trend outcome<select value={outcome} onChange={e => select(e.target.value as Outcome)}>
          <option>YES</option><option>NO</option></select></label>
        <label>Time range<select value={span} onChange={e => range(Number(e.target.value))}>
          <option value={7}>7 days</option><option value={30}>30 days</option></select></label>
      </div>
      {detail.market.status === 'OPEN' && <p>Resting {outcome} shares across all prices, including your orders
        <br /><strong>Bid depth {depth('BUY')} · Ask depth {depth('SELL')}</strong></p>}
      {history.error ? <p role="alert">History unavailable. Retrying…</p> : !history.value ?
        <p role="status">Loading trends…</p> : <>
          <Series history={history.value} span={span} outcome={outcome} />
          <p className="muted">Source · Local simulation fills through {date(history.value.asOf)}.
            Today is partial. Weighted prices divide total traded credits by shares, rounded to two decimals.
            Blank days have no fills. Resting orders can change before execution.</p>
        </>}
    </>}
  </section>;
}

export function RelatedMarkets({ current, markets, watched }: {
  current: Market; markets: Market[]; watched: string[];
}) {
  const related = relatedMarkets(current, markets, watched, Date.now());
  if (!related.length) return null;
  return <section className="card related-markets" aria-label="Related markets">
    <h2>Related markets</h2>
    <p>Also in {current.category.toLowerCase()} · Watchlist first, then earliest close</p>
    {related.map(m => <a key={m.id} href={'#market/' + m.id}>
      <strong>{m.question}</strong><span>{watched.includes(m.id) && 'On your watchlist · '}Closes {date(m.closesAt)}</span>
    </a>)}
  </section>;
}
