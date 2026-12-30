import { WatchReport, WatchSuggestions } from './WatchReport';
import { WatchHistory } from './WatchHistory';
import { WatchLayout } from './WatchLayout';
import { useEffect, useState } from 'react';
import type { Market } from './api';

type Trend = { yes: number[]; no: number[]; startVolume: number };
export type Trends = ReadonlyMap<string, Trend>;
const day = 86_400_000;
const lagos = new Intl.DateTimeFormat('en-GB', {
  day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit', timeZone: 'Africa/Lagos',
});

function append(series: number[] = [], ask: number | null) {
  if (ask === null) return [];
  return series.at(-1) === ask ? series : [...series.slice(-11), ask];
}

export function observe(previous: Trends, markets: Market[], watched: string[]): Trends {
  const saved = new Set(watched);
  const next = new Map<string, Trend>();
  for (const m of markets) {
    if (m.status !== 'OPEN' || !saved.has(m.id)) continue;
    const prior = previous.get(m.id);
    next.set(m.id, {
      yes: append(prior?.yes, m.yesAsk), no: append(prior?.no, m.noAsk),
      startVolume: Math.min(prior?.startVolume ?? m.volume, m.volume),
    });
  }
  return next;
}

export function useWatchTrends(markets?: Market[], watched?: string[]) {
  const [trends, setTrends] = useState<Trends>(new Map());
  useEffect(() => {
    setTrends(previous => observe(previous, markets ?? [], watched ?? []));
  }, [markets, watched]);
  return trends;
}

function change(series: number[]) {
  return series.length < 2 ? 0 : series.at(-1)! - series[0]!;
}

export function dashboard(markets: Market[], trends: Trends, now: number) {
  const open = markets.flatMap(market => {
    const cutoff = Date.parse(market.closesAt);
    const trend = trends.get(market.id);
    if (!trend || market.status !== 'OPEN' || !(cutoff > now)) return [];
    const magnitude = Math.max(Math.abs(change(trend.yes)), Math.abs(change(trend.no)));
    return [{ market, cutoff, trend, magnitude }];
  }).sort((a, b) => a.cutoff - b.cutoff || a.market.id.localeCompare(b.market.id));
  return {
    count: open.length,
    soon: open.filter(row => row.cutoff <= now + day).length,
    shares: open.reduce((total, row) => total + Math.max(0, row.market.volume - row.trend.startVolume), 0),
    cutoffs: open.slice(0, 3),
    movers: open.filter(row => row.magnitude > 0).sort((a, b) => b.magnitude - a.magnitude).slice(0, 3),
  };
}

function AskTrend({ side, series }: { side: string; series: number[] }) {
  const delta = change(series);
  const low = Math.min(...series);
  const range = Math.max(1, Math.max(...series) - low);
  return <div className="ask-trend">
    <span>{side}</span>
    <span>{series.length > 1 && series[0] + ' → '}{series.at(-1) ?? 'No ask'}</span>
    {series.length > 1 && <>
      <svg viewBox="0 0 86 26" width="86" height="26" aria-hidden="true">
        <polyline fill="none" stroke="currentColor" strokeWidth="2" strokeLinejoin="round"
          points={series.map((value, i) => (2 + 82 * i / (series.length - 1)) + ',' + (23 - 20 * (value - low) / range)).join(' ')} />
      </svg>
      <b data-sign={Math.sign(delta)}>{delta > 0 ? '+' : ''}{delta}</b>
    </>}
  </div>;
}

export function WatchDashboard({ markets, trends, catalogue, watched, topics }: {
  markets: Market[]; trends: Trends; catalogue: Market[]; watched: string[]; topics: string[];
}) {
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);
  const view = dashboard(markets, trends, now);
  if (!markets.length) return null;
  return <section className="card watch-dashboard" aria-labelledby="watch-overview">
    <h2 id="watch-overview">Your watchlist at a glance</h2>
    <dl>
      <div><dt>Open markets</dt><dd>{view.count}</dd></div>
      <div><dt>Closing in 24h</dt><dd>{view.soon}</dd></div>
      <div><dt>Shares traded this session</dt><dd>{view.shares.toLocaleString('en')}</dd></div>
    </dl>
    <WatchReport key={JSON.stringify(markets.map(m => m.id).sort())} markets={markets} />
    <WatchLayout>{{
      movers: <>
        <h3>Largest ask changes</h3>
        {!view.movers.length && <p className="muted">No net ask changes yet. Trends start when a listed ask changes.</p>}
        {view.movers.map(({ market, trend }) => <article key={market.id}>
          <a href={'#market/' + market.id}>{market.question}</a>
          <AskTrend side="YES" series={trend.yes} />
          <AskTrend side="NO" series={trend.no} />
        </article>)}
      </>,
      cutoffs: <>
        <h3>Upcoming cutoffs</h3>
        {!view.cutoffs.length && <p>No upcoming cutoffs.</p>}
        {view.cutoffs.map(({ market, cutoff }) => <article key={market.id}>
          <a href={'#market/' + market.id}>{market.question}</a>
          <time dateTime={market.closesAt}>{lagos.format(cutoff)} WAT</time>
          {cutoff <= now + day && <strong>Within 24h</strong>}
        </article>)}
      </>,
      history: <WatchHistory markets={markets} />,
    }}</WatchLayout>
    <p className="muted">Summary totals cover open markets matching your filters. Shares count market activity observed while saved in this tab.
      The largest changes use up to 12 distinct asks per side on separate scales. A failed refresh resets session trends.</p>
    <WatchSuggestions catalogue={catalogue} watched={watched} markets={markets} topics={topics} now={now} />
  </section>;
}
