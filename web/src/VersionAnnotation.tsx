import { useState } from 'react';
import { ApiError, post } from './api';

export type Annotation = { revision: number; bookmarked: boolean; note: string; tags: string };

export function VersionAnnotation({ id, version, annotation, refresh }: {
  id: string; version: number; annotation: Annotation; refresh(message: string): void;
}) {
  const [draft, edit] = useState<Annotation>();
  const [busy, wait] = useState(false);
  const [error, fail] = useState('');
  async function save(next: Annotation) {
    wait(true);
    fail('');
    try {
      await post('/portfolio/risk/versions/' + id + '/annotation', next);
      edit(undefined);
      refresh('Private changes saved for version ' + version + '.');
    } catch (e) {
      fail(e instanceof ApiError && e.status === 409
        ? 'This version was edited elsewhere. Copy any unsaved text and reload before editing again.'
        : 'Could not save. Check the note and tag limits and try again.');
    } finally {
      wait(false);
    }
  }
  return <div className="version-annotation">
    {draft ? <form onSubmit={e => { e.preventDefault(); void save(draft); }}>
      <label>Private note<textarea rows={3} maxLength={1000} value={draft.note}
        onChange={e => edit({ ...draft, note: e.target.value })} /></label>
      <label>Custom tags<input maxLength={512} value={draft.tags} placeholder="sports, weekly review"
        onChange={e => edit({ ...draft, tags: e.target.value })} /></label>
      <p className="muted">Up to 1,000 characters per note and 8 comma-separated tags of 32 characters each.
        Leave fields blank to clear them. Notes and tags stay out of exports.</p>
      <div className="list-pills">
        <button disabled={busy} type="submit">Save note and tags</button>
        <button disabled={busy} type="button" onClick={() => { edit(undefined); fail(''); }}>Cancel edits</button>
      </div>
    </form> : <>
      {annotation.note && <p className="private-note"><b>Private note</b><br />{annotation.note}</p>}
      {annotation.tags && <p>Tags · {annotation.tags.split(',').join(' · ')}</p>}
      <div className="list-pills">
        <button disabled={busy} aria-pressed={annotation.bookmarked}
          onClick={() => void save({ ...annotation, bookmarked: !annotation.bookmarked })}>
          {annotation.bookmarked ? 'Remove bookmark' : 'Bookmark'} version {version}
        </button>
        <button disabled={busy} onClick={() => { fail(''); edit(annotation); }}>Edit note and tags</button>
      </div>
    </>}
    {error && <div role="alert">{error} <button onClick={() => {
      edit(undefined); fail(''); refresh('');
    }}>Reload version history</button></div>}
  </div>;
}
