import { useLayoutEffect, useRef, useState } from 'react';
import { ApiError, post } from './api';
import { BulkReview, type Undo } from './BulkReview';

type Mode = 'MERGE' | 'SYNC';
type Request = { pair: { left: string; right: string }; mode: Mode };
type Plan = {
  request: Request; sourceName: string; targetName: string; generation: string | null; replacesUndo: boolean;
  rows: { version: number; source: boolean; before: boolean; after: boolean }[];
};
type Props = { source: string; target: string; undo: Undo | null; refresh(): void };
const path = '/portfolio/risk/versions/library/transfer';

function Review({ request, cancel, done }: { request: Request; cancel(): void; done(): void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [plan, show] = useState<Plan>();
  const [error, fail] = useState('');
  const [busy, wait] = useState(false);
  const [accepted, acknowledge] = useState(false);
  const merge = request.mode === 'MERGE';
  useLayoutEffect(() => {
    const element = dialog.current!;
    element.showModal();
    let cancelled = false;
    void post<Plan>(path + '/preview', request)
      .then(value => { if (!cancelled) show(value); })
      .catch(e => {
        if (!cancelled) fail(e instanceof ApiError && e.status === 413
          ? 'Over 1,000 distinct versions. Choose smaller collections.'
          : 'Could not load this preview. Close it and refresh the comparison.');
      });
    return () => { cancelled = true; element.close(); };
  }, [request]);
  const changed = plan?.rows.filter(row => row.before !== row.after) ?? [];
  const added = changed.filter(row => row.after).length;
  const removed = changed.length - added;
  const before = plan?.rows.filter(row => row.before).length ?? 0;
  async function apply() {
    wait(true);
    try {
      await post(path, { plan, acceptRemovals: accepted });
      done();
    } catch (e) {
      fail(e instanceof ApiError && e.status === 409
        ? 'The library changed. Close this preview and review the latest membership.'
        : 'Could not confirm the change. Refresh the comparison before trying again.');
      wait(false);
    }
  }
  return <dialog ref={dialog} aria-labelledby="transfer-title" className="bulk-review" onCancel={e => {
    e.preventDefault();
    if (!busy) cancel();
  }}>
    <h2 id="transfer-title">{merge ? 'Review collection merge' : 'Review synchronisation'}</h2>
    {error ? <p role="alert">{error}</p> : !plan ? <p role="status">Checking current membership…</p> : <>
      <p>Source A · <strong>{plan.sourceName}</strong> · {plan.rows.filter(r => r.source).length} members</p>
      <p>Destination B · <strong>{plan.targetName}</strong> · {before} → {before + added - removed} members</p>
      <p>A stays unchanged. {merge ? 'B keeps all existing members.' : 'B will match A once. Later edits stay independent.'}</p>
      <p><b>Add {added} · Remove {removed} · Keep {before - removed}</b></p>
      {!changed.length ? <p>No membership changes to apply.</p> : <>
        {plan.replacesUndo && <p>Confirming replaces your last bulk undo.</p>}
        <ol aria-label="Membership changes">{changed.map(row =>
          <li key={row.version}>Version {row.version} · <strong>{row.after ? 'Add to B' : 'Remove from B'}</strong></li>)}</ol>
        {removed > 0 && <label className="version-pick"><input type="checkbox" checked={accepted} disabled={busy}
          onChange={e => acknowledge(e.target.checked)} />
          {removed === before && !added ? 'I understand B will be empty.' : 'I confirm the listed removals from B.'}</label>}
      </>}
    </>}
    <div className="list-pills">
      <button disabled={busy} onClick={cancel}>Cancel</button>
      <button disabled={busy || !!error || !changed.length || (removed > 0 && !accepted)}
        onClick={() => void apply()}>{merge ? 'Confirm merge' : 'Confirm synchronisation'}</button>
    </div>
  </dialog>;
}

export function CollectionTransfer({ source, target, undo, refresh }: Props) {
  const [request, review] = useState<Request>();
  const [reverse, restore] = useState<Undo>();
  const [busy, wait] = useState(false);
  const [message, tell] = useState('');
  function preview(mode: Mode) {
    tell('');
    review({ pair: { left: source, right: target }, mode });
  }
  async function undoTransfer(item: Undo) {
    wait(true);
    try {
      await post('/portfolio/risk/versions/bulk/undo/' + item.id);
      refresh();
    } catch {
      tell('Undo unavailable. Refresh the library to check the latest change.');
    } finally {
      restore(undefined);
      wait(false);
    }
  }
  return <div className="collection-transfer">
    <h4>Update collection B</h4>
    <p>Merge adds missing versions. Synchronise also removes versions absent from A.
      Both use the entire collections, including other pages.</p>
    <div className="list-pills">
      <button onClick={() => preview('MERGE')}>Preview merge A into B</button>
      <button onClick={() => preview('SYNC')}>Preview sync B to A</button>
      {undo?.collection === target && undo.operation && <button onClick={() => restore(undo)}>Undo collection update</button>}
    </div>
    {request && <Review request={request} cancel={() => review(undefined)} done={refresh} />}
    {reverse && <BulkReview review={reverse} busy={busy} cancel={() => restore(undefined)} confirm={() => void undoTransfer(reverse)} />}
    {message && <p role="alert">{message}</p>}
  </div>;
}
