import { useEffect, useMemo, useRef, useState } from 'react';
import { errorMessage, post } from './api';
import { Icon } from './Icon';
import { categories, useRead } from './read';
import { stories, type Story } from './NigeriaStories';
import { Achievements, BadgeNotice, collection } from './Achievements';
import { Profiles, SocialDialog, type SocialPanel } from './PracticeSocial';
import { PracticeNews, type Bulletin, type NewsFeed } from './PracticeNews';
import { lagosDay } from './intelligence';
import './nigeria.css';

type Entry = {
  id: string; publishedAt: string; cutoff: string; answer: boolean | null; pickedAt: string | null;
  outcome: boolean | null; sourceUrl: string | null;
  total: number; recent: number; prior: number; following: number;
};
type Score = { name: string; rank: number; points: number; outOf: number };
type Board = {
  performance: { current: number; best: number; listed: boolean; accuracy: Score[]; streaks: Score[] };
  now: string; visible: boolean; people: { name: string; followed: boolean }[]; events: Entry[];
};
type Card = Entry & Story;
const day = 86400000;
const stamp = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'Africa/Lagos' });
const views = {
  Explore: 'Real events. Practice picks. No stakes or prizes.',
  'Daily brief': 'Personalised coverage from reviewed sources · Practice only',
  News: 'Reviewed updates and curated reports. Commentary is separate from reviewed results.',
  Profiles: 'Meet participants in this local simulation.',
  Performance: 'All-time practice picks · Local simulation only · No prizes',
  'Trending in Nigeria': 'Most picks in this local simulation over the past 24 hours.',
  'Closing soon': 'Open questions in order of cutoff. All times are West Africa Time.',
  'Biggest movers': 'Change in local pick counts over the last 24 hours compared with the previous 24.',
  'New markets': 'Practice questions added in the past seven days, newest first.',
  Following: 'Popular with people you follow · Ranked by how many have made a pick.',
  'Daily challenge': 'Make up to three picks today to complete the challenge. Resets at midnight in Lagos. No prizes.',
  'My picks': 'Your saved predictions, including closed questions. Answers are final.',
};
type View = keyof typeof views;
const delta = (m: Entry) => m.recent - m.prior;
const cutoff = (m: Entry) => Date.parse(m.cutoff);
function rank(view: View, entries: Card[], now: number) {
  if (view === 'My picks') return entries.filter(m => m.pickedAt)
    .sort((a, b) => Date.parse(b.pickedAt!) - Date.parse(a.pickedAt!));
  const open = entries.filter(m => cutoff(m) > now);
  switch (view) {
    case 'Trending in Nigeria': return open.filter(m => m.recent).sort((a, b) => b.recent - a.recent);
    case 'Biggest movers': return open.filter(m => delta(m)).sort((a, b) => Math.abs(delta(b)) - Math.abs(delta(a)));
    case 'Closing soon': return open.sort((a, b) => cutoff(a) - cutoff(b));
    case 'New markets': return open.filter(m => now - Date.parse(m.publishedAt) < 7 * day)
      .sort((a, b) => Date.parse(b.publishedAt) - Date.parse(a.publishedAt));
    case 'Following': return open.filter(m => m.following).sort((a, b) => b.following - a.following);
    case 'Daily challenge': return open.filter(m => m.answer === null || lagosDay(Date.parse(m.pickedAt!)) === lagosDay(now));
    default: return open;
  }
}

function remaining(ms: number) {
  if (ms <= 0) return 'Closed';
  const seconds = Math.ceil(ms / 1000);
  const days = seconds >= 86400 ? Math.floor(seconds / 86400) + 'd ' : '';
  if (seconds >= 7 * 86400) return days + Math.floor(seconds / 3600 % 24) + 'h left';
  return days + [Math.floor(seconds / 3600 % 24), Math.floor(seconds / 60 % 60), seconds % 60]
    .map(value => String(value).padStart(2, '0')).join(':') + ' left';
}

function Question({ item, now, view, busy, save, open, latest }: {
  latest?: Bulletin;
  open(panel: SocialPanel): void;
  item: Card; now: number; view: View; busy: boolean; save(path: string, value: boolean): Promise<void>;
}) {
  const [choice, choose] = useState<boolean>();
  const left = cutoff(item) - now;
  const change = delta(item);
  const signal = view === 'Biggest movers' ? (change > 0 ? '+' : '') + change + ' vs prior 24h'
    : view === 'Following' ? item.following + ' from your circle'
    : view === 'New markets' ? 'Added ' + stamp.format(Date.parse(item.publishedAt)).split(',')[0]
    : view === 'Trending in Nigeria' ? item.recent + ' in 24h'
    : item.total ? item.total + (item.total === 1 ? ' pick' : ' picks') : 'No picks yet';
  return <article className="ng-story" aria-labelledby={'ng-' + item.id}>
    <div className="ng-photo"><img src={'/images/' + item.image + '.webp'} alt="" />
      <span>{item.topic}</span>
    </div>
    <div className="ng-body">
      <div className="ng-meta"><span>{item.category}</span><span>{signal}</span></div>
      <h2 id={'ng-' + item.id}>{item.title}</h2>
      <p>{item.context}</p>
      <a className="ng-source" href={item.url} target="_blank" rel="noreferrer">{item.source} ↗</a>
      {latest && <details className="ng-latest">
        <summary>{latest.breaking ? 'Breaking' : latest.unread ? 'New update' : 'Latest update'} · {latest.headline}</summary>
        <p>{latest.summary}</p><p>{latest.insight}</p>
        <a href={latest.url} target="_blank" rel="noreferrer">{latest.publisher} · {latest.sourceDate} ↗</a>
      </details>}
      <div className="ng-cutoff"><time dateTime={item.cutoff}>Cutoff {stamp.format(cutoff(item))} WAT</time>
        <b className={left > 0 && left < 7 * day ? 'ng-soon' : ''}>{remaining(left)}</b></div>
      {item.answer !== null ? <div className="ng-saved">✓ You picked {item.answer ? 'Yes' : 'No'}
        {item.id === 'falcons-27' ? ' · Withdrawn' : item.outcome === null ? ' · Pending' : <> · {item.answer === item.outcome ? 'Correct' : 'Incorrect'}
          <br /><a href={item.sourceUrl!} target="_blank" rel="noreferrer">Result · {item.outcome ? 'Yes' : 'No'} ↗</a></>}
      </div> :
        left > 0 && <div className="ng-choices" role="group" aria-label={item.title}>
          {choice === undefined ? <>
            <button disabled={busy} onClick={() => choose(true)}>Yes</button>
            <button disabled={busy} onClick={() => choose(false)}>No</button>
          </> : <>
            <small>Final answer · Practice only</small>
            <button className="primary" disabled={busy} onClick={() => void save('pick/' + item.id, choice)}>
              Confirm {choice ? 'Yes' : 'No'}</button>
            <button disabled={busy} onClick={() => choose(undefined)}>Cancel</button>
          </>}
        </div>}
      <div className="ng-actions">
        <button onClick={() => open({ item, share: false })}>Discuss</button>
        {item.answer !== null && <button onClick={() => open({ item, share: true })}>Share card</button>}
      </div>
    </div>
  </article>;
}

const days = (n: number) => n + (n === 1 ? ' day' : ' days');
const rate = (correct: number, total: number) => total ? Math.round(correct * 1000 / total) / 10 + '%' : '—';

function personalStats(board: Board) {
  const picks = board.events.filter(e => e.answer !== null);
  const pending = picks.filter(e => e.outcome === null && e.id !== 'falcons-27').length;
  const scored = picks.filter(e => e.outcome !== null);
  const correct = scored.filter(e => e.answer === e.outcome).length;
  return { picks, pending, scored, correct, awards: collection({ picks: picks.length, correct, best: board.performance.best }) };
}

function Performance({ board, stats, busy, toggle, history }: {
  stats: ReturnType<typeof personalStats>;
  board: Board; busy: boolean; toggle(): void; history(): void;
}) {
  const { current, best, listed, accuracy, streaks } = board.performance;
  const { picks, scored, correct, awards } = stats;
  return <>
    <section className="card ng-stats">
      <h2>Your performance</h2>
      <dl>
        <div><dt>Current streak</dt><dd>{days(current)}</dd></div>
        <div><dt>Best streak</dt><dd>{days(best)}</dd></div>
        <div><dt>Accuracy</dt><dd>{rate(correct, scored.length)}</dd></div>
        <div><dt>Correct</dt><dd>{correct} / {scored.length}</dd></div>
        <div><dt>Pending</dt><dd>{stats.pending}</dd></div>
      </dl>
      <p>One pick a day keeps your streak going. Missing a full Lagos day resets it.
        Only reviewed results count towards accuracy.</p>
      <button onClick={history}>Review my picks ({picks.length})</button>
    </section>
    <Achievements {...awards} />
    <section className="card ng-stats">
      <h2>Leaderboards</h2>
      <p>Joining shares your username, current streak and accuracy counts with local traders.
        Score changes may reveal individual answers. You can leave both lists at any time.</p>
      <button disabled={busy} onClick={toggle}>{listed ? 'Leave leaderboards' : 'Join leaderboards'}</button>
      <div className="ng-ranks">
        {(['Accuracy', 'Current streak'] as const).map(label => {
          const byRate = label === 'Accuracy';
          const rows = byRate ? accuracy : streaks;
          return <div key={label}>
            <h3>{label}</h3>
            <p>{byRate ? 'At least 3 reviewed picks' : 'Picked today or yesterday'}</p>
            {rows.length ? <ol>{rows.map(row => <li key={row.name}>
              <strong>#{row.rank}</strong><span>{row.name}</span>
              <b>{byRate ? rate(row.points, row.outOf) + ' · ' + row.points + '/' + row.outOf : days(row.points)}</b>
            </li>)}</ol> : <p>No qualifying traders yet.</p>}
          </div>;
        })}
      </div>
    </section>
  </>;
}

export default function Nigeria({ topics, setTopics, feed, initialNews, refreshNews, failed }: {
  topics: string[]; setTopics(topics: string[]): void;
  feed?: NewsFeed; initialNews: boolean; refreshNews(): void; failed: boolean;
}) {
  const [revision, reload] = useState(0);
  const { value, error } = useRead<Board>('/discovery', revision);
  const stats = useMemo(() => value && personalStats(value), [value]);
  const [panel, open] = useState<SocialPanel>();
  const [view, select] = useState<View>(initialNews ? 'News' : 'Explore');
  const [category, filter] = useState('');
  const [query, search] = useState('');
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState('');
  const [notice, setNotice] = useState('');
  const [clock, tick] = useState({ server: '', elapsed: 0 });
  const writing = useRef(false);
  const tabs = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!value) return;
    const start = performance.now();
    const timer = window.setInterval(() => tick({ server: value.now, elapsed: performance.now() - start }), 1000);
    return () => clearInterval(timer);
  }, [value]);
  async function save(path: string, answer: boolean) {
    if (writing.current) return;
    writing.current = true;
    setBusy(true);
    setFailure('');
    setNotice('');
    try {
      const read = path.startsWith('news/read/');
      await post('/discovery/' + path, read ? undefined : { value: answer });
      if (path.startsWith('news/')) refreshNews();
      if (read) { setNotice('Marked as read.'); return; }
      setNotice(path.startsWith('pick/') ? 'Saved your ' + (answer ? 'Yes' : 'No') + ' pick.' : 'Preferences saved.');
    } catch (e) {
      setFailure(errorMessage(e));
    } finally {
      reload(r => r + 1);
      writing.current = false;
      setBusy(false);
    }
  }
  if (error) return <p role="alert">Nigeria is unavailable. {error} Retrying…</p>;
  if (!value || !stats) return <p role="status">Loading Nigeria…</p>;
  const now = Date.parse(value.now) + (clock.server === value.now ? clock.elapsed : 0);
  const entries = Array.from(stories).flatMap(([id, story]) => {
    const entry = value.events.find(m => m.id === id);
    return entry ? [{ ...story, ...entry }] : [];
  });
  const today = entries.filter(m => m.pickedAt && lagosDay(Date.parse(m.pickedAt)) === lagosDay(now)).length;
  const goal = Math.min(3, today + entries.filter(m => m.answer === null && cutoff(m) > now).length);
  const reset = (lagosDay(now) + 1) * day - 3600000;
  const shown = rank(view, entries, now).filter(item => (!category || item.category === category)
    && (item.title + ' ' + item.topic + ' ' + item.context).toLowerCase().includes(query.trim().toLowerCase()));
  function switchTo(next: View) {
    if (next === 'Explore' && tabs.current) tabs.current.scrollLeft = 0;
    select(next);
    filter('');
    search('');
    setNotice('');
    setFailure('');
  }
  return <section className="ng" aria-label="Nigeria discovery">
    <div className="ng-toolbar">
      <a href="#markets"><Icon name="Back" /> Exchange</a>
      {view !== 'Performance' && view !== 'Profiles' && view !== 'Daily brief' && <><label><Icon name="Search" /><input type="search" placeholder="Search Nigeria" aria-label="Search Nigeria"
        value={query} onChange={e => search(e.target.value)} /></label>
      <select aria-label="Filter by topic" value={category} onChange={e => filter(e.target.value)}>
        <option value="">All topics</option>
        {categories.map(c => <option key={c}>{c}</option>)}
      </select></>}
      <button className="ng-goal" aria-pressed={view === 'Daily challenge'} onClick={() => switchTo('Daily challenge')}>
        <Icon name="Cup" /> Daily challenge
        <strong key={today}>{!goal ? 'All picked' : today >= goal ? 'Complete' : today + ' / ' + goal}</strong>
      </button>
    </div>
    <div className="ng-views" ref={tabs} role="group" aria-label="Browse questions">
      {(Object.keys(views) as View[]).filter(v => v !== 'Daily challenge').map(v =>
        <button key={v} aria-pressed={view === v} onClick={e => {
          switchTo(v);
          e.currentTarget.scrollIntoView({ block: 'nearest', inline: 'nearest' });
        }}>{v}</button>)}
    </div>
    {view === 'Daily challenge' ? <section className="ng-progress">
      <div>
        <h2>{!goal ? 'You’re all caught up' : today >= goal ? 'Challenge complete' :
          today === 0 ? 'What’s your first call today?' : goal - today === 1 ? 'One more pick to go' : 'Keep going'}</h2>
        <b>Current streak · {days(value.performance.current)}</b>
        <p>{!goal ? 'Check back when new questions open.' : views[view]}</p>
      </div>
      {goal > 0 && <div>
        <strong>{Math.min(goal, today)} of {goal} · {remaining(Math.min(day - 1000, reset - now))}</strong>
        <div className="ng-steps" aria-hidden="true">{Array.from({ length: goal }, (_, i) =>
          <span key={i} data-done={i < today} />)}</div>
      </div>}
    </section> : <p className="ng-hint">{views[view]}</p>}
    {view === 'Following' && <section className="ng-people card">
      <h2>Your circle</h2>
      <p>Joining lists your username for local traders. Followers can see which questions you’ve answered, including earlier picks.
        Your Yes or No stays private. Leaving removes your followers.</p>
      <button disabled={busy} aria-pressed={value.visible} onClick={() => void save('visibility', !value.visible)}>
        {value.visible ? 'Leave the circle' : 'Join the circle'}</button>
      {!value.people.length && <p>No other traders have joined yet.</p>}
      {value.people.map(person => <div key={person.name}><strong>{person.name}</strong>
        <button disabled={busy} aria-pressed={person.followed} onClick={() =>
          void save('follow/' + encodeURIComponent(person.name), !person.followed)}>
          {person.followed ? 'Unfollow' : 'Follow'}</button></div>)}
    </section>}
    {failed && <p role="alert">Scheduled updates and alerts unavailable. Retrying…</p>}
    {view !== 'News' && feed?.updates.some(u => u.unread) && <button className="ng-news-alert"
      onClick={() => switchTo('News')}>Unread news alerts ({feed.updates.filter(u => u.unread).length})</button>}
    {failure && <p role="alert" className="error">{failure}</p>}
    <div className="ng-notice" role="status">{notice}</div>
    <BadgeNotice {...stats.awards} />
    {panel && <SocialDialog panel={panel} close={() => open(undefined)} />}
    {view === 'News' || view === 'Daily brief' ? <PracticeNews key={view} brief={view === 'Daily brief'}
      topics={topics} setTopics={setTopics} manage={() => switchTo('News')} feed={feed} save={save} busy={busy} entries={entries} now={now} category={category} query={query}
      open={title => { switchTo('Explore'); search(title); tabs.current?.scrollIntoView({ block: 'center' }); }} />
      : view === 'Profiles' ? <Profiles /> : view === 'Performance' ? <Performance board={value} stats={stats} busy={busy}
      toggle={() => void save('ranking', !value.performance.listed)} history={() => switchTo('My picks')} />
      : shown.length ? <div className="ng-grid">
      {shown.map(item => <Question key={view + item.id} item={item} latest={feed?.updates.find(u => u.eventId === item.id && u.breaking) ?? feed?.updates.find(u => u.eventId === item.id)} open={open} view={view} now={now} busy={busy} save={save} />)}
    </div> : <div className="card ng-empty">
      <h2>{query || category ? 'No matches' : view === 'My picks' ? 'Your first pick starts here' :
        view === 'Biggest movers' ? 'No change in pick counts yet' : view === 'Following' ? 'No picks from your circle yet' :
        view === 'Trending in Nigeria' ? 'No local picks in the past 24 hours' : 'No questions available here right now'}</h2>
      <button onClick={() => switchTo('Explore')}>Explore all questions</button>
    </div>}
  </section>;
}
