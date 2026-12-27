import { useEffect, useRef, useState } from 'react';
import { errorMessage, post } from './api';
import { Icon } from './Icon';
import { categories, useRead } from './read';
import { stories, type Story } from './NigeriaStories';
import './nigeria.css';

type Entry = {
  id: string; publishedAt: string; cutoff: string; answer: boolean | null; pickedAt: string | null;
  total: number; recent: number; prior: number; following: number;
};
type Board = {
  now: string; visible: boolean; people: { name: string; followed: boolean }[]; events: Entry[];
};
type Card = Entry & Story;
const day = 86400000;
const lagosDay = (ms: number) => Math.floor((ms + 3600000) / day);
const stamp = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'Africa/Lagos' });
const views = {
  Explore: 'Real events. Practice picks. No stakes or prizes.',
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

function Question({ item, now, view, busy, save }: {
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
      <div className="ng-cutoff"><time dateTime={item.cutoff}>Cutoff {stamp.format(cutoff(item))} WAT</time>
        <b className={left > 0 && left < 7 * day ? 'ng-soon' : ''}>{remaining(left)}</b></div>
      {item.answer !== null ? <div className="ng-saved">✓ You picked {item.answer ? 'Yes' : 'No'}</div> :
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
    </div>
  </article>;
}

export default function Nigeria() {
  const [revision, reload] = useState(0);
  const { value, error } = useRead<Board>('/discovery', revision);
  const [view, select] = useState<View>('Explore');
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
      await post('/discovery/' + path, { value: answer });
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
  if (!value) return <p role="status">Loading Nigeria…</p>;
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
      <label><Icon name="Search" /><input type="search" placeholder="Search Nigeria" aria-label="Search Nigeria"
        value={query} onChange={e => search(e.target.value)} /></label>
      <select aria-label="Filter by topic" value={category} onChange={e => filter(e.target.value)}>
        <option value="">All topics</option>
        {categories.map(c => <option key={c}>{c}</option>)}
      </select>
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
    {failure && <p role="alert" className="error">{failure}</p>}
    <div className="ng-notice" role="status">{notice}</div>
    {shown.length ? <div className="ng-grid">
      {shown.map(item => <Question key={view + item.id} item={item} view={view} now={now} busy={busy} save={save} />)}
    </div> : <div className="card ng-empty">
      <h2>{query || category ? 'No matches' : view === 'My picks' ? 'Your first pick starts here' :
        view === 'Biggest movers' ? 'No change in pick counts yet' : view === 'Following' ? 'No picks from your circle yet' :
        view === 'Trending in Nigeria' ? 'No local picks in the past 24 hours' : 'No questions available here right now'}</h2>
      <button onClick={() => switchTo('Explore')}>Explore all questions</button>
    </div>}
  </section>;
}
