import { useState, type ReactNode } from 'react';
import { post } from './api';
import { useRead } from './read';

const titles = { movers: 'Largest ask changes', cutoffs: 'Upcoming cutoffs', history: 'Saved price history' };
type Panel = keyof typeof titles;
type Layout = { panels: Panel[] };
const defaults: Panel[] = ['movers', 'cutoffs', 'history'];

export function WatchLayout({ children }: { children: Record<Panel, ReactNode> }) {
  const path = '/notifications/layout';
  const loaded = useRead<Layout>(path, 0, false);
  const [saved, setSaved] = useState<Panel[]>();
  const [draft, setDraft] = useState<Panel[]>();
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const current = saved ?? loaded.value?.panels ?? defaults;
  const panels = draft ?? current;
  const dirty = panels.join() !== current.join();
  function edit(next: Panel[]) {
    setDraft(next);
    setMessage('');
  }
  async function save() {
    setBusy(true);
    try {
      const result = await post<Layout>(path, { panels });
      setSaved(result.panels);
      setDraft(undefined);
      setMessage('Dashboard layout saved.');
    } catch {
      setMessage('Could not confirm the save. Retry or reload to check your layout.');
    } finally {
      setBusy(false);
    }
  }
  return <>
    <details className="alert-controls watch-layout">
      <summary>Customise dashboard</summary>
      <p>Choose panels and move them up to preview your layout. Keep at least one panel.</p>
      <fieldset disabled={busy || !loaded.value}>
        {[...panels, ...defaults.filter(key => !panels.includes(key))].map((key, index) => <div key={key}>
          <label className="check"><input type="checkbox" checked={panels.includes(key)}
            disabled={panels.length === 1 && panels[0] === key}
            onChange={e => edit(e.target.checked ? [...panels, key] : panels.filter(p => p !== key))} />
            {titles[key]}</label>
          {index < panels.length && <button disabled={!index} aria-label={'Move up ' + titles[key]} onClick={() => {
            const next = [...panels];
            next.splice(index, 1);
            next.splice(index - 1, 0, key);
            edit(next);
          }}>Move up</button>}
        </div>)}
        <div className="list-pills">
          <button onClick={() => edit(defaults)}>Restore defaults</button>
          <button disabled={!dirty} onClick={() => edit(current)}>Discard layout</button>
          <button className="primary" disabled={!dirty} onClick={() => void save()}>Save layout</button>
        </div>
      </fieldset>
      <p role="status">{loaded.error ? 'Saved layout unavailable. Reload to try again.' : message || (dirty && 'Unsaved preview')}</p>
    </details>
    <div className="watch-columns">
      {panels.map(key => <div key={key} className={'panel-' + key}>{children[key]}</div>)}
    </div>
  </>;
}
