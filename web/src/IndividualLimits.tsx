import { useState } from 'react';
import { post } from './api';
import type { Limits, Rule } from './exposure';
import type { Risk } from './RiskPreferences';
import { categories } from './read';

const names = { MARKET: 'Market', CATEGORY: 'Category', TOTAL: 'Total shares' };
type Target = Pick<Rule, 'scope' | 'subject' | 'label'>;
const defaults: Target[] = [
  { scope: 'MARKET', subject: '', label: 'Default market notifications' },
  { scope: 'CATEGORY', subject: '', label: 'Default category notifications' },
  { scope: 'TOTAL', subject: '', label: 'Total share notifications' },
];
const key = (item: Target) => item.scope + '/' + item.subject;

export function IndividualLimits({ risk, limits }: { risk: Risk; limits: Limits }) {
  const [selected, select] = useState('');
  const [draft, edit] = useState<Rule>();
  const [busy, setBusy] = useState(false);
  const [message, tell] = useState('');
  const rules = limits.rules ?? [];
  const groups: [string, Target[]][] = [
    ['Portfolio defaults', defaults],
    ['Categories', categories.map(label => ({ scope: 'CATEGORY', subject: label.toUpperCase(), label }))],
    ['Markets', (risk.markets ?? []).map(m => ({ scope: 'MARKET', subject: m.id, label: m.question }))],
  ];
  const targets = groups.flatMap(([, items]) => items);
  const saved = rules.find(r => key(r) === selected);
  const target = targets.find(t => key(t) === selected) ?? saved;
  const fallback = rules.find(r => r.scope === target?.scope && !r.subject);
  const current = draft ?? saved ?? (target && { ...target, percentLimit: null,
    notifyBreach: fallback?.notifyBreach ?? true, notifyRecovery: fallback?.notifyRecovery ?? true });
  const percent = target?.scope === 'MARKET' ? limits.marketPercent : limits.categoryPercent;
  function choose(value: string) {
    select(value);
    edit(undefined);
    tell('');
  }
  async function save(item: Rule, remove = false) {
    setBusy(true);
    tell('');
    const { scope, subject, percentLimit, notifyBreach, notifyRecovery } = item;
    try {
      await post('/portfolio/risk/rules' + (remove ? '/remove' : ''),
        remove ? { scope, subject } : { scope, subject, percentLimit, notifyBreach, notifyRecovery });
      edit(undefined);
      tell(remove ? 'Rule removed. Defaults restored.' : 'Rule saved.');
      risk.refresh();
    } catch {
      tell('Could not confirm this change. Check your settings and retry.');
    } finally {
      setBusy(false);
    }
  }
  return <details className="alert-controls individual-limits">
    <summary>Individual limits and notifications</summary>
    <p>Choose a market or category to override its default. Market and category limits are checked separately.
      Notifications are private and apply to future events. Muted events still appear in history and risk previews.</p>
    <form onSubmit={e => { e.preventDefault(); if (current) void save(current); }}>
      <fieldset disabled={busy}>
        <label>Apply rule to<select value={selected} onChange={e => choose(e.target.value)}>
          <option value="">Choose a limit</option>
          {groups.map(([name, items]) => <optgroup key={name} label={name}>
            {items.map(t => <option key={key(t)} value={key(t)}>{t.label}</option>)}
          </optgroup>)}
          {saved && !targets.some(t => key(t) === selected) && <option value={selected}>{saved.label}</option>}
        </select></label>
        {!risk.markets && <p>Market list unavailable. Retrying…</p>}
        {current && <>
          <strong>{current.label}</strong>
          {current.subject && <>
            <label>Custom threshold (%)<input type="number" min="0" max="100" step="1"
              value={current.percentLimit ?? ''} onChange={e => {
                edit({ ...current, percentLimit: e.target.value === '' ? null : e.target.valueAsNumber });
                tell('');
              }} /></label>
            <p>Leave blank to follow the default ({percent ? percent + '%' : 'off'}). Enter zero to disable this limit.</p>
          </>}
          <label><input type="checkbox" checked={current.notifyBreach}
            onChange={e => { edit({ ...current, notifyBreach: e.target.checked }); tell(''); }} /> Notify on breach</label>
          <label><input type="checkbox" checked={current.notifyRecovery}
            onChange={e => { edit({ ...current, notifyRecovery: e.target.checked }); tell(''); }} /> Notify on recovery</label>
          <div className="list-pills">
            <button type="submit" className="primary">Save rule</button>
            {saved && <button type="button" onClick={() => void save(saved, true)}>Remove rule</button>}
          </div>
        </>}
      </fieldset>
    </form>
    <p aria-live="polite">{message}</p>
    {rules.map(r => <article key={key(r)}>
      <strong>{r.subject ? r.label : names[r.scope] + ' notifications'}</strong>
      <p>{r.percentLimit == null ? 'Default threshold' : r.percentLimit ? r.percentLimit + '%' : 'Limit off'}
        {' · Breach '}{r.notifyBreach ? 'on' : 'muted'}{' · Recovery '}{r.notifyRecovery ? 'on' : 'muted'}</p>
      <button disabled={busy} onClick={() => choose(key(r))}>Edit rule</button>
    </article>)}
  </details>;
}
