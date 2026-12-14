import { useEffect, useRef, useState } from 'react';
import { errorMessage, post } from './api';
import { date, useRead } from './read';

const path = '/staff/liquidity-investigations';
const classifications = {
  CONFIRMED: 'Confirmed liquidity issue', FALSE_POSITIVE: 'False positive',
  EXPECTED: 'Expected market behaviour', INSUFFICIENT: 'Insufficient evidence', DUPLICATE: 'Duplicate incident',
};
const sources = { OPENING: 'Opening evidence', EXECUTIONS: 'Orders and fills', SAMPLES: 'Book samples', GAP: 'Evidence gap' };
const actions = { ACKNOWLEDGE: 'Acknowledged', FINDING: 'Finding recorded', COMPLETE: 'Review completed', CORRECTION: 'Correction' };
type Action = keyof typeof actions;
type Incident = {
  id: number; marketId: string; question: string; outcome: string; side: string; kind: string; priority: string;
  openedAt: string; evidence: string | null; reason: string | null; clearedAt: string | null;
  revision: number; classification: keyof typeof classifications | null; status: 'NEW' | 'INVESTIGATING' | 'COMPLETED';
};
type Review = {
  action: Action; recordedAt: string; operatorName: string; classification: keyof typeof classifications | null;
  source: keyof typeof sources | null; rationale: string | null; relatedId: number | null;
};
type Event = { occurredAt: string; description: string; observed: boolean };
type Detail = { incident: Incident; reviews: Review[]; window: { commands: Event[]; samples: Event[]; truncated: boolean } };
type Report = {
  entries: Incident[]; nextBefore: number | null;
  summary: { total: number; investigating: number; completed: number; confirmed: number; falsePositive: number;
    expected: number; insufficient: number; duplicates: number; missingEvidence: number;
    medianAckSeconds: number | null; medianReviewSeconds: number | null };
};

function options(items: Record<string, string>) {
  return Object.entries(items).map(([key, label]) => <option key={key} value={key}>{label}</option>);
}

function Timeline({ incident: item, reviews, window }: Detail) {
  const rows: Pick<Event, "occurredAt" | "description">[] = [...window.commands, ...window.samples,
    { occurredAt: item.openedAt, description: 'Alert opened' },
    ...reviews.map(r => ({
      occurredAt: r.recordedAt, description: actions[r.action] + ' · ' + r.operatorName
        + (r.classification && r.source ? ' · ' + classifications[r.classification] + ' · ' + sources[r.source]
          + (r.relatedId ? ' · #' + r.relatedId : '') + ' — ' + r.rationale : ''),
    }))];
  if (item.clearedAt) rows.push({ occurredAt: item.clearedAt, description: 'Scanner · ' + item.reason });
  rows.sort((a, b) => Date.parse(a.occurredAt) - Date.parse(b.occurredAt));
  return <details>
    <summary>Evidence and review timeline</summary>
    <p>Orders and fills within 15 minutes of opening, plus surrounding five-minute buckets.
      Missing samples cannot establish recovery. Review history spans the entire case.</p>
    {window.truncated && <strong>Showing only the 100 commands closest to opening.</strong>}
    {!window.commands.length && <p>No matching orders or cancellations in this window.</p>}
    <ol className="stack">{rows.map((e, i) => <li key={i}>
      <time dateTime={e.occurredAt}>{new Date(e.occurredAt).toISOString().replace('T', ' ').replace('Z', ' UTC')}</time>
      <div style={{ overflowWrap: 'anywhere' }}>{e.description}</div>
    </li>)}</ol>
  </details>;
}

export function Investigation({ id, close, changed }: { id: number; close: () => void; changed: () => void }) {
  const [revision, reload] = useState(0);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const [classification, classify] = useState('');
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => { heading.current?.focus(); }, []);
  const { value, error } = useRead<Detail>(path + '/' + id + '?refresh=' + revision, revision, false);
  const item = value?.incident;
  async function save(action: Action, form?: HTMLFormElement) {
    if (!item) return;
    const data = form && new FormData(form);
    const finding = data ? { classification, source: data.get('source'), rationale: data.get('rationale'),
      relatedId: classification === 'DUPLICATE' ? Number(data.get('relatedId')) : null } : {};
    setBusy(true);
    try {
      await post(path + '/' + id + '/actions', { revision: item.revision, action, ...finding });
      setMessage(actions[action] + '.');
      classify('');
      reload(n => n + 1);
      changed();
    } catch (e) { setMessage(errorMessage(e)); }
    finally { setBusy(false); }
  }
  return <article className="card stack" aria-labelledby="investigation-title">
    <h3 id="investigation-title" tabIndex={-1} ref={heading}>Investigation #{id}</h3>
    <div className="form-grid">
      <button disabled={busy} onClick={close}>Close investigation view</button>
      <button disabled={busy} onClick={() => { setMessage(''); reload(n => n + 1); }}>Refresh investigation</button>
    </div>
    <span role="status">{message}</span>
    {error ? <p role="alert">Investigation unavailable. {error}</p> : !value || !item ? <p>Loading…</p> : <>
      <strong>{item.question} · {item.outcome} {item.side}</strong>
      <span>{item.priority} · {item.kind} · {item.status} · {item.reason ?? 'No recorded clearance'}</span>
      <p>{item.evidence ?? 'Opening evidence unavailable.'}</p>
      <Timeline {...value} />
      {item.classification && <strong>Latest finding · {classifications[item.classification]}</strong>}
      {item.status === 'NEW' ? <button disabled={busy} onClick={() => void save('ACKNOWLEDGE')}>
        Acknowledge alert and start review</button> : <>
        <form className="stack" onSubmit={e => {
          e.preventDefault();
          void save(item.status === 'COMPLETED' ? 'CORRECTION' : 'FINDING', e.currentTarget);
        }}>
          <div className="form-grid">
            <label>Classification<select disabled={busy} required value={classification} onChange={e => classify(e.target.value)}>
              <option value="">Select a finding</option>{options(classifications)}
            </select></label>
            <label>Evidence reviewed<select disabled={busy} name="source" required defaultValue="">
              <option value="">Select evidence</option>
              {Object.entries(sources).filter(([key]) => key === 'GAP' || (key === 'OPENING' && item.evidence)
                || (key === 'EXECUTIONS' && value.window.commands.length)
                || (key === 'SAMPLES' && value.window.samples.some(s => s.observed)))
                .map(([key, label]) => <option key={key} value={key}>{label}</option>)}
            </select></label>
          </div>
          {classification === 'DUPLICATE' && <label>Earlier case ID for this market
            <input disabled={busy} name="relatedId" type="number" min="1" max={item.id - 1} required /></label>}
          <label>Rationale (synthetic facts only, no personal data)
            <input disabled={busy} name="rationale" maxLength={500} required pattern=".*\S.*" /></label>
          <button disabled={busy}>{item.status === 'COMPLETED' ? 'Append correction' : 'Record finding'}</button>
        </form>
        {item.status === 'INVESTIGATING' && item.classification && <button disabled={busy || !!classification}
          onClick={() => void save('COMPLETE')}>Complete review with latest finding</button>}
      </>}
    </>}
  </article>;
}

function Summary({ summary: s }: Report) {
  const seconds = (n: number | null) => n === null ? '—' : n + ' s';
  return <>
    <div className="resolution-terms">
      <strong>{s.total} matching {s.total === 1 ? 'alert' : 'alerts'}</strong><span>{s.total - s.investigating - s.completed} new</span>
      <span>{s.investigating} investigating</span><span>{s.completed} completed</span>
      <span>Median acknowledgement {seconds(s.medianAckSeconds)}</span>
      <span>Median review {seconds(s.medianReviewSeconds)}</span>
      <span>{s.missingEvidence} missing opening evidence</span>
    </div>
    <p>Latest operator findings, including work in progress. These counts do not measure detector accuracy.</p>
    <div className="resolution-terms"><span>{s.confirmed} confirmed</span><span>{s.falsePositive} false positives</span>
      <span>{s.expected} expected</span><span>{s.insufficient} insufficient evidence</span>
      <span>{s.duplicates} duplicates</span></div>
  </>;
}

export function InvestigationReport({ revision, open }: { revision: number; open: (id: number) => void }) {
  const [query, setQuery] = useState('');
  const [pages, setPages] = useState<number[]>([]);
  const [refresh, bump] = useState(0);
  const cursor = pages.at(-1);
  const { value, error } = useRead<Report>(path + '?' + query + (cursor ? '&before=' + cursor : ''), revision + refresh, false);
  function filter(name: string, label: string, items: string[]) {
    return <label>{label}<select name={name}><option value="">All</option>
      {items.map(x => <option key={x}>{x}</option>)}</select></label>;
  }
  return <section className="card stack" aria-label="Investigation report">
    <h3>Investigation report</h3>
    <form className="stack" onSubmit={e => {
      e.preventDefault();
      const params = new URLSearchParams();
      new FormData(e.currentTarget).forEach((v, k) => { if (String(v).trim()) params.set(k, String(v).trim()); });
      setPages([]); setQuery(params.toString()); bump(n => n + 1);
    }}>
      <div className="resolution-terms">
        <label>Opened from (UTC)<input type="date" name="from" /></label>
        <label>Through (UTC)<input type="date" name="to" /></label>
        <label>Question or market ID<input name="market" maxLength={150} /></label>
        {filter('category', 'Category', ['POLITICS', 'SPORTS', 'ENTERTAINMENT', 'ECONOMICS'])}
        {filter('kind', 'Alert type', ['WITHDRAWAL', 'SLIPPAGE', 'WAITING', 'SHORTAGE'])}
        {filter('priority', 'Priority', ['High', 'Medium', 'Low'])}
        {filter('status', 'Review status', ['NEW', 'INVESTIGATING', 'COMPLETED'])}
        <label>Latest classification<select name="classification"><option value="">All</option>{options(classifications)}</select></label>
      </div>
      <button>Apply report filters</button>
    </form>
    {error ? <p role="alert">Report unavailable. {error}</p> : !value ? <p>Loading report…</p> : <>
      <Summary {...value} />
      <ul className="stack">{value.entries.map(e => <li key={e.id} className="stack">
        <span>{e.question} · {e.outcome} {e.side} · {e.kind} · {date(e.openedAt)}</span>
        <button onClick={() => open(e.id)}>Review #{e.id} · {e.status}</button>
      </li>)}</ul>
      {cursor && <button onClick={() => setPages(p => p.slice(0, -1))}>Previous cases</button>}
      {value.nextBefore && <button onClick={() => setPages(p => [...p, value.nextBefore!])}>Older cases</button>}
    </>}
  </section>;
}
