import { useState } from 'react';
import { errorMessage, post } from './api';
import { date, useRead } from './read';

const path = '/staff/liquidity-investigations/blind';
type Book = { market: string; outcome: string };
type Note = Book & { key: string; side: string; rule: string; second: number; confidence: string; evidence: string };
type Event = { occurredAt: string; description: string };
type Board = { start: string; books: Book[]; observations: Note[];
  window: { commands: Event[]; samples: Event[]; truncated: boolean } };

export function BlindObservations() {
  const [market, selectMarket] = useState('');
  const [rule, selectRule] = useState('');
  const [version, reload] = useState(0);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const [key, renew] = useState(() => crypto.randomUUID());
  const { value, error } = useRead<Board>(path + (market ? '?market=' + encodeURIComponent(market) : ''), version, false);
  const selected = market ? value?.books.find(b => b.market === market) : value?.books[0];

  async function save(form: HTMLFormElement) {
    if (!selected) return;
    const data = new FormData(form);
    setBusy(true);
    try {
      await post(path + '/actions', { ...selected, key, rule, side: rule === 'SHORTAGE' ? 'BOOK' : data.get('side'),
        second: Number(data.get('second')), confidence: data.get('confidence'), evidence: data.get('evidence') });
      renew(crypto.randomUUID());
      form.reset();
      selectRule('');
      setMessage('Observation saved separately from alerts.');
      reload(n => n + 1);
    } catch (e) { setMessage(errorMessage(e)); }
    finally { setBusy(false); }
  }

  if (error) return <p role="alert">Rehearsal unavailable. Check the isolated session.</p>;
  if (!value || !selected) return <p>Loading rehearsal…</p>;
  const events = [...value.window.commands, ...value.window.samples]
    .sort((a, b) => Date.parse(a.occurredAt) - Date.parse(b.occurredAt));
  return <section className="card stack" aria-label="Blind rehearsal">
    <h3>Blind rehearsal</h3>
    <p>Review the full 20-minute replay, including markets without alerts. Live collection is off.
      Record the suspected incident time, even if you discovered it later.</p>
    <label>Rehearsal market<select disabled={busy} value={selected.market} onChange={e => {
      selectMarket(e.target.value); selectRule(''); setMessage(''); renew(crypto.randomUUID());
    }}>
      {value.books.map(b => <option key={b.market} value={b.market}>{b.market} · {b.outcome}</option>)}
    </select></label>
    <details>
      <summary>Replay evidence · {date(value.start)}</summary>
      {value.window.truncated && <p>Limited to 100 commands closest to the midpoint.</p>}
      <ol className="stack">{events.map((e, i) => <li key={i}>
        {Math.floor((Date.parse(e.occurredAt) - Date.parse(value.start)) / 1000)} s · {e.description}
      </li>)}</ol>
    </details>
    <form className="stack" onSubmit={e => { e.preventDefault(); void save(e.currentTarget); }}>
      <div className="resolution-terms">
        <label>Suspected condition<select disabled={busy} required value={rule} onChange={e => selectRule(e.target.value)}>
          <option value="">Choose a condition</option><option>SHORTAGE</option><option>SLIPPAGE</option>
          <option>WITHDRAWAL</option><option>WAITING</option>
        </select></label>
        {rule !== 'SHORTAGE' && <label>Affected incoming side<select disabled={busy} name="side" required>
          <option value="">Choose a side</option><option>BUY</option><option>SELL</option>
        </select></label>}
        <label>Seconds from replay start<input disabled={busy} name="second" type="number" min="0" max="1200" required /></label>
        <label>Confidence<select disabled={busy} name="confidence" required>
          <option value="">Choose confidence</option><option>LOW</option><option>MEDIUM</option><option>HIGH</option>
        </select></label>
      </div>
      <label>Observed evidence (fictional facts only)<input disabled={busy} name="evidence" maxLength={500} required /></label>
      <button disabled={busy}>Record unalerted observation</button>
    </form>
    <span role="status">{message}</span>
    <details><summary>Observations ({value.observations.length})</summary>
      <ul>{value.observations.map(n => <li key={n.key} style={{ overflowWrap: 'anywhere' }}>
        {n.market} · {n.outcome} {n.side} · {n.rule} · {n.second} s · {n.confidence} · {n.evidence}
      </li>)}</ul>
    </details>
  </section>;
}
