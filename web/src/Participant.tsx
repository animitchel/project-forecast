import { useEffect, useState } from 'react';
import { api, errorMessage, post } from './api';
import { date, useRead } from './read';

type Settings = { showBalances: boolean; showGuide: boolean; tradeUpdates: boolean; resolutionUpdates: boolean };
type Preferences = { settings: Settings; watched: string[] };
type Notice = { marketId: string; question: string; occurredAt: string; message: string };

export function usePreferences() {
  const [value, setValue] = useState<Preferences>();
  const [error, setError] = useState('');
  const [retry, setRetry] = useState(0);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    const controller = new AbortController();
    api<Preferences>('/portfolio/preferences', { signal: controller.signal }).then(setValue)
      .catch(e => { if (!controller.signal.aborted) setError(errorMessage(e)); });
    return () => controller.abort();
  }, [retry]);

  async function change(path: string, body: unknown, update: (previous: Preferences) => Preferences) {
    if (busy || !value) return false;
    setBusy(true);
    setError('');
    try {
      await post(path, body);
      setValue(update(value));
      return true;
    } catch (e) {
      setError(errorMessage(e) + ' Reload preferences to check whether the change was saved.');
      return false;
    } finally { setBusy(false); }
  }
  return {
    value, busy, error,
    reload() { setError(''); setValue(undefined); setRetry(n => n + 1); },
    save: (settings: Settings) => change('/portfolio/preferences', settings, previous => ({ ...previous, settings })),
    watch: (id: string, saved: boolean) => change('/markets/' + id + '/watch', { saved }, previous => ({
      ...previous, watched: saved ? [...new Set([...previous.watched, id])] : previous.watched.filter(m => m !== id),
    })),
  };
}

export function Guide() {
  return <details className="card starter">
    <summary>New here? Learn the basics</summary>
    <ol>
      <li><strong>Choose an event.</strong> Check its cutoff and published rules. All credits are free,
        non-transferable and have no cash value.</li>
      <li><strong>Choose YES or NO.</strong> An ask is a seller’s price. A dash means nobody is offering
        that outcome. You can still leave a limit order.</li>
      <li><strong>Review first.</strong> Two YES shares at 40 reserve up to 80 credits. Only matched shares
        become yours. Cancel any remainder in Portfolio to release unused credits.</li>
      <li><strong>Follow the result.</strong> Under the 100/50 practice terms those two shares pay 200 if YES wins,
        zero if NO wins or 100 on VOID. Check Updates for published proposals and the market for the
        challenge deadline. Legacy practice markets have no automatic payout.</li>
    </ol>
  </details>;
}

const choices = [
  ['showBalances', 'Show the balance summary', 'Hides only the header. Trading and history still show amounts.'],
  ['showGuide', 'Show the guide on Explore', 'You can always reopen the guide here.'],
  ['tradeUpdates', 'Trade updates', 'Show fills and cancellations in Updates.'],
  ['resolutionUpdates', 'Resolution updates', 'Show proposals, final outcomes, challenge decisions and settlement.'],
] as const;

export function Account({ preferences, username }: { preferences: ReturnType<typeof usePreferences>; username: string }) {
  const [saved, setSaved] = useState(false);
  const settings = preferences.value!.settings;
  return <div className="stack">
    <form className="card choices" onChange={() => setSaved(false)} onSubmit={async event => {
      event.preventDefault();
      const fields = new FormData(event.currentTarget);
      setSaved(false);
      setSaved(await preferences.save({
        showBalances: fields.has('showBalances'), showGuide: fields.has('showGuide'),
        tradeUpdates: fields.has('tradeUpdates'), resolutionUpdates: fields.has('resolutionUpdates'),
      }));
    }}>
      <h2>Preferences for {username}</h2>
      <p>These choices apply to this practice account. They do not change your orders or the records in Portfolio.</p>
      <fieldset disabled={preferences.busy}>
        <legend>Display and in-app updates</legend>
        {choices.map(([name, label, hint]) => <label className="check" key={name}>
          <input type="checkbox" name={name} defaultChecked={settings[name]} />
          <span>{label}<small className="muted">{hint}</small></span>
        </label>)}
      </fieldset>
      <button className="primary" disabled={preferences.busy}>Save preferences</button>
      {saved && <p role="status">Preferences saved.</p>}
    </form>
    <Guide />
  </div>;
}

export function Updates() {
  const { value, error } = useRead<Notice[]>('/portfolio/updates', 0);
  return <section className="card">
    <h2>Recent updates</h2>
    <p>Up to 25 recent events from your trades, challenges and watched markets. Change what appears here in
      <a href="#account"> Account</a>. Check each market for the current decision and deadline.</p>
    {error && <p role="alert">Updates unavailable. {error}</p>}
    {!error && (!value ? <p>Loading updates…</p> : !value.length ? <p>No updates to show.</p> :
      <ol className="updates">{value.map((item, i) => <li key={i}>
        <a href={'#market/' + item.marketId}>{item.question}</a>
        <strong>{item.message}</strong><time className="muted" dateTime={item.occurredAt}>{date(item.occurredAt)}</time>
      </li>)}</ol>)}
  </section>;
}
