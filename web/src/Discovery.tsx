import { useRef, useState } from 'react';
import type { Market, MarketDetail, Outcome } from './api';
import { categories, date } from './read';

const illustrations: Record<string, string> = {
  ECONOMICS: 'economics', POLITICS: 'politics', SPORTS: 'sports', ENTERTAINMENT: 'entertainment',
};

function MarketStory({ market, featured, open }: { market: Market; featured: boolean; open(id: string): void }) {
  const image = market.id === 'resolution-harbour' ? 'port' : illustrations[market.category];
  const active = market.status === 'OPEN';
  return <button id={'story-' + market.id} className={featured ? 'event lead' : 'event'} onClick={() => open(market.id)}>
    {image && <span className="story-image" aria-hidden="true">
      <img alt="" src={'/images/' + image + '.webp'} loading={featured ? 'eager' : 'lazy'} decoding="async" />
    </span>}
    <span className="story">
      <span className="market-meta">
        <span className="sector">{market.category}</span>
        <span className={active ? 'tag open' : 'tag'}>{market.status}</span>
      </span>
      <strong>{market.question}</strong>
      <small className="market-foot">
        <span>{market.volume.toLocaleString('en')} share{market.volume === 1 ? '' : 's'} traded</span>
        <time dateTime={market.closesAt}>Cutoff {date(market.closesAt)}</time>
      </small>
      {!market.automatic && <small>Practice only · No automatic settlement</small>}
    </span>
    {active && <span className="quotes">
      <span>YES ask <b>{market.yesAsk ?? '—'}</b></span><span>NO ask <b>{market.noAsk ?? '—'}</b></span>
    </span>}
  </button>;
}

export function Discovery({ markets, error, watched, filter, change, reset, open }: {
  markets?: Market[]; error?: string; watched: string[]; filter: URLSearchParams; reset(): void; change(key: string, value: string): void; open(id: string): void;
}) {
  const searchField = useRef<HTMLInputElement>(null);
  const search = filter.get('q') ?? '';
  const category = filter.get('category') ?? '';
  const state = filter.get('state') ?? '';
  const sort = filter.get('sort') ?? 'close';
  const saved = filter.get('saved') === 'yes';
  const results = markets?.filter(m => (!category || m.category === category) && (!state || m.status === state)
    && (!saved || watched.includes(m.id)) && m.question.toLowerCase().includes(search.trim().toLowerCase()))
    .sort((a, b) => Number(b.status === 'OPEN') - Number(a.status === 'OPEN')
      || (sort === 'volume' ? b.volume - a.volume : 0)
      || (sort === 'new' ? Date.parse(b.openedAt ?? '1970') - Date.parse(a.openedAt ?? '1970')
        : (a.status === 'OPEN' ? 1 : -1) * (Date.parse(a.closesAt) - Date.parse(b.closesAt)))
      || Number(b.automatic) - Number(a.automatic));
  const lead = results?.[0]?.status === 'OPEN' ? results[0] : undefined;
  const remaining = lead ? results?.slice(1) : results;
  const filtered = search || category || state || saved || sort !== 'close';
  const clear = filtered && <button onClick={() => {
    reset();
    searchField.current?.focus();
  }}>Clear filters</button>;
  const empty = !markets?.length ? ['No markets available', 'Markets will appear here when they become available to this account.']
    : saved && !watched.length ? ['Your watchlist is empty', 'Clear the filters, open a market and choose Add to watchlist.']
    : ['No matches', 'Try another question or clear the filters to see all markets.'];
  return <section aria-label="Market catalogue" className="discovery">
    <div className="card filters">
      <label><span>Find a market</span><input ref={searchField} type="search" placeholder="Search fictional events" value={search}
        onChange={e => change('q', e.target.value)} /></label>
      <label><span>Category</span><select value={category} onChange={e => change('category', e.target.value)}>
        <option value="">All categories</option>
        {categories.map(name => <option key={name} value={name.toUpperCase()}>{name}</option>)}
      </select></label>
      <label><span>Status</span><select value={state} onChange={e => change('state', e.target.value)}>
        <option value="">All statuses</option><option value="OPEN">Open</option><option value="CLOSED">Closed</option>
      </select></label>
      <label><span>Sort open markets</span><select value={sort} onChange={e => change('sort', e.target.value)}>
        <option value="close">Closing soon</option><option value="new">Recently opened</option><option value="volume">Most traded</option>
      </select></label>
      <label className="check"><input type="checkbox" checked={saved}
        onChange={e => change('saved', e.target.checked ? 'yes' : '')} />Watchlist only ({watched.length})</label>
    </div>
    {!results ? <div className="catalogue-state" role={error ? 'alert' : 'status'}>
      <h2>{error ? 'Markets unavailable' : 'Loading markets…'}</h2>
      {error && <p>{error} The catalogue will retry automatically.</p>}
    </div> : results.length === 0 ? <div className="catalogue-state">
      <div aria-live="polite">
        <h2>{empty[0]}</h2>
        <p className="muted">{empty[1]}</p>
      </div>
      {clear}
    </div> : <div className="catalogue-summary">
      <p className="muted" aria-live="polite">
        {results.length} fictional market{results.length === 1 ? '' : 's'} · Prices in virtual credits
      </p>
      {clear}
    </div>}
    {lead && <MarketStory market={lead} featured open={open} />}
    {!!remaining?.length && <div className="brief">
      <h2>{lead ? 'The market brief' : 'Closed markets'}</h2>
      {remaining.map(m => <MarketStory key={m.id} market={m} featured={false} open={open} />)}
    </div>}
    {!!results?.length && <p className="muted">An ask is the lowest listed selling price. A dash means no offer. All activity is synthetic.</p>}
  </section>;
}

function Prices({ detail, outcome }: { detail: MarketDetail; outcome: Outcome }) {
  const levels = detail.levels.filter(row => row.outcome === outcome);
  const bid = levels.find(row => row.side === 'BUY');
  const ask = levels.find(row => row.side === 'SELL');
  const prints = detail.prints.filter(row => row.outcome === outcome);
  const latest = prints[0];
  // Identical fills can share a timestamp. Only reuse an index for the same ordered series.
  const series = JSON.stringify(prints);
  const [selection, setSelection] = useState<{ series: string; index: number }>();
  const index = selection?.series === series ? selection.index : 0;
  const selected = prints[index];
  return <div className="price-strip">
    <h3>{outcome}</h3>
    <p>Bid <b>{bid ? bid.price + ' × ' + bid.quantity : '—'}</b> · Ask <b>{ask ? ask.price + ' × ' + ask.quantity : '—'}</b>
      {' '}· Spread {bid && ask ? ask.price - bid.price : '—'}</p>
    {latest ? <>
      <p>Last {latest.price} credits · {date(latest.acceptedAt)}</p>
      {prints.length > 1 && selected && <>
        <svg viewBox="0 0 300 104" aria-hidden="true">
          <path d="M2 2 H298 M2 52 H298 M2 102 H298" stroke="currentColor" opacity=".22" strokeDasharray="3 3" />
          <polyline fill="none" stroke="currentColor" strokeWidth="2.5"
            points={prints.slice().reverse().map((p, i) => (2 + 296 * i / (prints.length - 1)) + ',' + (102 - p.price)).join(' ')} />
          <circle cx={298 - 296 * index / (prints.length - 1)} cy={102 - selected.price} r="3" fill="currentColor" />
        </svg>
        <label className="fill-cursor">Inspect {outcome} fill
          <input type="range" min={1} max={prints.length} value={prints.length - index}
            onChange={e => setSelection({ series, index: prints.length - Number(e.target.value) })}
            aria-valuetext={date(selected.acceptedAt) + ', ' + selected.quantity + ' shares at ' + selected.price + ' credits'} />
          <span>{date(selected.acceptedAt)} · {selected.quantity} × {selected.price} credits</span>
        </label>
      </>}
      <details><summary>Trade history ({prints.length})</summary>
        <ol>{prints.map((p, i) => <li key={i}>{date(p.acceptedAt)} · {p.quantity} × {p.price}</li>)}</ol>
      </details>
    </> : <p>No {outcome} trades in recent history.</p>}
  </div>;
}

export function MarketPrices({ detail }: { detail: MarketDetail }) {
  return <section className="card">
    <h2>Market prices</h2>
    <p>{detail.market.volume.toLocaleString('en')} share{detail.market.volume === 1 ? '' : 's'} traded · Synthetic activity</p>
    <div className="price-grid"><Prices detail={detail} outcome="YES" /><Prices detail={detail} outcome="NO" /></div>
    <p className="muted">Quotes show credits × shares, including your orders. Prices can change and do not guarantee
      probabilities or execution. Charts show prices from 0 to 100 in execution order, oldest first, across the last 100 fills.</p>
  </section>;
}
