import { ProfileComparison } from './ProfileComparison';
import { RiskTools } from './RiskTools';
import type { ScenarioMarket } from './riskReview';
import { Diversification, LimitControls, ScenarioLibrary, type Risk } from './RiskPreferences';
import { useState } from 'react';
import type { Portfolio } from './api';
import { payouts, simulate, type Result } from './exposure';

const fmt = (value: bigint) => value.toLocaleString('en');
const results: Result[] = ['YES', 'NO', 'VOID'];

function Concentration({ amount, total }: { amount: bigint; total: bigint }) {
  if (!total) return null;
  const tenths = amount * 1000n / total;
  return <div className="exposure-bar">
    <div aria-hidden="true"><i style={{ width: Number(tenths) / 10 + '%' }} /></div>
    <span>{Number(tenths) / 10}%{amount * 2n >= total && <b> · Concentrated</b>}</span>
  </div>;
}

function Practice() {
  const [yes, setYes] = useState(2);
  const [no, setNo] = useState(1);
  const values = payouts(BigInt(yes), BigInt(no), 100n, 50n);
  return <details className="alert-controls practice-exposure">
    <summary>Try a fictional example</summary>
    <p>Separate example with 100 credits per winning share, zero per losing share and 50 per share for VOID.</p>
    <label>Practice YES shares · {yes}
      <input type="range" min="0" max="20" value={yes} onChange={e => setYes(Number(e.target.value))} /></label>
    <label>Practice NO shares · {no}
      <input type="range" min="0" max="20" value={no} onChange={e => setNo(Number(e.target.value))} /></label>
    <p aria-live="polite" aria-atomic="true">Gross virtual credits · {results.map(r => r + ' ' + fmt(values[r])).join(' · ')}</p>
  </details>;
}

function Simulator({ markets }: { markets: ScenarioMarket[] }) {
  const [choices, setChoices] = useState(new Map<string, Result>());
  const selected = markets.map(m => choices.get(m.marketId) ?? 'VOID');
  const totals = simulate(markets.map(m => m.values), selected);
  const outcomes = new Map(markets.map((m, i) => [m.marketId, selected[i]!]));
  return <>
    {!!markets.length && <div className="scenario">
      <h3>Simulate settlement</h3>
      <p>Choose an outcome per market. Assumes you hold all current shares through settlement with no further fills.
        Gross payouts exclude past costs and sales. No orders or credits change.</p>
      {markets.map((m, i) => <div key={m.marketId} className="scenario-row">
        <label>{m.question}
          <select value={selected[i]} onChange={event =>
            setChoices(new Map(choices).set(m.marketId, event.target.value as Result))}>
            {results.map(r => <option key={r} value={r}>{r} · {fmt(m.values[r])} credits</option>)}
          </select>
        </label>
      </div>)}
      <div className="scenario-total" aria-live="polite" aria-atomic="true">
        Gross payout · {fmt(totals.selected)} virtual credits
        <small>Independent range · {fmt(totals.low)} to {fmt(totals.high)} across {markets.length} included {markets.length === 1 ? 'market' : 'markets'}</small>
      </div>
      <p className="muted">The range combines each market’s lowest and highest payout. Related outcomes may be incompatible.</p>
      <button onClick={() => setChoices(new Map())}>Reset to VOID</button>
    </div>}
    <ScenarioLibrary markets={markets} outcomes={outcomes} load={setChoices} />
  </>;
}

export function PortfolioRisk({ portfolio, risk }: { portfolio: Portfolio; risk: Risk }) {
  const analysis = risk.analysis;
  if (!analysis) return <p role="alert">Exposure unavailable. Share quantities could not be verified.</p>;
  const { rows, pairs, total, categories, reserved } = analysis;
  const markets = rows.flatMap(m => m.values ? [{ marketId: m.marketId, category: m.category, question: m.question, values: m.values }] : []);
  const buys = portfolio.orders.filter(o => o.side === 'BUY').length;
  return <section className="card exposure" aria-labelledby="exposure-title">
    <h2 id="exposure-title" tabIndex={-1}>Exposure and scenarios</h2>
    <LimitControls risk={risk} />
    <ProfileComparison />
    <RiskTools />
    {rows.length ? <>
      <div className="exposure-stats">
        <span>Held markets<b>{rows.length}</b></span>
        <span>YES + NO pairs<b>{fmt(pairs)}</b></span>
        <span>Directional shares<b>{fmt(total)}</b></span>
      </div>
      <Diversification analysis={analysis} />
      <p>One YES and one NO in the same market form a pair. Remaining shares are directional.
        A market or category is flagged at 50% of your directional shares.</p>
      {total > 0n ? <>
        <h3>Category concentration</h3>
        {[...categories].map(([name, count]) => count > 0n && <div className="risk-category" key={name}>
          <strong>{name} · {fmt(count)}</strong><Concentration amount={count} total={total} />
        </div>)}
      </> : <p>All held shares are paired. No directional concentration.</p>}
      <h3>Market exposure</h3>
      {rows.map(m => <article key={m.marketId}>
        <strong>{m.question}</strong>
        <p>YES {fmt(m.yes)} · NO {fmt(m.no)} · {fmt(m.matched)} paired
          {m.directional > 0n && ' · ' + fmt(m.directional) + ' unpaired ' + (m.yes > m.no ? 'YES' : 'NO')}</p>
        <Concentration amount={m.directional} total={total} />
        {!m.values && <p className="muted">Excluded from simulation · {m.finalized ? 'Final decision recorded' : 'No published payout terms'}</p>}
      </article>)}
      <p className="muted">Concentration measures share counts. It does not estimate loss, likelihood or how easily you can sell.</p>
    </> : <p>No shares held. You can explore the fictional example below.</p>}
    {reserved > 0n && <p>{fmt(reserved)} {reserved === 1n ? 'share reserved for sale is' : 'shares reserved for sale are'} still included. Fills can change the mix.</p>}
    {buys > 0 && <p>{buys} open buy {buys === 1 ? 'order is' : 'orders are'} excluded until filled.</p>}
    <Simulator key={JSON.stringify(markets.map(m => m.marketId).sort())} markets={markets} />
    <Practice />
  </section>;
}
