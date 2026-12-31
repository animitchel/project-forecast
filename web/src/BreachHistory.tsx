import { BreachAnalytics } from './BreachAnalytics';
import { useState } from 'react';
import { post } from './api';
import { date } from './read';
import type { Risk } from './RiskPreferences';

export type Breach = {
  id: string; scope: 'TOTAL' | 'CATEGORY' | 'MARKET'; label: string; threshold: number;
  amount: string; total: string; detectedAt: string; acknowledgedAt: string | null;
  endedAt: string | null; reason: 'RECOVERED' | 'DISABLED' | 'CHANGED' | null;
  notifyBreach: boolean; notifyRecovery: boolean;
  endAmount: string | null; endTotal: string | null; recoveryAckAt: string | null;
};

export function pendingEvent(b: Breach) {
  if (!b.endedAt && b.notifyBreach && !b.acknowledgedAt) return 'breach';
  if (b.reason === 'RECOVERED' && b.notifyRecovery && !b.recoveryAckAt) return 'recovery';
  return null;
}

const fmt = (s: string) => BigInt(s).toLocaleString('en');
const reasons = { RECOVERED: 'Recovered', DISABLED: 'Limit disabled', CHANGED: 'Limit changed' };

function observation(b: Breach, amount: string, total: string) {
  return (b.scope === 'TOTAL' ? fmt(amount) : fmt(amount) + ' of ' + fmt(total)) + ' directional shares';
}

export function alertSummary(pending: Breach[]) {
  const recoveries = pending.filter(b => b.reason === 'RECOVERED').length;
  const active = pending.length - recoveries;
  return [active && active + (active === 1 ? ' new breach' : ' new breaches'),
    recoveries && recoveries + (recoveries === 1 ? ' recovery' : ' recoveries')].filter(Boolean).join(' · ');
}

const filters = [['all', 'All events'], ['new', 'Unacknowledged'],
  ['active', 'Active breaches'], ['recovered', 'Recoveries']] as const;

export function BreachHistory({ risk }: { risk: Risk }) {
  const [busy, setBusy] = useState(false);
  const [message, tell] = useState('');
  const [filter, select] = useState('all');
  const rows = risk.breaches?.filter(b => filter === 'all' || (filter === 'new' && pendingEvent(b))
    || (filter === 'active' && !b.endedAt) || (filter === 'recovered' && b.reason === 'RECOVERED'));
  async function acknowledge(id: string, event: string) {
    setBusy(true);
    tell('');
    try {
      await post('/portfolio/risk/breaches/' + id + '/' + event + '/acknowledge');
      tell(event === 'breach' ? 'Breach acknowledged. Active limits still apply.' : 'Recovery acknowledged.');
    } catch {
      tell('Could not confirm acknowledgement. Check the latest history and retry.');
    } finally {
      risk.refresh();
      setBusy(false);
    }
  }
  return <>
  <details className="alert-controls breach-history">
    <summary>Exposure breach history<span aria-live="polite">
      {risk.pending.length > 0 && ' · ' + alertSummary(risk.pending)}</span></summary>
    <p>Checked about every four seconds. Brief changes between checks may be missed.
      Includes active breaches, unread recoveries and the latest 50 closed episodes.</p>
    <div className="list-pills">{filters.map(([key, label]) =>
      <button key={key} aria-pressed={filter === key} onClick={() => select(key)}>{label}</button>)}</div>
    <p aria-live="polite">{message}</p>
    {risk.breachError ? <p>Exposure history unavailable. Retrying…</p>
      : !rows ? <p>Loading exposure history…</p>
      : !rows.length ? <p>No matching exposure alerts.</p>
      : rows.map(b => {
        const event = pendingEvent(b);
        return <article key={b.id}>
          <strong>{b.reason ? reasons[b.reason] : 'Active breach'} · {b.label}</strong>
          <p>Limit {b.threshold.toLocaleString('en')}{b.scope === 'TOTAL' ? ' shares' : '%'}
            {' · '}{observation(b, b.amount, b.total)} at detection</p>
          <p>Detected {date(b.detectedAt)}</p>
          {!b.notifyBreach && <p>Breach notification muted</p>}
          {b.reason === 'RECOVERED' && !b.notifyRecovery && <p>Recovery notification muted</p>}
          {b.acknowledgedAt && <p>Breach acknowledged {date(b.acknowledgedAt)}</p>}
          {b.endedAt && b.reason && <p>{reasons[b.reason]} {date(b.endedAt)}
            {' · '}{observation(b, b.endAmount!, b.endTotal!)}</p>}
          {b.recoveryAckAt && <p>Recovery acknowledged {date(b.recoveryAckAt)}</p>}
          {event && <button disabled={busy} onClick={() => void acknowledge(b.id, event)}>
            Acknowledge {event}</button>}
        </article>;
      })}
  </details>
  {!risk.breachError && <BreachAnalytics />}
  </>;
}
