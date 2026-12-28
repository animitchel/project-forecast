import { useEffect, useRef, useState } from 'react';
import { errorMessage, post } from './api';
import { categories, useRead } from './read';
import { Icon } from './Icon';
import type { Story } from './NigeriaStories';

const symbols = ['Star', 'Cup', 'Target', 'Flame'] as const;
type Participant = {
  name: string; symbol: typeof symbols[number]; topic: string; listed: boolean; mine: boolean;
};

function useSocial<T>(path: string) {
  const [revision, refresh] = useState(0);
  const read = useRead<T>(path, revision);
  const [busy, setBusy] = useState(false);
  const [feedback, show] = useState('');
  async function save(data: unknown, message: string) {
    setBusy(true);
    show('');
    try {
      await post(path, data);
      show(message);
      return true;
    } catch (e) {
      show(errorMessage(e));
      return false;
    } finally {
      setBusy(false);
      refresh(n => n + 1);
    }
  }
  return { ...read, busy, feedback, save };
}

export function Profiles() {
  const { value, error, busy, feedback, save } = useSocial<Participant[]>('/discovery/profiles');
  const [draft, edit] = useState<Participant>();
  const mine = value?.find(p => p.mine);
  if (error) return <p role="alert">{error}</p>;
  if (!mine || !value) return <p role="status">Loading profiles…</p>;
  const profile = draft ?? mine;
  const others = value.filter(p => !p.mine);
  async function update(listed: boolean | null) {
    const { symbol, topic } = profile;
    const message = listed === null ? 'Profile saved.' : listed ? 'Profile listed.' : 'Profile hidden.';
    if (await save({ symbol, topic, listed }, message)) edit(undefined);
  }
  return <>
    <section className="card">
      <h2>My profile</h2>
      <p className="ng-identity"><Icon name={profile.symbol} /> {mine.name} · {mine.listed ? 'Listed' : 'Private'}</p>
      <div className="ng-fields">
        <label>Profile symbol<select disabled={busy} value={profile.symbol}
          onChange={e => edit({ ...profile, symbol: e.target.value as Participant['symbol'] })}>
          {symbols.map(s => <option key={s}>{s}</option>)}</select></label>
        <label>Favourite topic<select disabled={busy} value={profile.topic}
          onChange={e => edit({ ...profile, topic: e.target.value })}>
          {categories.map(s => <option key={s}>{s}</option>)}</select></label>
      </div>
      <p>Listing shares only your username, symbol and favourite topic with local traders.
        Circle and leaderboard settings are separate.</p>
      <div className="ng-actions">
        <button disabled={busy || !draft} onClick={() => void update(null)}>Save profile</button>
        <button disabled={busy} onClick={() => void update(!mine.listed)}>
          {mine.listed ? 'Hide profile' : 'List my profile'}</button>
      </div>
      <p role="status">{feedback}</p>
    </section>
    <section className="card">
      <h2>Participant directory</h2>
      {others.length ? others.map(p => <p className="ng-identity" key={p.name}>
        <Icon name={p.symbol} /><strong>{p.name}</strong> · {p.topic}</p>) : <p>No other profiles listed yet.</p>}
    </section>
  </>;
}

type Comment = { id: string; body: string; mine: boolean; state: string };

function Discussion({ id }: { id: string }) {
  const { value, error, busy, feedback, save } = useSocial<Comment[]>('/discovery/discussion/' + id);
  const [body, write] = useState('');
  const full = (value?.filter(c => c.mine).length ?? 0) >= 3;
  return <>
    <p>Staff see your username. Other traders see approved text only. Keep it civil and leave out personal details and links.</p>
    {error ? <p role="alert">{error}</p> : !value ? <p role="status">Loading discussion…</p> :
      value.length ? value.map(c => <div key={c.id} className="ng-comment">
        <strong>{c.mine ? 'You · ' + c.state.toLowerCase() : 'Participant'}</strong>
        <p>{c.body}</p>
      </div>) : <p>No comments yet.</p>}
    {full ? <p>You’ve used all three comments for this question.</p> :
      <form onSubmit={async e => {
        e.preventDefault();
        if (await save({ body }, 'Submitted for review. Repeat comments appear only once.')) write('');
      }}>
        <label>Comment<textarea maxLength={400} rows={3} required value={body} disabled={busy}
          onChange={e => write(e.target.value)} /></label>
        <p>{body.length}/400 · Up to three comments per question</p>
        <button className="primary" disabled={busy || !value || !!error || !body.trim()}>Submit for review</button>
      </form>}
    <p role="status">{feedback}</p>
  </>;
}

function PredictionCard({ title, topic, answer }: { title: string; topic: string; answer: boolean }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const pick = answer ? 'YES' : 'NO';
  useEffect(() => {
    const ctx = canvas.current!.getContext('2d')!;
    const gradient = ctx.createLinearGradient(0, 0, 1200, 720);
    gradient.addColorStop(0, '#062520');
    gradient.addColorStop(1, '#125649');
    ctx.fillStyle = gradient;
    ctx.fillRect(0, 0, 1200, 720);
    ctx.strokeStyle = '#ffffff24';
    ctx.lineWidth = 3;
    for (let r = 80; r <= 460; r += 36) {
      ctx.beginPath();
      ctx.arc(1170, 650, r, 0, Math.PI * 2);
      ctx.stroke();
    }
    ctx.fillStyle = '#deff72';
    ctx.font = 'bold 32px sans-serif';
    ctx.fillText('NIGERIA   /   ' + topic.toUpperCase(), 72, 95);
    ctx.fillStyle = 'white';
    ctx.font = 'bold 68px Georgia, serif';
    let line = '', y = 222;
    for (const word of title.split(' ')) {
      if (ctx.measureText(line + word).width > 1056) {
        ctx.fillText(line, 72, y);
        line = '';
        y += 82;
      }
      line += word + ' ';
    }
    ctx.fillText(line, 72, y);
    ctx.fillStyle = answer ? '#deff72' : '#ffb9a6';
    ctx.beginPath();
    ctx.roundRect(72, 488, 385, 98, 49);
    ctx.fill();
    ctx.fillStyle = '#062520';
    ctx.font = 'bold 38px sans-serif';
    ctx.fillText('MY PICK   /   ' + pick, 111, 550);
    ctx.fillStyle = '#ffffff';
    ctx.font = '30px sans-serif';
    ctx.fillText('Practice simulation   ·   No stakes or prizes', 72, 657);
  }, [title, topic, pick, answer]);
  return <>
    <canvas ref={canvas} width="1200" height="720" role="img" aria-label={title + ' My practice pick is ' + pick} />
    <p>This image reveals your answer. It leaves out your account details. Keep it within the internal simulation.</p>
    <button className="primary" onClick={() => {
      const link = document.createElement('a');
      link.download = 'practice-pick.png';
      link.href = canvas.current!.toDataURL('image/png');
      link.click();
    }}>Download PNG</button>
  </>;
}

export type SocialPanel = { item: Story & { id: string; answer: boolean | null }; share: boolean };

export function SocialDialog({ panel, close }: { panel: SocialPanel; close(): void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const node = dialog.current!;
    node.showModal();
    return () => node.close();
  }, []);
  const { item, share } = panel;
  return <dialog ref={dialog} className="ng-dialog" aria-labelledby="ng-dialog-title" onCancel={close}>
    <div className="ng-actions">
      <h2 id="ng-dialog-title">{share ? 'Prediction card' : 'Discussion'}</h2>
      <button onClick={close}>Close</button>
    </div>
    {share && item.answer !== null ? <PredictionCard title={item.title} topic={item.topic} answer={item.answer} />
      : <><h3>{item.title}</h3><Discussion id={item.id} /></>}
  </dialog>;
}
