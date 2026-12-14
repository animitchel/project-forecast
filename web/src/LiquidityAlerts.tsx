import { useState } from 'react';
import { errorMessage, post } from './api';
import { date, useRead } from './read';

type Entry = {
  id: number; question: string; outcome: string; side: string; kind: string; priority: string;
  openedAt: string; acknowledgedAt: string | null; resolvedAt: string | null;
  clearedAt: string | null; reason: string | null;
};
type Board = {
  enabled: boolean; checkedAt: string | null; stale: boolean; entries: Entry[];
  rules: { shares: number; credits: number; minutes: number };
};
const path = '/staff/liquidity-alerts';

export function LiquidityAlerts() {
  const [revision, refresh] = useState(0);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const { value, error } = useRead<Board>(path, revision, false);
  const active = value?.entries.filter(e => !e.clearedAt && !e.resolvedAt) ?? [];
  const history = value?.entries.filter(e => e.clearedAt || e.resolvedAt) ?? [];

  async function review(entry: Entry) {
    setBusy(true);
    setMessage('');
    try {
      await post(path + '/' + entry.id + (entry.acknowledgedAt ? '/resolve' : '/acknowledge'));
      setMessage(entry.acknowledgedAt ? 'Review completed.' : 'Alert acknowledged.');
    } catch (e) {
      setMessage(errorMessage(e));
    } finally {
      refresh(n => n + 1);
      setBusy(false);
    }
  }

  function row(e: Entry) {
    return <li key={e.id} className="card stack">
      <strong>{e.priority} · {e.kind} · {e.outcome} {e.side}</strong>
      <span>{e.question}</span>
      <span>Opened {date(e.openedAt)}</span>
      {e.acknowledgedAt && <span>Acknowledged {date(e.acknowledgedAt)}</span>}
      {e.resolvedAt && <span>Review completed {date(e.resolvedAt)}</span>}
      {e.clearedAt ? <span>{e.reason} · {date(e.clearedAt)}</span>
        : e.resolvedAt ? <span>Awaiting observed recovery</span>
        : <button disabled={busy} onClick={() => void review(e)}>
          {e.acknowledgedAt ? 'Resolve alert' : 'Acknowledge alert'} #{e.id}
        </button>}
    </li>;
  }

  return <section className="card stack" aria-labelledby="alert-centre">
    <h2 id="alert-centre">Liquidity alert centre</h2>
    <p>Synthetic rehearsal only. Reviews have no effect on trading.</p>
    <button disabled={busy} onClick={() => refresh(n => n + 1)}>Refresh alerts</button>
    <span role="status">{message}</span>
    {error ? <p role="alert">Alerts unavailable. {error}</p> : !value ? <p>Loading alerts…</p> : <>
      {!value.enabled && <strong>Collection disabled</strong>}
      <p>{value.checkedAt ? 'Last scan ' + date(value.checkedAt) : 'No completed scan.'}
        {value.stale && ' Current conditions unknown.'}</p>
      <details><summary>Provisional rules</summary>
        <p>Shortage requires three consecutive low, same-sided or empty observations after activity.
          Slippage requires at least {value.rules.shares} shares averaging {value.rules.credits} or more adverse credits per share.
          Withdrawal requires one cancellation of at least {value.rules.shares} opposing shares.
          Both use the previous five minutes. Waiting flags an entirely unfilled order after {value.rules.minutes} minutes.</p>
      </details>
      <h3>Awaiting review ({active.length})</h3>
      {active.length > 0 && <ul className="stack">{active.map(row)}</ul>}
      <details><summary>Recent history ({history.length} of up to 50)</summary>
        {history.length > 0 && <ul className="stack">{history.map(row)}</ul>}
      </details>
    </>}
  </section>;
}
