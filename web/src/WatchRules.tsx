import { useState } from 'react';
import type { Market } from './api';
import type { usePreferences } from './Participant';

export type Rule = {
  listNames: string; movement: number; outcome: string; direction: string; reminder: number; muted: boolean;
};
export type Rules = Record<string, Rule>;
export const defaults: Rule = { listNames: '', movement: -1, outcome: 'Both', direction: 'Either', reminder: -1, muted: false };

export function lists(rules: Rules = {}) {
  return [...new Set(Object.values(rules).flatMap(r => r.listNames.split(',')).filter(Boolean))].sort();
}

export function priceChanges(before: Market, market: Market, rule: Rule, threshold: number) {
  const minimum = rule.movement < 0 ? threshold : rule.movement;
  const changes: string[] = [];
  if (rule.muted || !minimum) return changes;
  for (const outcome of ['YES', 'NO'] as const) {
    if (rule.outcome !== 'Both' && rule.outcome !== outcome) continue;
    const key = outcome === 'YES' ? 'yesAsk' : 'noAsk';
    const from = before[key], to = market[key];
    if (from === to) continue;
    if (from === null || to === null) {
      if (minimum !== 1 || rule.direction !== 'Either') continue;
    } else if (Math.abs(to - from) < minimum || (rule.direction === 'Rise' && to < from)
        || (rule.direction === 'Fall' && to > from)) continue;
    changes.push(outcome + ' ask ' + (from ?? '—') + ' → ' + (to ?? '—'));
  }
  return changes;
}

export function WatchRules({ id, preferences }: { id: string; preferences: ReturnType<typeof usePreferences> }) {
  const rules = preferences.value?.rules;
  const [draft, setDraft] = useState(rules?.[id] ?? defaults);
  const [message, setMessage] = useState('');
  const names = [...new Set(draft.listNames.split(',').map(n => n.trim()).filter(Boolean))];
  function edit(change: Partial<Rule>) {
    setDraft({ ...draft, ...change });
    setMessage('');
  }
  async function save() {
    if (names.length > 6 || names.some(n => !/^[\p{L}0-9][\p{L}0-9 _-]{0,31}$/u.test(n))) {
      setMessage('Use up to six names, each 1–32 characters. Start with a letter or number and use only letters, numbers, spaces, underscores or hyphens.');
      return;
    }
    const rule = { ...draft, listNames: names.join(',') };
    if (await preferences.configure(id, rule)) {
      setDraft(rule);
      setMessage('Lists and alerts saved.');
    }
  }
  return <details className="card watch-rules">
    <summary>Lists and alerts for this market</summary>
    <fieldset disabled={preferences.busy}>
      <label>Custom watchlists
        <input value={draft.listNames} placeholder="Weekend, Finals" onChange={e => edit({ listNames: e.target.value })} />
      </label>
      <p className="muted">Separate up to six names with commas. Remove a name to leave that list.</p>
      <div className="list-pills">{lists(rules).map(name => <button key={name} aria-pressed={names.includes(name)}
        onClick={() => edit({ listNames: (names.includes(name) ? names.filter(n => n !== name) : [...names, name]).join(', ') })}>{name}</button>)}</div>
      <div className="alert-options">
        <label>Ask movement<select value={Math.sign(draft.movement)} onChange={e => edit({ movement: Number(e.target.value) })}>
          <option value="-1">Use account setting</option><option value="1">Custom minimum</option><option value="0">Off</option>
        </select></label>
        {draft.movement > 0 && <label>Minimum credits<select value={draft.movement} onChange={e => edit({ movement: Number(e.target.value) })}>
          {Array.from({ length: 99 }, (_, i) => <option key={i}>{i + 1}</option>)}
        </select></label>}
        <label>Ask outcome<select disabled={!draft.movement} value={draft.outcome} onChange={e => edit({ outcome: e.target.value })}>
          <option>Both</option><option>YES</option><option>NO</option>
        </select></label>
        <label>Direction<select disabled={!draft.movement} value={draft.direction} onChange={e => edit({ direction: e.target.value })}>
          <option>Either</option><option>Rise</option><option>Fall</option>
        </select></label>
        <label>Market reminder<select value={draft.reminder} onChange={e => edit({ reminder: Number(e.target.value) })}>
          <option value="-1">Use account setting</option><option value="15">15 minutes before</option>
          <option value="60">1 hour before</option><option value="1440">1 day before</option><option value="0">Off</option>
        </select></label>
      </div>
      <label className="check"><input type="checkbox" checked={draft.muted} onChange={e => edit({ muted: e.target.checked })} />
        Mute live alerts for this market</label>
      <p className="muted">Moves compare consecutive updates. Removing this bookmark clears its lists and rules.</p>
      <button onClick={() => void save()}>Save lists and alerts</button>
    </fieldset>
    <span role="status">{message}</span>
  </details>;
}
