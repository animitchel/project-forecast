import { DailyBrief } from './DailyBrief';
import { useEffect, useState } from 'react';
import { date } from './read';
import type { Story } from './NigeriaStories';

const publishers = new Map([
  ['CAF', 'www.cafonline.com'], ['INEC', 'www.inecnigeria.org'], ['CBN', 'www.cbn.gov.ng'],
  ['Recording Academy', 'www.grammy.com'], ['Nigerian Exchange', 'doclib.ngxgroup.com'],
]);
type Report = {
  date: string; publisher: string; url: string; checked?: boolean; events: string[];
  headline: string; summary: string; insight: string;
};
export type Bulletin = {
  id: string; eventId: string; publisher: string; url: string; sourceDate: string;
  headline: string; summary: string; insight: string; publishAt: string; unread: boolean; breaking: boolean;
};
export type NewsFeed = { following: string[]; updates: Bulletin[] };
export type Published = Report & Partial<Bulletin>;
export type BriefQuestion = Story & { id: string; cutoff: string };

function parse(feed: Report[]) {
  for (const r of feed) {
    const url = new URL(r.url);
    if (url.protocol !== 'https:' || url.host !== publishers.get(r.publisher) || url.username || url.password
        || !/^\d{4}-\d\d-\d\d$/.test(r.date) || new Date(r.date).toISOString().slice(0, 10) !== r.date
        || !Array.isArray(r.events) || !r.events.length || !r.events.every(id => typeof id === 'string')
        || ![r.headline, r.summary, r.insight].every(text => typeof text === 'string' && text.trim()))
      throw new Error('Invalid report');
  }
  return feed.sort((a, b) => Number(!!a.checked) - Number(!!b.checked) || b.date.localeCompare(a.date));
}

export function PracticeNews({ brief, topics, setTopics, manage, entries, query, category, now, open, feed, busy, save }: {
  brief: boolean; topics: string[]; setTopics(value: string[]): void; manage(): void;
  feed?: NewsFeed; busy: boolean; save(path: string, value: boolean): Promise<void>;
  entries: BriefQuestion[]; query: string; category: string; now: number; open(title: string): void;
}) {
  const [reports, setReports] = useState<Report[]>();
  const [failed, fail] = useState(false);
  const [revision, retry] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    fetch('/practice-news.json', { signal: controller.signal, cache: 'no-store', redirect: 'error' })
      .then(response => {
        if (!response.ok) throw new Error();
        return response.json();
      }).then(parse).then(data => {
        if (!controller.signal.aborted) setReports(data);
      }).catch(() => { if (!controller.signal.aborted) fail(true); });
    return () => controller.abort();
  }, [revision]);
  const failure = failed && <p role="alert">News unavailable. <button onClick={() => {
    fail(false); retry(n => n + 1);
  }}>Retry news</button></p>;
  const [unread, onlyUnread] = useState(false);
  const alerts = feed?.updates.filter(item => item.unread).length ?? 0;
  const incoming = (feed?.updates ?? []).map(item => ({
    ...item, date: item.sourceDate, events: [item.eventId],
  }));
  incoming.sort((a, b) => Number(b.breaking) - Number(a.breaking));
  const urls = new Set(incoming.map(item => item.url));
  const merged: (Report & Partial<Bulletin>)[] = [...incoming, ...(reports ?? []).filter(r => !urls.has(r.url))];
  if (brief) return <>
    {failure}
    {!failed && !reports ? <p role="status">Preparing daily brief…</p> :
      <DailyBrief reports={merged} entries={entries} feed={feed} topics={topics} setTopics={setTopics}
        open={open} now={now} manage={manage} />}
  </>;
  const items = merged.flatMap(r => {
    if (unread && !r.unread) return [];
    const questions = entries.filter(q => r.events.includes(q.id) && (!category || category === q.category));
    const words = [r.publisher, r.headline, r.summary, r.insight, ...questions.map(q => q.title + ' ' + q.topic)];
    if (!questions.length || r.date > new Date(now).toISOString().slice(0, 10)
        || !words.join(' ').toLowerCase().includes(query.trim().toLowerCase())) return [];
    return <article key={r.url} className="card ng-report">
      <div className="ng-meta"><span>{questions[0]!.category}</span>
        <time dateTime={r.date}>{r.checked ? 'Calendar checked ' : ''}{new Date(r.date).toLocaleDateString('en-GB',
          { dateStyle: 'medium', timeZone: 'UTC' })}</time></div>
      {r.breaking && <strong className="news-breaking">Breaking</strong>}
      {r.publishAt && <strong>{r.unread && 'Unread · '}Update · {date(r.publishAt)}</strong>}
      <h2>{r.headline}</h2>
      <p>{r.summary}</p>
      <a href={r.url} target="_blank" rel="noreferrer">Read {r.publisher} source ↗</a>
      <aside><strong>Why it matters</strong><p>{r.insight}</p></aside>
      {r.unread && <button disabled={busy} onClick={() => void save('news/read/' + r.id, true)}>Mark as read</button>}
      {questions.map(q => Date.parse(q.cutoff) > now ?
        <button key={q.id} onClick={() => open(q.title)}>{q.title} →</button> :
        <p className="muted" key={q.id}>Closed · {q.title}</p>)}
    </article>;
  });
  return <>
    {feed && <section className="card" aria-label="News alerts">
      <div className="ng-actions">
        <h2>News alerts</h2>
        <button aria-pressed={unread} onClick={() => onlyUnread(!unread)}>Unread only ({alerts})</button>
      </div>
      <details>
        <summary>Manage followed questions ({feed.following.length})</summary>
        <p>Follow a question to get in-app alerts for future updates. These choices are private.</p>
        {entries.map(q => {
          const on = feed.following.includes(q.id);
          return <label className="news-follow" key={q.id}>
            <input type="checkbox" checked={on} disabled={busy}
              onChange={() => void save('news/follow/' + q.id, !on)} />{q.title}
          </label>;
        })}
      </details>
    </section>}
    {failure}
    {!failed && !reports && <p role="status">Loading reports…</p>}
    {items.length ? <div className="ng-news">{items}</div> : reports && <p>No reports match these filters.</p>}
  </>;
}
