import { BlindObservations } from './BlindObservations';
import { useState } from 'react';
import { Investigation, InvestigationReport } from './Investigations';
import { date, useRead } from './read';

type Entry = {
  id: number; question: string; outcome: string; side: string; kind: string; priority: string;
  openedAt: string; acknowledgedAt: string | null; resolvedAt: string | null;
  clearedAt: string | null; reason: string | null; evidence: string | null;
};
type Board = {
  enabled: boolean; checkedAt: string | null; stale: boolean; entries: Entry[];
  rules: { shares: number; credits: number; minutes: number };
};
const path = '/staff/liquidity-alerts';

export function LiquidityAlerts() {
  const [revision, refresh] = useState(0);
  const [selected, select] = useState<number>();
  const [report, showReport] = useState(false);
  const { value, error } = useRead<Board>(path, revision, false);
  const active = value?.entries.filter(e => !e.clearedAt && !e.resolvedAt) ?? [];
  const history = value?.entries.filter(e => e.clearedAt || e.resolvedAt) ?? [];

  function row(e: Entry) {
    return <li key={e.id} className="card stack">
      <strong>{e.priority} · {e.kind} · {e.outcome} {e.side}</strong>
      <span>{e.question}</span>
      <span>Opened {date(e.openedAt)}</span>
      {e.evidence && <span>At opening · {e.evidence}</span>}
      {e.acknowledgedAt && <span>Acknowledged {date(e.acknowledgedAt)}</span>}
      {e.resolvedAt && <span>Review completed {date(e.resolvedAt)}</span>}
      {e.clearedAt ? <span>{e.reason} · {date(e.clearedAt)}</span>
        : e.resolvedAt && <span>Awaiting observed recovery</span>}
      <button onClick={() => select(e.id)}>Investigate #{e.id}</button>
    </li>;
  }

  return <section className="card stack" aria-labelledby="alert-centre">
    <h2 id="alert-centre" tabIndex={-1}>Liquidity alert centre</h2>
    {new URLSearchParams(location.search).get('rehearsal') === '1' && <BlindObservations />}
    <p>Synthetic rehearsal only. Reviews have no effect on trading.</p>
    <button onClick={() => refresh(n => n + 1)}>Refresh alerts</button>
    {selected && <Investigation key={selected} id={selected} close={() => select(undefined)}
      changed={() => refresh(n => n + 1)} />}
    <button aria-expanded={report} onClick={() => showReport(!report)}>
      {report ? 'Hide investigation report' : 'Open investigation report'}</button>
    {report && <InvestigationReport revision={revision} open={select} />}
    {error ? <p role="alert">Alerts unavailable. {error}</p> : !value ? <p>Loading alerts…</p> : <>
      {!value.enabled && <strong>Collection disabled</strong>}
      <p>{value.checkedAt ? 'Last scan ' + date(value.checkedAt) : 'No completed scan.'}
        {value.stale && ' Current conditions unknown.'}</p>
      <details><summary>Provisional rules</summary>
        <p>Shortage requires three consecutive low readings or the same side missing across three
          observations after activity. An empty book counts for both sides.</p>
        <p>Over five minutes, slippage requires at least {value.rules.shares * value.rules.credits} adverse
          credits in total and an average of at least {value.rules.credits} per share.</p>
        <p>Withdrawal requires at least {value.rules.shares} opposing shares cancelled in five minutes.
          Depth must fall by at least half and by at least {value.rules.shares} shares, or end empty.</p>
        <p>Waiting flags an untouched order at the best price after {value.rules.minutes} minutes when
          the spread is at most four credits or there is no opposing quote. Intent is unknown.</p>
      </details>
      <h3>Awaiting review ({active.length})</h3>
      {active.length > 0 && <ul className="stack">{active.map(row)}</ul>}
      <details><summary>Recent history ({history.length} of up to 50)</summary>
        {history.length > 0 && <ul className="stack">{history.map(row)}</ul>}
      </details>
    </>}
  </section>;
}
