import { useEffect, useRef, useState } from 'react';
import type { Market } from './api';

function difference(before: Market, after: Market) {
  if (before.status !== after.status) return after.status === 'CLOSED' ? 'Market closed' : 'Market opened';
  if (after.status !== 'OPEN') return;
  const changes: string[] = [];
  for (const side of ['yesAsk', 'noAsk'] as const) {
    const from = before[side], to = after[side];
    if (from === to) continue;
    const name = side === 'yesAsk' ? 'YES' : 'NO';
    changes.push(name + ' ask ' + (from === null ? 'listed at ' + to : to === null ? 'removed' : from + ' → ' + to));
  }
  const traded = after.volume - before.volume;
  if (traded > 0) changes.push(traded.toLocaleString('en') + (traded === 1 ? ' share traded' : ' shares traded'));
  return changes.join(' · ');
}

type Move = { text: string; observed: number };
export type Movements = ReadonlyMap<string, Move>;

export function useMovements(markets?: Market[]): Movements {
  const previous = useRef(new Map<string, Market>());
  const [moves, setMoves] = useState(new Map<string, Move>());
  useEffect(() => {
    const before = previous.current;
    const next = new Map(markets?.map(m => [m.id, m]));
    previous.current = next;
    const observed = Date.now();
    setMoves(old => {
      const updates = new Map<string, Move>();
      next.forEach((market, id) => {
        const prior = before.get(id);
        if (!prior) return;
        const text = difference(prior, market);
        const move = text ? { text, observed } : old.get(id);
        if (move) updates.set(id, move);
      });
      return updates;
    });
  }, [markets]);
  return moves;
}

export function Countdown({ cutoff }: { cutoff: string }) {
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    const remaining = Date.parse(cutoff) - now;
    if (remaining <= 0) return;
    const timer = window.setTimeout(() => setNow(Date.now()), remaining > 86400000 ? 60000 : 1000);
    return () => clearTimeout(timer);
  }, [cutoff, now]);
  const seconds = Math.ceil((Date.parse(cutoff) - now) / 1000);
  if (seconds > 7 * 86400) return null;
  if (seconds <= 0) return <span>Cutoff reached</span>;
  const value = seconds >= 86400 ? Math.floor(seconds / 86400) + 'd ' + Math.floor(seconds / 3600 % 24) + 'h'
    : [Math.floor(seconds / 3600), Math.floor(seconds / 60 % 60), seconds % 60].map(n => String(n).padStart(2, '0')).join(':');
  return <span className="countdown">Closes in {value}</span>;
}

export function Movement({ move }: { move?: Move }) {
  if (!move) return null;
  const timestamp = new Date(move.observed).toISOString();
  return <small className="movement" key={move.observed}>
    <time dateTime={timestamp}>{timestamp.slice(11, 19)} UTC</time>
    {' · '}{move.text}
  </small>;
}

export function CatchUp({ markets, watched, moves }: {
  markets: Market[]; watched: string[]; moves: Movements;
}) {
  const changed = markets.filter(m => watched.includes(m.id) && moves.has(m.id))
    .sort((a, b) => moves.get(b.id)!.observed - moves.get(a.id)!.observed);
  if (!changed.length) return null;
  return <section className="card catch-up">
    <h2>On your watchlist</h2>
    <p className="muted">Latest changes seen this session · Virtual credits</p>
    {changed.map(m => <a key={m.id} href={'#market/' + m.id}>
      {m.question}<Movement move={moves.get(m.id)} />
    </a>)}
  </section>;
}
