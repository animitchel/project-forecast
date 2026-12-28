import { useMemo, useState } from 'react';
import { categories } from './read';
import { keySentence, lagosDay } from './intelligence';
import type { BriefQuestion, NewsFeed, Published } from './PracticeNews';

const editionDate = new Intl.DateTimeFormat('en-GB', { dateStyle: 'full', timeZone: 'Africa/Lagos' });
const cutoff = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'Africa/Lagos' });

export function buildBrief(reports: Published[], questions: BriefQuestion[], follows: string[], topics: string[], now: number) {
  const today = lagosDay(now);
  const groups = new Map<string, { questions: BriefQuestion[]; reports: Published[] }>();
  for (const question of questions) {
    const group = groups.get(question.topic) ?? { questions: [], reports: [] };
    group.questions.push(question);
    groups.set(question.topic, group);
  }
  for (const report of reports) {
    if (report.date > new Date(now).toISOString().slice(0, 10) || (report.publishAt && Date.parse(report.publishAt) > now)) continue;
    for (const group of groups.values()) {
      if (group.questions.some(q => report.events.includes(q.id)) && !group.reports.some(r => r.url === report.url))
        group.reports.push(report);
    }
  }
  const time = (r: Published) => Date.parse(r.publishAt ?? r.date);
  const isNew = (r: Published) => !r.checked && lagosDay(time(r)) === today;
  return Array.from(groups, ([topic, group]) => {
    const followed = group.questions.some(q => follows.includes(q.id));
    const interest = group.questions.some(q => topics.includes(q.category.toUpperCase()));
    const open = group.questions.filter(q => Date.parse(q.cutoff) > now)
      .sort((a, b) => Number(follows.includes(b.id)) - Number(follows.includes(a.id))
        || Date.parse(a.cutoff) - Date.parse(b.cutoff));
    const coverage = group.reports.sort((a, b) => Number(!!b.breaking) - Number(!!a.breaking)
      || Number(!!a.checked) - Number(!!b.checked) || time(b) - time(a));
    const lead = coverage[0];
    const fresh = coverage.some(isNew);
    const relevance = followed ? 2 : interest ? 1 : 0;
    return { topic, open, coverage, fresh, relevance, breaking: !!lead?.breaking,
      recent: lead ? time(lead) : 0, followed, interest };
  }).filter(g => g.coverage.length && (g.open.length || g.followed || g.fresh || g.breaking))
    .sort((a, b) => Number(b.breaking) - Number(a.breaking) || b.relevance - a.relevance
      || Number(b.fresh) - Number(a.fresh) || b.recent - a.recent || a.topic.localeCompare(b.topic));
}

export function DailyBrief({ reports, entries, feed, topics, setTopics, now, open, manage }: {
  reports: Published[]; entries: BriefQuestion[]; feed?: NewsFeed; topics: string[]; setTopics(value: string[]): void;
  now: number; open(title: string): void; manage(): void;
}) {
  const [expanded, expand] = useState(false);
  const groups = buildBrief(reports, entries, feed?.following ?? [], topics, now);
  const fresh = groups.filter(g => g.fresh).length;
  const deadlines = entries.filter(q => Date.parse(q.cutoff) > now && lagosDay(Date.parse(q.cutoff)) === lagosDay(now))
    .sort((a, b) => Date.parse(a.cutoff) - Date.parse(b.cutoff));
  return <section className="brief" aria-label="Daily brief">
    <header>
      <span>{editionDate.format(now)} · Lagos</span>
      <h2>Your daily brief</h2>
      <p>{fresh ? fresh + (fresh === 1 ? ' topic with updates today' : ' topics with updates today') :
        'No new reports today in the available feed.'} · {deadlines.length} {deadlines.length === 1 ? 'question' : 'questions'} closing today</p>
      {deadlines.map(q => <button key={q.id} onClick={() => open(q.title)}>{q.title} · {cutoff.format(Date.parse(q.cutoff))} WAT</button>)}
    </header>
    <section className="card">
      <h3>Choose your topics</h3>
      <p>Followed questions come first after breaking news. Topic choices also apply to Explore and reset on reload.</p>
      <div className="ng-actions">
        {categories.map(name => {
          const id = name.toUpperCase();
          const active = topics.includes(id);
          return <button key={id} aria-pressed={active} onClick={() => setTopics(active ?
            topics.filter(t => t !== id) : [...topics, id])}>{name}</button>;
        })}
        <button onClick={manage}>Manage news follows</button>
      </div>
    </section>
    {!groups.length && <p>No matching coverage yet. Check News for archived reports.</p>}
    {groups.slice(0, expanded ? groups.length : 4).map(group => <article className="card" key={group.topic}>
      <div className="ng-meta"><span>{group.followed ? 'Following' : group.interest ? 'Your topic' : 'In the feed'}</span>
        {group.breaking ? <strong className="news-breaking">Breaking</strong> : group.fresh ? 'Updated today' : 'Background'}</div>
      <h3>{group.topic}</h3>
      {group.coverage.length > 2 && <small>Showing the latest two highlights from {group.coverage.length} reports</small>}
      {group.coverage.slice(0, 2).map(r => <Highlight key={r.url} report={r} topic={group.topic} />)}
      {group.open.length ? <div className="brief-links">
        <strong>{group.open.length > 1 ? 'Related questions' : 'Open question'}</strong>
        {group.open.map(q => <button key={q.id} onClick={() => open(q.title)}>
          {q.title}<small>Closes {cutoff.format(Date.parse(q.cutoff))} WAT</small>
        </button>)}
      </div> : <p>Closed to new picks.</p>}
    </article>)}
    {groups.length > 4 && <button aria-expanded={expanded} onClick={() => expand(!expanded)}>
      {expanded ? 'Show top four topics' : 'Show all ' + groups.length + ' topics'}
    </button>}
    <p className="muted">Highlights select complete sentences from reviewed reports. Open each report for context.</p>
  </section>;
}

function Highlight({ report, topic }: { report: Published; topic: string }) {
  const sentence = useMemo(() => keySentence(report.summary, topic + ' ' + report.headline),
    [report.summary, report.headline, topic]);
  return <div className="brief-note">
    <p>{sentence}</p>
    <a href={report.url} target="_blank" rel="noreferrer">{report.publisher} · {report.checked && 'checked '}{report.date} ↗</a>
    <details><summary>Report and context</summary>
      <strong>{report.headline}</strong><p>{report.summary}</p>
      <p><b>Why it matters</b> · {report.insight}</p>
    </details>
  </div>;
}
