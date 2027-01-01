import { CollectionAlerts } from './CollectionTracking';
import { CollectionAnalytics } from './CollectionAnalytics';
import { CollectionComparison } from './CollectionComparison';
import { BulkActivity } from './BulkActivity';
import { actions } from './versionActions';
import { HistoryAnalytics } from './HistoryAnalytics';
import { useLibrary } from './VersionLibrary';
import { VersionAnnotation } from './VersionAnnotation';
import { SearchControls, useVersionSearch, VersionComparison, type Picks, type Change } from './VersionSearch';
import { useLayoutEffect, useRef, useState } from 'react';
import { ApiError, post } from './api';
import { warnings, type Limits } from './exposure';
import { differences } from './limitPlans';
import { date, useRead } from './read';
import type { Risk } from './RiskPreferences';

const root = '/portfolio/risk';
type Plan = { change: Change; side: 'before' | 'after'; expected: Limits | null; target: Limits; head: number };

function Summary({ from, to }: { from: Limits | null; to: Limits | null }) {
  const defaults = [['marketPercent', 'Market', '%'], ['categoryPercent', 'Category', '%'],
    ['totalShares', 'Total', ' shares']] as const;
  const empty = { marketPercent: 0, categoryPercent: 0, totalShares: 0 };
  const rules = differences(from ?? empty, to ?? empty);
  function format(value: number, unit: string) {
    return value.toLocaleString('en') + (unit === ' shares' && value === 1 ? ' share' : unit);
  }
  const changed = defaults.filter(([field]) => from?.[field] !== to?.[field]);
  if (!changed.length && !rules.length) return <p>Settings already match.</p>;
  return <>
    {changed.map(([field, label, unit]) => <p key={field}>{label} ·
      {' '}{from ? format(from[field], unit) : '—'} → {to ? format(to[field], unit) : '—'}</p>)}
    {rules.length > 0 && <details>
      <summary>Rule changes ({rules.length})</summary>
      {rules.map(r => <p key={r.key}><b>{r.label}</b><br />{r.from} → {r.to}</p>)}
    </details>}
  </>;
}

function Timeline({ risk, limits }: { risk: Risk; limits: Limits }) {
  const [annotations, refreshAnnotations] = useState(0);
  const { history, search, cursors, setCursors, filters } = useVersionSearch(risk.revision + annotations);
  const library = useLibrary();
  const [picks, select] = useState<Picks>({});
  const [review, setReview] = useState<Plan>();
  const [busy, wait] = useState(false);
  const [message, tell] = useState('');
  const heading = useRef<HTMLHeadingElement>(null);
  const cursor = cursors.at(-1);
  const profiles = useRead<{ id: string; limits: Limits }[]>(root + '/profiles', risk.revision);
  useLayoutEffect(() => { if (review) heading.current?.focus(); }, [review]);
  const controls = <div hidden={!!review}><SearchControls search={search} library={library} filters={filters}
    refresh={() => { setCursors([]); refreshAnnotations(n => n + 1); }} />
    {library.value && !library.error && <CollectionComparison collections={library.value.collections} revision={library.revision}
      undo={library.value.undo} refresh={() => {
        library.refresh();
        setCursors([]);
        refreshAnnotations(n => n + 1);
        tell('Collection membership updated.');
      }} />}
    {library.value && !library.error && <CollectionAnalytics collections={library.value.collections} revision={library.revision} />}
    {library.value && !library.error && <CollectionAlerts revision={library.revision} />}
    <BulkActivity revision={library.revision} />
    <HistoryAnalytics filters={filters} available={!!history.value && !!profiles.value && !profiles.error && !history.error} />
  </div>;
  if (history.error || profiles.error) return <>{controls}<p role="alert">Version history unavailable.</p>
    <button onClick={risk.refresh}>Retry history</button></>;
  const page = history.value;
  if (!page || !profiles.value) return <>{controls}<p>Loading versions…</p></>;
  function current(change: Change) {
    return change.profileId ? profiles.value?.find(p => p.id === change.profileId)?.limits ?? null : limits;
  }
  async function restore(plan: Plan) {
    wait(true);
    tell('');
    try {
      await post(root + '/versions/' + plan.change.id + '/restore',
        { side: plan.side, head: plan.head, expected: plan.expected });
      tell(plan.change.profileId ? 'Saved profile restored. Live limits unchanged.' : 'Live limits restored.');
      setCursors([]);
      setReview(undefined);
    } catch (error) {
      tell(error instanceof ApiError && error.status === 409
        ? 'Check for newer changes, a duplicate profile name or the ten-profile limit. Cancel and review again.'
        : 'Could not confirm rollback. Check the latest settings and market availability.');
    } finally {
      risk.refresh();
      wait(false);
    }
  }
  function button(change: Change, side: Plan['side'], head: number) {
    const target = change[side];
    const expected = current(change);
    if (!target || JSON.stringify(target) === JSON.stringify(expected)) return null;
    return <button onClick={() => {
      tell('');
      setReview({ change, side, head, expected, target });
    }}>{side === 'before' ? 'Review previous settings' : 'Review this version'}</button>;
  }
  const stale = review && (review.head !== page.head ||
    JSON.stringify(current(review.change)) !== JSON.stringify(review.expected));
  return <>
    {controls}
    <p aria-live="polite">{message}</p>
    {review ? <div className="rollback-preview">
      <h3 ref={heading} tabIndex={-1}>Review rollback · {review.change.profileName ?? 'Live limits'}</h3>
      <p>Current settings → {review.side} version {review.change.version}</p>
      <Summary from={review.expected} to={review.target} />
      {review.change.profileId ? <p>Only this saved profile will change. Live settings stay in place.</p>
        : <p>Warnings on current holdings · {risk.active.length} → {risk.analysis && warnings(risk.analysis, review.target).length}.
          Live limits and notification preferences will change. Existing history is retained.</p>}
      {stale && <p role="alert">Settings changed. Cancel and review again.</p>}
      <div className="list-pills">
        <button className="primary" disabled={busy || stale} onClick={() => void restore(review)}>Confirm rollback</button>
        <button disabled={busy} onClick={() => { setReview(undefined); tell(''); }}>Cancel rollback</button>
      </div>
    </div> : <>
      <VersionComparison picks={picks} select={select} />
      {filters && <p>Filtered results · {[
        filters.collection && ('Collection · ' + (library.value?.collections.find(c => c.id === filters.collection)?.name ?? 'Unavailable')),
        filters.text, filters.target === 'live' ? 'Live limits' : filters.target ? 'Saved profiles' : '',
        filters.bookmarked && (filters.bookmarked === 'yes' ? 'Bookmarked' : 'Not bookmarked'),
        filters.hasNote && (filters.hasNote === 'yes' ? 'With notes' : 'Without notes'),
        filters.tags && (filters.matchAll ? 'All tags · ' : 'Any tag · ') + filters.tags,
        actions[filters.action as keyof typeof actions], filters.from && 'From ' + filters.from,
        filters.to && 'Through ' + filters.to,
      ].filter(Boolean).join(' · ')}</p>}
      {!page.changes.length && <p>{filters ? 'No versions match these filters.' : 'No changes recorded yet.'}</p>}
      {page.changes.map(c => <article key={c.id}>
        <strong>Version {c.version} · {actions[c.action]}</strong>
        <p>{c.profileName ? 'Profile · ' + c.profileName : 'Live limits'} · {date(c.recordedAt)}</p>
        {c.sourceVersion && <p>Restored settings from {c.sourceSide} version {c.sourceVersion}</p>}
        <label className="version-pick"><input type="checkbox" checked={library.selected.some(p => p.id === c.id)}
          disabled={library.selected.length >= 50 && !library.selected.some(p => p.id === c.id)}
          onChange={() => library.toggle(c)} />Select version {c.version}</label>
        <VersionAnnotation id={c.id} version={c.version} annotation={c.annotation} refresh={message => {
          tell(message);
          library.refresh();
          refreshAnnotations(n => n + 1);
        }} />
        <Summary from={c.before} to={c.after} />
        <div className="list-pills">{(['A', 'B'] as const).map(slot =>
          <button key={slot}
            aria-pressed={picks[slot]?.id === c.id} disabled={picks[slot === 'A' ? 'B' : 'A']?.id === c.id}
            onClick={() => select({ ...picks, [slot]: picks[slot]?.id === c.id ? undefined : c })}>
            Use version {c.version} as {slot}</button>)}</div>
        <div className="list-pills">{button(c, 'before', page.head)}{button(c, 'after', page.head)}</div>
      </article>)}
      <div className="list-pills">
        {cursor && <button onClick={() => setCursors(cursors.slice(0, -1))}>Newer versions</button>}
        {page.nextBefore && <button onClick={() => setCursors([...cursors, page.nextBefore!])}>Older versions</button>}
      </div>
    </>}
  </>;
}

export function VersionHistory({ risk, limits }: { risk: Risk; limits: Limits }) {
  const [open, expand] = useState(false);
  return <details className="alert-controls version-history" onToggle={e => expand(e.currentTarget.open)}>
    <summary>Risk version history</summary>
    <p>Live limits and saved profiles share one timeline. Zero disables a threshold. Rollback records a new version.</p>
    {open && <Timeline risk={risk} limits={limits} />}
  </details>;
}
