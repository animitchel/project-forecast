import { useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { usePageTitle } from './read';
import './staff.css';

export function StaffHeading({ role, title, children }: { role: string; title: string; children: ReactNode }) {
  usePageTitle(title);
  return <header className="staff-heading">
    <div><span className="mode">Local simulation · {role}</span><h1>{title}</h1></div>
    <p>{children}</p>
  </header>;
}

type Row = { id: string; question: string; stage: string; content: ReactNode };

export function StaffQueue({ rows, empty }: { rows: Row[]; empty: string }) {
  const search = useRef<HTMLInputElement>(null);
  const [query, setQuery] = useState('');
  const [stage, setStage] = useState('');
  const term = query.trim().toLowerCase();
  const stages = new Map<string, number>();
  for (const row of rows) stages.set(row.stage, (stages.get(row.stage) ?? 0) + 1);
  // A poll may move the final matching market into a different stage.
  if (stage && !stages.has(stage)) stages.set(stage, 0);
  const matches = rows.filter(row => (!stage || row.stage === stage)
    && (row.question.toLowerCase().includes(term) || row.id.toLowerCase().includes(term)));
  const visible = new Set(matches.map(row => row.id));
  return <>
    <div className="queue-tools">
      <label>Find a market<input ref={search} type="search" value={query} placeholder="Question or market ID"
        onChange={event => setQuery(event.target.value)} /></label>
      <label>Queue stage<select value={stage} onChange={event => setStage(event.target.value)}>
        <option value="">All stages ({rows.length})</option>
        {Array.from(stages, ([label, count]) => <option key={label} value={label}>{label} ({count})</option>)}
      </select></label>
      <button type="button" disabled={!query && !stage} onClick={() => {
        setQuery('');
        setStage('');
        search.current?.focus();
      }}>Clear filters</button>
    </div>
    <p className="queue-count" aria-live="polite">{!rows.length ? empty : !matches.length
      ? 'No markets match these filters.' : `Showing ${matches.length} of ${rows.length} ${rows.length === 1 ? 'market' : 'markets'}`}</p>
    {rows.map(row => <div key={row.id} hidden={!visible.has(row.id)}>{row.content}</div>)}
  </>;
}
