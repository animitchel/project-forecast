import { Editorial } from './Editorial';
import { stories } from './NigeriaStories';
import { StaffHeading, StaffQueue } from './StaffTools';
import { useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { errorMessage, post } from './api';
import { categories, date, useRead } from './read';

type Market = { id: string; category: string; question: string; closesAt: string; closed: boolean;
  state: 'DRAFT' | 'REVIEWED' | 'OPEN'; author: string; version: number; evidenceSource: string; ruleText: string;
  fallbackSource: string | null; evidenceDeadline: string | null };
type Review = { id: string; eventId: string; state: string; body: string; author: string; submittedAt: string };
type Audit = { marketId: string; state: Market['state']; actor: string; occurredAt: string };
type Board = { markets: Market[]; audit: Audit[] };
const labels = { DRAFT: 'Draft', REVIEWED: 'Reviewed', OPEN: 'Open' };

const scenarios = [
  ['ECONOMICS', 'Will the Lagoon index reach 125?', 'Lagoon bureau', 'the first published index is at least 125', 10],
  ['SPORTS', 'Will Palm United win the Coast Cup?', 'Coast Cup organiser', 'Palm United is named champion', 30],
  ['ENTERTAINMENT', 'Will Sunrise win best short film?', 'Sunrise festival', 'Sunrise is listed as best short film', 60],
  ['POLITICS', 'Will Cedar win the Island Assembly vote?', 'Island commission', 'Cedar is declared winner', 120],
] as const;

function loadScenario(form: HTMLFormElement, index: number) {
  const scenario = scenarios[index];
  if (!scenario) return;
  const [category, question, source, criterion, minutes] = scenario;
  const cutoff = Date.now() + minutes * 60_000;
  function local(time: number) {
    return new Date(time - new Date(time).getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
  }
  const fields = {
    category, question: '[Synthetic] ' + question, cutoff: local(cutoff), deadline: local(cutoff + 86_400_000),
    source: source + ' results bulletin', fallback: 'Fictional regional archive copy of the ' + source + ' bulletin',
    rules: 'Use the first official result after cutoff. YES if ' + criterion + '. Otherwise NO. '
      + 'Use the archive if the bulletin is unavailable. VOID if cancelled or neither source confirms a result by the evidence deadline.',
  };
  for (const [name, value] of Object.entries(fields)) {
    const control = form.elements.namedItem(name);
    if (control instanceof HTMLInputElement || control instanceof HTMLSelectElement || control instanceof HTMLTextAreaElement)
      control.value = value;
  }
}

export function StaffWorkspace({ canAuthor }: { canAuthor: boolean }) {
  const [revision, setRevision] = useState(0);
  const [feedback, setFeedback] = useState<{ text: string; bad: boolean }>();
  const [busy, setBusy] = useState(false);
  const inFlight = useRef(false);
  const reviews = useRead<Review[]>(canAuthor ? undefined : '/staff/discussions', revision);
  const board = useRead<Board>('/staff/markets', revision);

  async function mutate(path: string, message: string, body?: unknown) {
    if (inFlight.current) return false;
    inFlight.current = true;
    setBusy(true);
    setFeedback(undefined);
    try {
      await post(path, body);
      setFeedback({ text: message, bad: false });
      return true;
    } catch (e) {
      setFeedback({ text: errorMessage(e), bad: true });
      return false;
    } finally {
      setRevision(value => value + 1);
      inFlight.current = false;
      setBusy(false);
    }
  }

  async function createDraft(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    const cutoff = new Date(String(data.get('cutoff')));
    const deadline = new Date(String(data.get('deadline')));
    if (!Number.isFinite(cutoff.getTime()) || cutoff <= new Date()
        || !Number.isFinite(deadline.getTime()) || deadline <= cutoff) {
      setFeedback({ text: 'Choose a future cutoff and an evidence deadline after it.', bad: true });
      return;
    }
    if (await mutate('/staff/markets', 'Market draft created.', {
      question: data.get('question'),
      category: data.get('category'),
      closesAt: cutoff.toISOString(),
      evidenceSource: data.get('source'),
      ruleText: data.get('rules'),
      fallbackSource: data.get('fallback'),
      evidenceDeadline: deadline.toISOString(),
    })) form.reset();
  }

  return <section className="stack">
    <StaffHeading title="Staff markets" role={canAuthor ? 'Market author' : 'Market reviewer'}>
      {canAuthor ? 'Prepare fictional markets for independent review. Check the cutoff and evidence deadline.'
        : 'Check the rules and evidence sources. Review and opening are separate decisions.'}
    </StaffHeading>
    {feedback && <div className={feedback.bad ? 'notice error' : 'notice'} role={feedback.bad ? 'alert' : 'status'}>{feedback.text}</div>}
    {board.error && <p role="alert" className="error">{board.error}</p>}
    <div className={canAuthor ? 'publication-layout' : undefined}>
      {canAuthor && <form className="card draft-form" aria-label="Market draft" onSubmit={createDraft}>
        <h2>Create a fictional market</h2>
        <details>
          <summary>Start from a synthetic scenario</summary>
          <p>Replace the draft fields below. Check times before submitting for independent review.</p>
          <div className="pager">{scenarios.map(([category, , , , minutes], index) =>
            <button type="button" key={category} disabled={busy} onClick={e => loadScenario(e.currentTarget.form!, index)}>
              {category} · {minutes} min</button>)}</div>
        </details>
        <label>Binary question<input name="question" required maxLength={240} /></label>
        <div className="form-grid">
          <label>Category<select name="category">
            {categories.map(category => <option key={category} value={category.toUpperCase()}>{category}</option>)}
          </select></label>
          <label>Cutoff (your local time)<input name="cutoff" type="datetime-local" required /></label>
        </div>
        <label>Evidence source<input name="source" required maxLength={240} /></label>
        <label>Fallback evidence source<input name="fallback" required maxLength={240} /></label>
        <label>Evidence deadline (your local time)<input name="deadline" type="datetime-local" required /></label>
        <label>Market rules<textarea name="rules" rows={4} required maxLength={4000} /></label>
        <button className="primary" disabled={busy}>Create draft</button>
      </form>}
      <section className="staff-list" aria-label="Market queue">
        <h2>Market queue</h2>
        {!board.value && !board.error && <p>Loading market queue…</p>}
        {board.value && <StaffQueue empty="No staff-created markets yet." rows={board.value.markets.map(market => {
          const expired = new Date(market.closesAt).getTime() <= Date.now();
          const state = market.closed || (market.state === 'OPEN' && expired) ? 'Closed' : labels[market.state];
          const events = board.value?.audit.filter(entry => entry.marketId === market.id) ?? [];
          const canPublish = !canAuthor && !board.error && !market.closed && !expired && market.evidenceDeadline;
          return { id: market.id, question: market.question, stage: state, content: <article className="card publication">
            <div className="market-meta"><span>{market.category}</span><span className="tag">{state}</span></div>
            <h3>{market.question}</h3>
            <small className="market-id">{market.id}</small>
            {expired && !market.closed && market.state !== 'OPEN' && <p className="error">Cutoff passed. Publication unavailable.</p>}
            <p className="muted">Cutoff {date(market.closesAt)} · Created by {market.author}</p>
            <div className="staff-rule">
              <p><strong>Rule version {market.version}</strong></p>
              <p>{market.ruleText}</p>
              <p className="muted">Evidence source: {market.evidenceSource}</p>
              {market.evidenceDeadline && <p className="muted">Fallback: {market.fallbackSource} · Evidence deadline {date(market.evidenceDeadline)}</p>}
              {!market.evidenceDeadline && <p className="muted">Legacy market without resolution terms.</p>}
            </div>
            <ol className="audit" aria-label="Publication history">
              {events.map(entry => <li key={entry.state}>
                <strong>{labels[entry.state]}</strong> · {entry.actor} · {date(entry.occurredAt)}
              </li>)}
            </ol>
            {canPublish && market.state === 'DRAFT' && <button disabled={busy}
              onClick={() => void mutate(`/staff/markets/${market.id}/review`, 'Market reviewed.')}>Mark reviewed</button>}
            {canPublish && market.state === 'REVIEWED' && <button className="primary" disabled={busy}
              onClick={() => void mutate(`/staff/markets/${market.id}/open`, 'Market opened.')}>Open market</button>}
          </article> };
        })} />}
      </section>
    </div>
    {!canAuthor && <Editorial />}
    {!canAuthor && <section className="card" aria-label="Discussion review">
      <h2>Discussion review</h2>
      <p>Approve relevant, civil comments. Decline abuse, personal details, links and promotions.
        Remove published comments that violate these rules.</p>
      {reviews.error ? <p role="alert">{reviews.error}</p> : reviews.value?.length === 0 ?
        <p>No comments to review.</p> : reviews.value?.map(entry => <article key={entry.id}>
          <h3>{stories.get(entry.eventId)?.title ?? entry.eventId}</h3>
          <strong>{entry.author} · {entry.state.toLowerCase()} · {date(entry.submittedAt)}</strong>
          <p style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' }}>{entry.body}</p>
          <div className="pager">
            {(entry.state === 'PENDING' ? [['APPROVED', 'Approve'], ['DECLINED', 'Decline']] : [['REMOVED', 'Remove']])
              .map(([action, label]) => <button key={action} disabled={busy} onClick={() =>
                void mutate('/staff/discussions/' + entry.id, 'Discussion updated.', { action })}>{label} comment</button>)}
          </div>
        </article>)}
    </section>}
  </section>;
}
