import { useEffect, useRef, useState } from 'react';
import { Icon } from './Icon';

const goals = [
  { name: 'First call', icon: 'Star', metric: 'picks', target: 1, label: 'Save your first pick' },
  { name: 'Returning player', icon: 'Pulse', metric: 'best', target: 2, label: 'Pick on 2 consecutive days' },
  { name: 'On target', icon: 'Target', metric: 'correct', target: 1, label: 'Get 1 reviewed pick right' },
  { name: 'Five calls', icon: 'Markets', metric: 'picks', target: 5, label: 'Save 5 picks' },
  { name: 'Hat trick', icon: 'Flame', metric: 'best', target: 3, label: 'Pick on 3 consecutive days' },
  { name: 'Sharp eye', icon: 'Cup', metric: 'correct', target: 3, label: 'Get 3 reviewed picks right' },
] as const;

const titles = [
  { count: 1, name: 'Rookie' },
  { count: 3, name: 'Scout' },
  { count: 5, name: 'Analyst' },
  { count: 6, name: 'All-star' },
];

export function collection(stats: { picks: number; correct: number; best: number }) {
  const badges = goals.map(goal => ({ ...goal, progress: Math.min(stats[goal.metric], goal.target) }));
  const earned = badges.filter(b => b.progress === b.target).map(b => b.name);
  const title = titles.filter(t => earned.length >= t.count).at(-1)?.name;
  const next = titles.find(t => earned.length < t.count);
  return { badges, earned, title, next };
}

type Collection = ReturnType<typeof collection>;

export function BadgeNotice({ earned, title }: Collection) {
  const previous = useRef({ earned, title });
  const [message, announce] = useState('');
  useEffect(() => {
    const added = earned.filter(name => !previous.current.earned.includes(name));
    const reward = title && title !== previous.current.title ? ' New title · ' + title : '';
    previous.current = { earned, title };
    if (added.length) announce('Badge earned · ' + added.join(', ') + '.' + reward);
  }, [earned, title]);
  useEffect(() => {
    if (!message) return;
    const timer = window.setTimeout(() => announce(''), 8000);
    return () => window.clearTimeout(timer);
  }, [message]);
  return <div role="status" className="ng-notice">{message}</div>;
}

export function Achievements({ badges, earned, title, next }: Collection) {
  return <section className="card ng-awards" aria-labelledby="achievements-title">
    <h2 id="achievements-title">Achievements</h2>
    <div className="ng-title">
      <div><small>Your title</small><strong>{title ?? 'No title yet'}</strong></div>
      <div><b>{earned.length} of {badges.length} badges</b>
        <span>{next ? next.name + ' unlocks at ' + next.count + (next.count === 1 ? ' badge' : ' badges')
          : 'Collection complete'}</span></div>
    </div>
    <p className="muted">Only you see these badges and titles. They have no credit value.</p>
    <ul>{badges.map(({ name, icon, label, progress, target }) =>
      <li key={name} data-earned={progress === target}>
        <div className="ng-medal"><Icon name={icon} /></div>
        <div><h3>{name}</h3><span>{label}</span></div>
        <b>{progress === target ? 'Earned' : 'Locked'} · {progress}/{target}</b>
        <div className="ng-meter" aria-hidden="true"><i style={{ width: progress / target * 100 + '%' }} /></div>
      </li>)}</ul>
  </section>;
}
