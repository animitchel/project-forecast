import { TradeTape } from './Live';
import { useState } from 'react';
import type { Market } from './api';
import { artwork } from './Discovery';
import { Movement, type Observation } from './MarketMotion';
import { Icon } from './Icon';

const reports = 'https://www.cafonline.com/caf-womens-africa-cup-of-nations/news/';
const results = [
  { stage: 'Final', day: '26', left: 'Nigeria', score: '3 – 2', right: 'Morocco',
    report: 'nigeria-produce-stunning-comeback-to-beat-morocco-and-win-10th-wafcon-title/' },
  { stage: 'Third place', day: '25', left: 'Ghana', score: '1 – 1', right: 'South Africa',
    note: 'Ghana won 4–3 on penalties',
    report: 'ghana-edge-south-africa-on-penalties-to-clinch-wafcon-bronze/' },
];

function Scores() {
  return <>
    <h2>Women’s Africa Cup of Nations</h2>
    <p className="muted">Selected past results · Independent of fictional markets</p>
    <div className="scoreboard">{results.map(match => <article key={match.stage}>
      <header>{match.stage} · {match.day} July 2025</header>
      <div><span>{match.left}</span><strong>{match.score}</strong><span>{match.right}</span></div>
      {match.note && <small>{match.note}</small>}
      <a href={reports + match.report} target="_blank" rel="noreferrer">CAF match report ↗</a>
    </article>)}</div>
  </>;
}

export function ActivityFeed({ markets, watched, history, scores }: {
  markets?: Market[]; watched: string[]; history: Observation[]; scores: boolean;
}) {
  const [following, setFollowing] = useState(false);
  const catalogue = new Map(markets?.map(m => [m.id, m]));
  const visible = history.filter(item => catalogue.has(item.id) && (!following || watched.includes(item.id)));
  const snapshots = [...catalogue.values()].filter(m => !following || watched.includes(m.id))
    .sort((a, b) => Number(watched.includes(b.id)) - Number(watched.includes(a.id))
      || Number(b.status === 'OPEN') - Number(a.status === 'OPEN') || b.volume - a.volume)
    .slice(0, 3);
  return <section className="card activity-feed" aria-label="Activity and scores">
    <div className="discovery-links">
      <a href="#updates" aria-current={!scores ? 'page' : undefined}><Icon name="Pulse" />Market activity</a>
      <a href="#scores" aria-current={scores ? 'page' : undefined}><Icon name="Cup" />Scores</a>
    </div>
    {scores ? <Scores /> : <>
      <div className="feed-title">
        <h2>This session</h2>
        <label className="check"><input type="checkbox" checked={following}
          onChange={e => setFollowing(e.target.checked)} />Watchlist only</label>
      </div>
      <p className="muted">Up to 50 changes between market checks. Times show when we saw them.</p>
      {!markets ? <p>Waiting for the catalogue…</p> : <>
        {!visible.length && <>
          <p>{following && !watched.length ? 'Save a market to follow its activity here.' :
            'No changes yet. Offers, trades and status changes will appear here.'}</p>
          {!!snapshots.length && <h3>Current snapshot</h3>}
        </>}
        {(visible.length > 0 || snapshots.length > 0) &&
          <ol className="activity-stream" tabIndex={0} aria-label={visible.length ? 'Observed changes' : 'Current markets'}>
            {visible.length ? visible.map(item =>
              <FeedRow key={item.id + ':' + item.observed} market={catalogue.get(item.id)!}
                watched={watched.includes(item.id)} move={item} />) :
              snapshots.map(market =>
                <FeedRow key={market.id} market={market} watched={watched.includes(market.id)} />)}
          </ol>}
        <TradeTape catalogue={catalogue} following={following} watched={watched} />
      </>}
    </>}
  </section>;
}

function FeedRow({ market, watched, move }: { market: Market; watched: boolean; move?: Observation }) {
  return <li className={watched && move ? 'catch-up' : ''}>
    <a href={'#market/' + market.id}>
      <img alt="" loading="lazy" src={'/images/' + artwork(market) + '.webp'} />
      <span>{market.question}
        {move ? <Movement move={move} /> : <small className="snapshot">
          {market.status === 'OPEN' ? 'Open' : 'Closed'} · {market.volume.toLocaleString('en')} {market.volume === 1 ? 'share' : 'shares'} traded
        </small>}
      </span>
      {watched ? <span aria-label="On your watchlist" role="img"><Icon name="Watchlist" /></span> : <Icon name="Next" />}
    </a>
  </li>;
}
