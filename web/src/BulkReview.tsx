import { useLayoutEffect, useRef } from 'react';

type Batch = { picks: { id: string; revision: number }[]; collection: string | null; tags: string; remove: boolean };
type Difference = { id: string | null; version: number; revision: number; before: string; after: string; overflow: boolean };
type Changes = { collectionName: string | null; rows: Difference[] };
export type Plan = Changes & { batch: Batch; previous: string | null; replacesUndo: boolean };
export type Undo = Changes & { operation: 'MERGE_MEMBERS' | 'SYNC_MEMBERS' | null; id: string; collection: string | null; remove: boolean };

type Props = { review: Plan | Undo; busy: boolean; cancel(): void; confirm(): void };

export function BulkReview({ review, busy, cancel, confirm }: Props) {
  const dialog = useRef<HTMLDialogElement>(null);
  useLayoutEffect(() => {
    const element = dialog.current!;
    element.showModal();
    return () => element.close();
  }, []);
  const undo = 'id' in review;
  const { collectionName, rows } = review;
  const remove = undo ? !review.remove : review.batch.remove;
  const changes = rows.filter(r => r.before !== r.after).length;
  const blocked = rows.some(r => r.overflow);
  function label(value: string) {
    if (collectionName) return value === 'true' ? 'Member' : 'Not a member';
    return value ? value.split(',').join(' · ') : 'No tags';
  }
  return <dialog ref={dialog} className="bulk-review" aria-labelledby="bulk-heading" onCancel={e => {
    e.preventDefault();
    if (!busy) cancel();
  }}>
    <h2 id="bulk-heading">{undo ? 'Review undo' : 'Review bulk changes'}</h2>
    <p><strong>{undo && review.operation ? 'Restore membership of ' + collectionName : collectionName
      ? (remove ? 'Remove from ' : 'Add to ') + collectionName
      : undo ? 'Restore previous tags' : (remove ? 'Remove tags · ' : 'Add tags · ') + review.batch.tags.split(',').join(' · ')}</strong></p>
    <p>{changes} of {rows.length} selected · {rows.length - changes} unchanged</p>
    {blocked ? <p role="alert">Some versions would exceed eight tags. Cancel and adjust the selection or tags.</p>
      : !changes ? <p>No changes to apply.</p>
      : undo ? <p>Undo restores only the entries listed below and cannot be repeated.</p>
      : review.replacesUndo && <p>Confirming replaces the previous bulk undo.</p>}
    <ol aria-label="Version differences">{rows.map(row => {
      const from = undo ? row.after : row.before;
      const to = undo ? row.before : row.after;
      return <li key={row.version}>
        <b>Version {row.version}{row.overflow ? ' · Too many tags' : from === to ? ' · Unchanged' : ''}</b>
        <div>Before · {label(from)}</div>
        <div>After · {label(to)}</div>
      </li>;
    })}</ol>
    <div className="list-pills">
      <button disabled={busy} onClick={cancel}>Cancel</button>
      <button className="primary" disabled={busy || blocked || !changes} onClick={confirm}>
        {undo ? 'Confirm undo' : 'Confirm bulk changes'}
      </button>
    </div>
  </dialog>;
}
