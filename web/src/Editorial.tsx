import { useState } from 'react';
import { errorMessage, post } from './api';
import { date, useRead } from './read';
import { stories } from './NigeriaStories';

type Story = {
  id: string; eventId: string | null; suggestedEvent: string | null; origin: string; matchReason: string;
  sourceTime: string; receivedAt: string; decidedAt: string | null; breaking: boolean; publisher: string; sourceDate: string; url: string; headline: string; summary: string;
  state: 'PENDING' | 'SCHEDULED' | 'LIVE' | 'DECLINED' | 'WITHDRAWN';
  insight: string | null; publishAt: string | null; reviewer: string | null;
};
type Queue = {
  now: string; provider: { status: string; scanned: string | null; received: number; imported: number; skipped: number };
  stories: Story[]; health: { scanned: string | null; status: string; imported: number } };

function duration(ms: number) {
  if (ms < 60000) return '<1 min';
  if (ms < 3600000) return Math.floor(ms / 60000) + ' min';
  return Math.floor(ms / 3600000) + ' h';
}

function EditorialAnalytics({ queue }: { queue: Queue }) {
  const rows = queue.stories;
  const pending = rows.filter(r => !r.decidedAt);
  const decided = rows.filter(r => r.decidedAt);
  const automated = rows.filter(r => r.matchReason !== 'Provided');
  const approved = decided.filter(r => r.state !== 'DECLINED').length;
  const elapsed = decided.reduce((total, r) => total + Date.parse(r.decidedAt!) - Date.parse(r.receivedAt), 0);
  const oldest = pending.reduce((max, r) => Math.max(max, Date.parse(queue.now) - Date.parse(r.receivedAt)), 0);
  const publishers = new Map<string, number>();
  for (const r of rows) publishers.set(r.publisher, (publishers.get(r.publisher) ?? 0) + 1);
  return <section aria-label="Editorial analytics">
    <h3>Editorial analytics</h3>
    <dl className="editorial-metrics">
      <div><dt>Reviewed</dt><dd>{decided.length} / {rows.length}</dd></div>
      <div><dt>Approval rate</dt><dd>{decided.length ? Math.round(100 * approved / decided.length) + '%' : '—'}</dd></div>
      <div><dt>Mean review time</dt><dd>{decided.length ? duration(elapsed / decided.length) : '—'}</dd></div>
      <div><dt>Oldest pending</dt><dd>{pending.length ? duration(oldest) : '—'}</dd></div>
      <div><dt>Auto-matched</dt><dd>{automated.filter(r => r.suggestedEvent).length} / {automated.length}</dd></div>
      <div><dt>Breaking now</dt><dd>{rows.filter(r => r.breaking).length}</dd></div>
    </dl>
    <p className="muted">All-time first decisions, including later withdrawals. Auto-matching excludes supplied question IDs.</p>
    <details><summary>Reports by publisher ({publishers.size})</summary>
      {Array.from(publishers).sort((a, b) => b[1] - a[1]).map(([name, count]) =>
        <div className="publisher-row" key={name}><span>{name}</span>
          <meter aria-label={name + ' reports'} max={rows.length} value={count} /><strong>{count}</strong></div>)}
    </details>
  </section>;
}

export function Editorial() {
  const [revision, reload] = useState(0);
  const { value, error } = useRead<Queue>('/staff/news', revision);
  const [filter, select] = useState('ALL');
  const [feedback, show] = useState('');
  const [busy, lock] = useState(false);
  async function send(path: string, data?: unknown) {
    lock(true);
    show('');
    try {
      await post('/staff/news/' + path, data);
      show(path === 'scan' ? 'Scan finished. Check the inbox status below.' : 'Editorial decision recorded.');
    } catch (e) {
      show(errorMessage(e));
    } finally {
      lock(false);
      reload(n => n + 1);
    }
  }
  if (error) return <p role="alert">News review unavailable. {error}</p>;
  if (!value) return <p>Loading news review…</p>;
  const { health, provider } = value;
  const visible = value.stories.filter(s => filter === 'ALL' || s.state === filter);
  return <section className="card editorial" aria-label="News review">
    <h2>News review</h2>
    <p>Verify the linked source, date and practice question before approving. Scheduled publication uses your local time.
      Withdrawal removes the update and related alerts.</p>
    <EditorialAnalytics queue={value} />
    <h3>Source health</h3>
    <p><strong>NewsAPI · {provider.status}</strong>{provider.scanned &&
      <> · {date(provider.scanned)} · {provider.received} received · {provider.imported} added · {provider.skipped} invalid</>}</p>
    <p aria-live="polite">{feedback}</p>
    <p><strong>{health.status}</strong> · {health.scanned && date(health.scanned)} · {health.imported} added</p>
    <div className="pager">
      <button disabled={busy} onClick={() => void send('scan')}>Scan inbox</button>
      <label>Editorial state<select value={filter} onChange={e => select(e.target.value)}>
        {['ALL', 'PENDING', 'SCHEDULED', 'LIVE', 'DECLINED', 'WITHDRAWN'].map(state =>
          <option value={state} key={state}>{state} ({state === 'ALL' ? value.stories.length :
            value.stories.filter(s => s.state === state).length})</option>)}
      </select></label>
    </div>
    {!visible.length && <p>No reports in this view.</p>}
    {value.stories.map(s => <article key={s.id} hidden={filter !== 'ALL' && filter !== s.state}>
      <strong>{s.breaking && 'Breaking · '}{s.state}{s.publishAt && ' · ' + date(s.publishAt)}{s.reviewer && ' · ' + s.reviewer}</strong>
      <h3>{s.headline}</h3>
      <p>{s.summary}</p>
      <p><a href={s.url} target="_blank" rel="noreferrer">{s.publisher} · {s.sourceDate} ↗</a></p>
      <p>{s.origin} · {s.matchReason}</p>
      <p>Suggested question · {s.suggestedEvent ? stories.get(s.suggestedEvent)?.title ?? s.suggestedEvent : 'Needs assignment'}</p>
      {s.eventId && s.eventId !== s.suggestedEvent && <p>Assigned to {stories.get(s.eventId)?.title ?? s.eventId}</p>}
      {s.insight && <p>{s.insight}</p>}
      {s.state === 'PENDING' && <form onSubmit={e => {
        e.preventDefault();
        const form = new FormData(e.currentTarget);
        const time = String(form.get('time'));
        const insight = String(form.get('insight')).trim();
        if (!insight) return show('Enter an editorial note.');
        void send(s.id, { action: 'APPROVE', insight, eventId: String(form.get('eventId')),
          breaking: form.has('breaking'), publishAt: time ? new Date(time).toISOString() : null });
      }}>
        <label>Practice question<select name="eventId" required defaultValue={s.eventId ?? ''}>
          <option value="">Choose a question</option>
          {Array.from(stories, ([id, q]) => <option key={id} value={id}>{q.title}</option>)}
        </select></label>
        <label>Why it matters<textarea name="insight" required maxLength={600} rows={2} /></label>
        <label>Publish at (local time, blank for now)<input name="time" type="datetime-local" step="1" /></label>
        <label className="editorial-urgent"><input type="checkbox" name="breaking"
          disabled={Date.parse(value.now) >= Date.parse(s.sourceTime) + 86400000} />
          Mark as breaking for up to one hour within 24 hours of the source time</label>
        <div className="pager">
          <button disabled={busy} className="primary">Approve publication</button>
          <button disabled={busy} type="button" onClick={() => void send(s.id, { action: 'DECLINE' })}>Decline report</button>
        </div>
      </form>}
      {(s.state === 'LIVE' || s.state === 'SCHEDULED') &&
        <button disabled={busy} onClick={() => void send(s.id, { action: 'WITHDRAW' })}>Withdraw report</button>}
    </article>)}
  </section>;
}
