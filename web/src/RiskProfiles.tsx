import { useLayoutEffect, useRef, useState } from 'react';
import { ApiError, post } from './api';
import { warnings, type Limits } from './exposure';
import { categories, useRead } from './read';
import type { Risk } from './RiskPreferences';
import { bulkLimits, differences, recommend, ruleKey, templates, type Target } from './limitPlans';

const root = '/portfolio/risk';
type Saved = { id: string; name: string; limits: Limits };
type Preview = { title: string; expected: Limits; next: Limits; updating?: Saved };

function describe(limits: Limits) {
  return 'Market ' + limits.marketPercent + '% · Category ' + limits.categoryPercent +
    '% · Total ' + limits.totalShares.toLocaleString('en') + ' shares';
}

export function RiskProfiles({ risk, limits }: { risk: Risk; limits: Limits }) {
  const [open, expand] = useState(false);
  const profiles = useRead<Saved[]>(open ? root + '/profiles' : undefined, risk.revision);
  const [name, rename] = useState('');
  const [deleting, confirmDelete] = useState('');
  const [margin, setMargin] = useState(10);
  const [percent, setPercent] = useState('30');
  const [selected, select] = useState<string[]>([]);
  const [preview, show] = useState<Preview>();
  const [message, tell] = useState('');
  const [busy, wait] = useState(false);
  const heading = useRef<HTMLHeadingElement>(null);
  useLayoutEffect(() => { if (preview) heading.current?.focus(); }, [preview]);
  if (!risk.analysis) return null;
  const suggested = recommend(risk.analysis, margin);
  const targets: Target[] = [
    ...categories.map(label => ({ scope: 'CATEGORY' as const, subject: label.toUpperCase(), label })),
    ...(risk.markets ?? []).map(m => ({ scope: 'MARKET' as const, subject: m.id, label: m.question })),
  ];
  const chosen = targets.filter(t => selected.includes(ruleKey(t)));
  const changes = preview ? differences(preview.updating?.limits ?? preview.expected, preview.next) : [];
  const projected = preview ? warnings(risk.analysis, preview.next) : [];
  const stale = preview && (JSON.stringify(preview.expected) !== JSON.stringify(limits) ||
    (preview.updating && (!!profiles.error || JSON.stringify(preview.updating) !==
      JSON.stringify(profiles.value?.find(p => p.id === preview.updating?.id)))));

  function review(title: string, next: Limits) {
    show({ title, expected: limits, next });
    confirmDelete('');
    tell('');
  }

  async function submit(path: string, body: unknown, success: string) {
    wait(true);
    tell('');
    try {
      await post(root + path, body);
      if (path === '/profiles') rename('');
      if (path.endsWith('/update')) show(undefined);
      if (path === '/batch') { show(undefined); select([]); }
      tell(success);
    } catch (error) {
      tell(error instanceof ApiError && error.status === 409
        ? (path !== '/profiles' ? 'Settings changed. Cancel and review the latest limits.'
          : 'Check the latest settings and use a unique name. You can keep ten profiles.')
        : 'Could not confirm the change. Check your settings and retry.');
    } finally {
      wait(false);
      confirmDelete('');
      risk.refresh();
    }
  }

  return <details className="alert-controls risk-profiles" onToggle={e => expand(e.currentTarget.open)}>
    <summary>Risk profiles and bulk limits</summary>
    <p aria-live="polite">{message}</p>
    <fieldset disabled={busy}>
      {preview ? <div className="limit-preview">
        <h3 tabIndex={-1} ref={heading}>Review · {preview.title}</h3>
        <p>{preview.updating ? 'Saved defaults' : 'Current defaults'} · {describe(preview.updating?.limits ?? preview.expected)}</p>
        <p>Proposed defaults · {describe(preview.next)}</p>
        <p>Zero disables the corresponding default. Individual rules changed · {changes.length}</p>
        {changes.map(c => <article key={c.key}><strong>{c.label}</strong><p>{c.from} → {c.to}</p></article>)}
        {preview.updating ? <p>Save current limits as a new profile version. Live settings stay unchanged.</p> : <>
        <h4>Warnings on current holdings · {risk.active.length} → {projected.length}</h4>
        {projected.length > 0 && <ul>{projected.map((text, i) => <li key={i}>{text}</li>)}</ul>}
        <p>Applying these limits can open or close alerts. It does not place orders.</p></>}
        {stale && <p role="alert">Settings changed. Cancel and start a fresh preview.</p>}
        <div className="list-pills">
          <button className="primary" disabled={stale} onClick={() => {
            if (preview.updating) {
              void submit('/profiles/' + preview.updating.id + '/update',
                { live: preview.expected, saved: preview.updating.limits }, 'Profile updated.');
              return;
            }
            const { rules, ...defaults } = preview.next;
            void submit('/batch', { expected: preview.expected, defaults,
              rules: (rules ?? []).map(({ label, ...values }) => values) }, 'Limits applied.');
          }}>{preview.updating ? 'Confirm profile update' : 'Apply reviewed limits'}</button>
          <button onClick={() => { show(undefined); tell(''); }}>Cancel preview</button>
        </div>
      </div> : <>
        <h3>My risk profiles</h3>
        <p>Save up to ten private snapshots of your current defaults, rules and notification choices.
          Restoring replaces all three. Unsaved edits are excluded. Deleted profiles remain in private version history.</p>
        <form onSubmit={e => { e.preventDefault(); void submit('/profiles', { name: name.trim(), expected: limits }, 'Profile saved.'); }}>
          <label>Profile name<input required maxLength={48} value={name} onChange={e => rename(e.target.value)} /></label>
          <button disabled={!name.trim()}>Save current profile</button>
        </form>
        {profiles.error ? <p>Profiles unavailable. Retrying…</p> : profiles.value?.map(p => <article key={p.id}>
          <strong>{p.name}</strong><p>{describe(p.limits)} · {p.limits.rules?.length} rules</p>
          <div className="list-pills">
            <button onClick={() => review('Restore ' + p.name, p.limits)}>Preview restore</button>
            <button disabled={JSON.stringify(p.limits) === JSON.stringify(limits)} onClick={() => {
              tell('');
              confirmDelete('');
              show({ title: 'Update ' + p.name, expected: limits, next: limits, updating: p });
            }}>Update from current limits</button>
            {deleting === p.id ? <>
              <button onClick={() => void submit('/profiles/' + p.id + '/delete', undefined, 'Profile deleted.')}>Confirm profile deletion</button>
              <button onClick={() => confirmDelete('')}>Keep profile</button>
            </> : <button onClick={() => confirmDelete(p.id)}>Delete profile</button>}
          </div>
        </article>)}
        <h3>Exposure limit templates</h3>
        <p>Example defaults for a single market and category. Total shares and individual rules stay unchanged.</p>
        <div className="limit-templates">{templates.map(t =>
          <button key={t.name} onClick={() => review(t.name, { ...limits, marketPercent: t.marketPercent,
            categoryPercent: t.categoryPercent })}>{t.name}<small>Market {t.marketPercent}% · Category {t.categoryPercent}%</small></button>)}</div>
        <h3>Suggested thresholds</h3>
        {suggested ? <>
          <label>Alert margin<select value={margin} onChange={e => setMargin(Number(e.target.value))}>
            {[5, 10, 20].map(n => <option key={n} value={n}>{n}</option>)}
          </select></label>
          <p>Round your largest market and category weights up and add {margin} percentage points.
            Increase your {risk.analysis.total.toLocaleString('en')} directional shares by {margin}% and round up.
            Caps of 100% and one billion shares can trigger immediate alerts.</p>
          <strong>{describe(suggested)}</strong>
          <p>These suggestions track changes from current holdings. Individual rules still take precedence.</p>
          <button onClick={() => review('Suggested thresholds', { ...limits, ...suggested })}>Preview suggestions</button>
        </> : <p>Suggestions become available when you hold directional shares.</p>}
        <h3>Bulk threshold changes</h3>
        <p>Choose markets and categories. Leave the threshold blank to follow defaults or enter zero to turn limits off.
          Existing notification choices are preserved.</p>
        <form onSubmit={e => {
          e.preventDefault();
          review('Bulk thresholds', bulkLimits(limits, chosen, percent === '' ? null : Number(percent)));
        }}>
          <div className="list-pills">
            <button type="button" onClick={() => select(targets.map(ruleKey))}>Select all listed</button>
            <button type="button" onClick={() => select([])}>Clear selection</button>
          </div>
          {!risk.markets && <p>Market list unavailable. Retrying…</p>}
          <div className="limit-targets">{targets.map(t => {
            const id = ruleKey(t);
            return <label key={id}><input type="checkbox" checked={selected.includes(id)}
              onChange={e => select(e.target.checked ? [...selected, id] : selected.filter(key => key !== id))} />
              {t.scope === 'MARKET' ? 'Market' : 'Category'} · {t.label}</label>;
          })}</div>
          <label>Bulk threshold (%)<input type="number" min="0" max="100" step="1"
            value={percent} onChange={e => setPercent(e.target.value)} /></label>
          <button disabled={!chosen.length || chosen.length !== selected.length}>Preview bulk changes ({chosen.length})</button>
        </form>
      </>}
    </fieldset>
  </details>;
}
