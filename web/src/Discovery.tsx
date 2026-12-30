import { WatchDashboard, type Trends } from './WatchDashboard';
import { lists, type Rules } from './WatchRules';
import { useEffect, useRef, useState } from 'react';
import { Countdown, Movement, type Movements } from './MarketMotion';
import { Icon } from './Icon';
import type { Market, MarketDetail, Outcome } from './api';
import { categories, date } from './read';

const illustrations: Record<string, string> = {
  ECONOMICS: 'economics', POLITICS: 'politics', SPORTS: 'sports', ENTERTAINMENT: 'entertainment',
};

const events = new Map([
  ['resolution-harbour', 'port'], ['fictional-award', 'film'],
  ['fictional-final', 'foxes'], ['fictional-election', 'election'],
]);

export function artwork(market: Market) {
  return events.get(market.id) ?? illustrations[market.category];
}

type Activity = {
  moves: Movements; watched: string[]; error?: string; saving: boolean;
  watch?: (id: string, saved: boolean) => Promise<boolean>;
};
type Spotlight = { index: number; count: number; step(direction: number): void };

function MarketStory({ market, spotlight, reason, open, moves, watched, error, watch, saving }: Activity & {
  market: Market; reason?: string; spotlight?: Spotlight; open(id: string): void;
}) {
  const image = artwork(market);
  const active = market.status === 'OPEN';
  const saved = watched.includes(market.id);
  const empty = market.yesAsk === null && market.noAsk === null;
  const touch = useRef<{ x: number; y: number } | undefined>(undefined);
  const featured = Boolean(spotlight);
  const canStep = spotlight && spotlight.count > 1 && !error;
  return <div className={featured ? 'story-card spotlight' : 'story-card'}>
    <button data-sector={market.category} id={'story-' + market.id} key={market.id}
      className={featured ? 'event lead' : 'event'} onClick={() => open(market.id)}
      onTouchStart={event => {
        const point = event.touches[0];
        touch.current = canStep && point && event.touches.length === 1 ? { x: point.clientX, y: point.clientY } : undefined;
      }}
      onTouchEnd={event => {
        const start = touch.current;
        touch.current = undefined;
        const end = event.changedTouches[0];
        if (!canStep || !start || !end) return;
        const dx = end.clientX - start.x;
        if (Math.abs(dx) > 50 && Math.abs(dx) > 2 * Math.abs(end.clientY - start.y)) spotlight.step(dx < 0 ? 1 : -1);
      }}>
      {image && <span className="story-image" aria-hidden="true">
        <img alt="" src={'/images/' + image + '.webp'} loading={featured ? 'eager' : 'lazy'} decoding="async" />
      </span>}
      <span className="story">
        <span className="market-meta">
          <span className="sector">{market.category}</span>
          <span className={active ? 'tag open' : 'tag'}>{market.status}</span>
          {featured && active && !error && <Countdown cutoff={market.closesAt} />}
        </span>
        {reason && <small className="match-reason">{reason}</small>}
        <strong id={'question-' + market.id}>{market.question}</strong>
        <small className="market-foot">
          <span>{market.volume.toLocaleString('en')} share{market.volume === 1 ? '' : 's'} traded</span>
          <time dateTime={market.closesAt}>Cutoff {date(market.closesAt)}</time>
        </small>
        {!error && <Movement move={moves.get(market.id)} />}
        {!market.automatic && <small>Practice only · No automatic settlement</small>}
      </span>
      {active && (empty ? <span className="quiet-book">
        <span>View market <Icon name="Arrow" /></span> No offers yet
      </span> : <span className="quotes">
        <span>YES ask <b key={market.yesAsk}>{market.yesAsk ?? '—'}</b></span>
        <span>NO ask <b key={market.noAsk}>{market.noAsk ?? '—'}</b></span>
      </span>)}
    </button>
    {watch && <button key={'save-' + market.id} className="bookmark" aria-pressed={saved} aria-label="Save to watchlist"
      aria-describedby={'question-' + market.id} aria-disabled={saving || Boolean(error)}
      title={saved ? 'Remove from watchlist' : 'Add to watchlist'}
      onClick={() => { if (!saving && !error) void watch(market.id, !saved); }}>
      <Icon name="Watchlist" />
    </button>}
    {canStep && <div className="story-pager">
      <button aria-label="Previous featured market" onClick={() => spotlight.step(-1)}><Icon name="Back" /></button>
      <span aria-live="polite" aria-atomic="true">{spotlight.index + 1} / {spotlight.count}
        <span className="visually-hidden">{market.question}</span>
      </span>
      <button aria-label="Next featured market" onClick={() => spotlight.step(1)}><Icon name="Next" /></button>
    </div>}
  </div>;
}

export function Discovery({ markets, trends, rules, error, moves, watched, watch, saving, filter, change, reset, nigeria, topics, setTopics, open }: Activity & {
  nigeria: boolean; topics: string[]; setTopics(topics: string[]): void;
  trends: Trends; markets?: Market[]; rules?: Rules; filter: URLSearchParams; reset(): void; change(key: string, value: string): void; open(id: string): void;
}) {
  const searchField = useRef<HTMLInputElement>(null);
  const lastBookmark = useRef<HTMLButtonElement | null>(null);
  const search = filter.get('q') ?? '';
  const category = filter.get('category') ?? '';
  const state = filter.get('state') ?? '';
  const sort = filter.get('sort') ?? 'close';
  const names = lists(rules);
  const selected = filter.get('list') ?? '';
  const list = names.includes(selected) ? selected : '';
  const saved = filter.get('saved') === 'yes';
  useEffect(() => {
    if (lastBookmark.current && !lastBookmark.current.isConnected && document.activeElement === document.body) {
      searchField.current?.focus();
      lastBookmark.current = null;
    }
  }, [watched]);
  const activity = { moves, watched, error, saving, watch };
  const personal = sort === 'you';
  const followed = new Set(markets?.filter(m => watched.includes(m.id)).map(m => m.category));
  function rank(m: Market) {
    if (!personal || m.status !== 'OPEN') return 0;
    if (topics.includes(m.category)) return 3;
    if (watched.includes(m.id)) return 2;
    return followed.has(m.category) ? 1 : 0;
  }
  const reasons = ['', 'From a topic on your watchlist', 'On your watchlist', 'One of your chosen topics'];
  const results = markets?.filter(m => (!category || m.category === category) && (!state || m.status === state)
    && (!saved || (watched.includes(m.id) && (!list || rules?.[m.id]?.listNames.split(',').includes(list)))) && m.question.toLowerCase().includes(search.trim().toLowerCase()))
    .sort((a, b) => Number(b.status === 'OPEN') - Number(a.status === 'OPEN')
      || rank(b) - rank(a)
      || (sort === 'moves' ? (moves.get(b.id)?.observed ?? 0) - (moves.get(a.id)?.observed ?? 0) : 0)
      || (sort === 'volume' ? b.volume - a.volume : 0)
      || (sort === 'new' ? Date.parse(b.openedAt ?? '1970') - Date.parse(a.openedAt ?? '1970')
        : (a.status === 'OPEN' ? 1 : -1) * (Date.parse(a.closesAt) - Date.parse(b.closesAt)))
      || Number(b.automatic) - Number(a.automatic));
  const eligible = results?.filter(m => m.status === 'OPEN') ?? [];
  const index = Math.max(0, eligible.findIndex(m => m.id === filter.get('featured')));
  const lead = eligible[index];
  const remaining = results?.filter(m => m !== lead);
  const spotlight = {
    index, count: eligible.length,
    step(direction: number) {
      const next = eligible[(index + direction + eligible.length) % eligible.length];
      if (next) change('featured', next.id);
    },
  };
  const filtered = search || category || state || saved || sort !== 'close';
  const [expanded, setExpanded] = useState(false);
  const activeFilters = [category, state, sort !== 'close', saved].filter(Boolean).length;
  const changes = results?.filter(m => moves.has(m.id)).length ?? 0;
  const clear = filtered && <button onClick={() => {
    reset();
    searchField.current?.focus();
  }}>Clear filters</button>;
  const empty = !markets?.length ? ['No markets available', 'Markets will appear here when they become available to this account.']
    : saved && !watched.length ? ['Your watchlist is empty', 'Clear the filters, open a market and choose Add to watchlist.']
    : ['No matches', 'Try another question or clear the filters to see all markets.'];
  return <section aria-label="Market catalogue" className="discovery" onFocus={event => {
    lastBookmark.current = event.target instanceof HTMLButtonElement && event.target.classList.contains('bookmark')
      ? event.target : null;
  }}>
    <div className="card filters">
      <label className="finder"><Icon name="Search" /><span>Find a market</span><input ref={searchField} type="search" placeholder="Search markets" value={search}
        onChange={e => change('q', e.target.value)} /></label>
      <button className="filter-toggle" aria-expanded={expanded} aria-controls="market-filters"
        onClick={() => setExpanded(!expanded)}>Filters{activeFilters ? ' (' + activeFilters + ')' : ''}</button>
      <div id="market-filters" data-expanded={expanded}>
        <label><span>Category</span><select value={category} onChange={e => change('category', e.target.value)}>
          <option value="">All categories</option>
          {categories.map(name => <option key={name} value={name.toUpperCase()}>{name}</option>)}
        </select></label>
        <label><span>Status</span><select value={state} onChange={e => change('state', e.target.value)}>
          <option value="">All statuses</option><option value="OPEN">Open</option><option value="CLOSED">Closed</option>
        </select></label>
        <label><span>Sort open markets</span><select value={sort} onChange={e => change('sort', e.target.value)}>
          <option value="close">Closing soon</option><option value="you">For you</option><option value="new">Recently opened</option><option value="volume">Most traded</option><option value="moves">Latest changes</option>
        </select></label>
        <label className="check"><input type="checkbox" checked={saved}
          onChange={e => change('saved', e.target.checked ? 'yes' : '')} />Watchlist only ({watched.length})</label>
      </div>
    </div>
    <div className="discovery-links">
      {nigeria && <a className="ng-link" href="#nigeria"><i aria-hidden="true" />Nigeria<Icon name="Arrow" /></a>}
      <button aria-pressed={personal} onClick={() => change('sort', personal ? 'close' : 'you')}>
        <Icon name="Star" />For you
      </button>
      <a href="#updates"><Icon name="Pulse" />Activity{changes > 0 && !error ? ' (' + changes + ')' : ''}</a>
      <a href="#scores"><Icon name="Cup" />Scores</a>
    </div>
    {personal && <section className="topics" aria-label="Your interests">
      <p>Pick topics to see first, followed by your watchlist and related markets. Picks reset on reload.</p>
      <div>{categories.map(name => {
        const key = name.toUpperCase();
        const picked = topics.includes(key);
        return <button key={key} aria-pressed={picked} onClick={() => {
          setTopics(picked ? topics.filter(t => t !== key) : [...topics, key]);
          change('featured', '');
        }}>{picked ? '✓ ' : '+ '}{name}</button>;
      })}</div>
    </section>}
    {saved && nigeria && <section className="card" aria-label="Custom watchlists">
      <h2>Custom watchlists</h2>
      <p className="muted">Open a saved market and choose Lists and alerts to organise it.</p>
      {!!names.length && <div className="list-pills">{['', ...names].map(name =>
        <button key={name} aria-pressed={name === list} onClick={() => change('list', name)}>{name || 'All saved'}</button>)}</div>}
    </section>}
    {saved && nigeria && !error && results && markets && <WatchDashboard markets={results} trends={trends}
      catalogue={markets} watched={watched} topics={topics} />}
    {lead && <MarketStory {...activity} reason={reasons[rank(lead)]} market={lead} spotlight={spotlight} open={open} />}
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
      <Icon name="Pulse" />
      <p className="muted" aria-live="polite">
        {results.length} fictional market{results.length === 1 ? '' : 's'} · Prices in virtual credits{!error && changes > 0 && <> · {changes} changed this session</>}
      </p>
      {clear}
    </div>}
    {!!remaining?.length && <div className="brief">
      <h2>{saved ? 'On your watchlist' : lead ? 'More to explore' : 'Closed markets'}</h2>
      {remaining.map(m => <MarketStory {...activity} key={m.id} reason={reasons[rank(m)]} market={m} open={open} />)}
    </div>}
    {!!results?.length && <p className="muted">An ask is the lowest listed selling price. A dash means no offer. All activity is synthetic.</p>}
  </section>;
}

function Prices({ detail, outcome }: { detail: MarketDetail; outcome: Outcome }) {
  const levels = detail.levels.filter(row => row.outcome === outcome);
  const bid = levels.find(row => row.side === 'BUY');
  const ask = levels.find(row => row.side === 'SELL');
  const history = detail.prints.filter(row => row.outcome === outcome);
  const [zoom, setZoom] = useState(false);
  const prints = zoom ? history.slice(0, 10) : history;
  const change = (prints[0]?.price ?? 0) - (prints.at(-1)?.price ?? 0);
  const latest = prints[0];
  // Identical fills can share a timestamp. Only reuse an index for the same ordered series.
  const series = JSON.stringify(prints);
  const [selection, setSelection] = useState<{ series: string; index: number }>();
  const index = selection?.series === series ? selection.index : 0;
  const selected = prints[index];
  const x = (i: number) => 2 + 296 * i / (prints.length - 1);
  const points = prints.length > 1 ? prints.slice().reverse().map((p, i) => x(i) + ',' + (102 - p.price)).join(' ') : '';
  const cursor = prints.length > 1 ? x(prints.length - 1 - index) : 0;
  function inspect(chart: SVGSVGElement, clientX: number) {
    const box = chart.getBoundingClientRect();
    const fraction = Math.min(1, Math.max(0, ((clientX - box.left) * 300 / box.width - 2) / 296));
    const next = Math.round((1 - fraction) * (prints.length - 1));
    if (next !== index) setSelection({ series, index: next });
  }
  return <div className="price-strip">
    <h3>{outcome}</h3>
    <p>Bid <b>{bid ? bid.price + ' × ' + bid.quantity : '—'}</b> · Ask <b>{ask ? ask.price + ' × ' + ask.quantity : '—'}</b>
      {' '}· Spread {bid && ask ? ask.price - bid.price : '—'}</p>
    {latest ? <>
      <p>Last {latest.price} credits · {date(latest.acceptedAt)}</p>
      {prints.length > 1 && selected && <>
        <div className="chart-window">
          <strong>{change > 0 ? '+' : ''}{change} cr · {prints.length} fills</strong>
          {history.length > 10 && <button aria-pressed={zoom} onClick={() => setZoom(!zoom)}>Last 10 {outcome}</button>}
        </div>
        <svg viewBox="0 0 300 104" aria-hidden="true" preserveAspectRatio="none"
          onPointerDown={event => inspect(event.currentTarget, event.clientX)}
          onPointerMove={event => {
            if (event.pointerType === 'mouse' || event.buttons === 1) inspect(event.currentTarget, event.clientX);
          }}>
          <defs><linearGradient id={'wash-' + outcome} x2="0" y2="1">
            <stop stopColor="currentColor" stopOpacity=".32" />
            <stop offset="1" stopColor="currentColor" stopOpacity="0" />
          </linearGradient></defs>
          <polygon fill={'url(#wash-' + outcome + ')'} points={'2,104 ' + points + ' 298,104'} />
          <line x1={cursor} x2={cursor} y1="2" y2="102" stroke="currentColor" opacity=".6" />
          <path d="M2 2 H298 M2 52 H298 M2 102 H298" stroke="currentColor" opacity=".22" strokeDasharray="3 3" />
          <polyline key={series} pathLength="1" fill="none" stroke="currentColor" strokeWidth="2.5"
            points={points} />
          <circle className="last-print" key={'end' + series} cx="298" cy={102 - latest.price} r="5" fill="currentColor" opacity=".35" />
          <circle cx={cursor} cy={102 - selected.price} r="3" fill="currentColor" />
        </svg>
        <label className="fill-cursor">Inspect {outcome} fill
          <input type="range" min={1} max={prints.length} value={prints.length - index}
            onChange={e => setSelection({ series, index: prints.length - Number(e.target.value) })}
            aria-valuetext={date(selected.acceptedAt) + ', ' + selected.quantity + ' shares at ' + selected.price + ' credits'} />
          <span>{date(selected.acceptedAt)} · {selected.quantity} × {selected.price} credits</span>
        </label>
      </>}
      <details><summary>Trade history ({history.length})</summary>
        <ol>{history.map((p, i) => <li key={i}>{date(p.acceptedAt)} · {p.quantity} × {p.price}</li>)}</ol>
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
