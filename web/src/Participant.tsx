import type { Rule, Rules } from './WatchRules';
import { useEffect, useState } from 'react';
import { api, errorMessage, post } from './api';
import { date, useRead } from './read';

type Settings = { showBalances: boolean; showGuide: boolean; tradeUpdates: boolean; resolutionUpdates: boolean };
type Preferences = { settings: Settings; watched: string[]; rules?: Rules };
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
    configure: (id: string, rule: Rule) => change('/markets/' + id + '/alerts', rule, previous => ({
      ...previous, rules: { ...previous.rules, [id]: rule },
    })),
    watch: (id: string, saved: boolean) => change('/markets/' + id + '/watch', { saved }, previous => ({
      ...previous, rules: saved ? previous.rules : Object.fromEntries(Object.entries(previous.rules ?? {}).filter(([key]) => key !== id)),
      watched: saved ? [...new Set([...previous.watched, id])] : previous.watched.filter(m => m !== id),
    })),
  };
}

const payouts = { YES: 200, NO: 0, VOID: 100 };

export function Guide() {
  const [result, setResult] = useState<keyof typeof payouts>('YES');
  const net = payouts[result] - 80;
  return <details className="card starter">
    <summary>New here? Learn the basics</summary>
    <ol>
      <li><strong>Choose an event.</strong> Check the cutoff and published rules. Practice credits are free,
        non-transferable and have no cash value.</li>
      <li><strong>Choose YES or NO.</strong> An ask is a seller’s price. A dash means there is no offer.
        You can still leave a limit order.</li>
      <li><strong>Review first.</strong> Two YES shares at 40 reserve up to 80 credits. Only matched shares
        become yours. Cancel any remainder in Portfolio to release unused credits.</li>
      <li><strong>Follow the result.</strong> Check Updates for proposals and the market for the challenge
        deadline. Legacy practice markets have no automatic payout.</li>
    </ol>
    <div className="practice-example">
      <h3>What would two shares pay?</h3>
      <p>Example only. Both YES shares fill at 40 and you hold them to settlement.
        Each pays 100 for YES, zero for NO or 50 for VOID.</p>
      <fieldset>
        <legend>Try a result</legend>
        {(['YES', 'NO', 'VOID'] as const).map(choice => <label key={choice}>
          <input type="radio" name="practice-result" checked={choice === result}
            onChange={() => setResult(choice)} />{choice}
        </label>)}
      </fieldset>
      <dl aria-live="polite" aria-atomic="true">
        <div><dt>Cost</dt><dd>80</dd></div>
        <div><dt>Payout</dt><dd key={result}>{payouts[result]}</dd></div>
        <div><dt>Net change</dt><dd key={net}>{net > 0 ? '+' : ''}{net}</dd></div>
      </dl>
      <small>Virtual credits only. This example places no orders.</small>
    </div>
  </details>;
}

const groups = [
  ['Display', [
    ['showBalances', 'Show the balance summary', 'Trading and history still show amounts when the header balance is hidden.'],
    ['showGuide', 'Show the guide on Explore', 'You can always reopen it here.'],
  ]],
  ['In-app updates', [
    ['tradeUpdates', 'Trade updates', 'Show fills and cancellations in Updates.'],
    ['resolutionUpdates', 'Resolution updates', 'Show proposals, final outcomes, challenge decisions and settlement.'],
  ]],
] as const;

export function Account({ preferences, username }: { preferences: ReturnType<typeof usePreferences>; username: string }) {
  const settings = preferences.value!.settings;
  const [draft, setDraft] = useState(settings);
  const [saved, setSaved] = useState(false);
  const dirty = groups.some(([, options]) => options.some(([name]) => draft[name] !== settings[name]));
  return <div className="account-layout">
    <form className="card choices" onSubmit={async event => {
      event.preventDefault();
      if (dirty) setSaved(await preferences.save(draft));
    }}>
      <h2>Preferences for {username}</h2>
      <p className="muted">Choose what you see when you visit. These settings apply only to your account.</p>
      {groups.map(([title, options]) => <fieldset key={title} disabled={preferences.busy}>
        <legend>{title}</legend>
        {options.map(([name, label, hint]) => <label className="check" key={name}>
          <input type="checkbox" name={name} checked={draft[name]} onChange={event => {
            setDraft({ ...draft, [name]: event.target.checked });
            setSaved(false);
          }} />
          <span>{label}<small className="muted">{hint}</small></span>
        </label>)}
      </fieldset>)}
      <div className="preference-actions">
        <button className="primary" disabled={!dirty || preferences.busy}>Save preferences</button>
        <button type="button" disabled={!dirty || preferences.busy} onClick={() => setDraft(settings)}>Discard changes</button>
      </div>
      <p role="status">{preferences.busy ? 'Saving…' : dirty ? 'Unsaved changes' : saved ? 'Preferences saved.' : ''}</p>
    </form>
    <Guide />
  </div>;
}

export function Updates() {
  const { value, error } = useRead<Notice[]>('/portfolio/updates', 0);
  return <section className="card">
    <h2>Recent updates</h2>
    <p className="muted">Your last 25 trade, challenge and watchlist updates. Choose what appears in
      <a href="#account"> Account</a>. Open a market for its current decision and deadline.</p>
    {error && <p role="alert">Updates unavailable. {error}</p>}
    {!error && (!value ? <p>Loading updates…</p> : !value.length ? <p>No updates to show.</p> :
      <ol className="updates">{value.map((item, i) => <li key={item.marketId + item.occurredAt + i}>
        <a href={'#market/' + item.marketId}>{item.question}</a>
        <strong>{item.message}</strong><time className="muted" dateTime={item.occurredAt}>{date(item.occurredAt)}</time>
      </li>)}</ol>)}
  </section>;
}
