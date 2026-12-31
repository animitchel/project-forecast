import { VersionHistory } from './VersionHistory';
import { RiskProfiles } from './RiskProfiles';
import { IndividualLimits } from './IndividualLimits';
import { BreachHistory, pendingEvent, type Breach } from './BreachHistory';
import { StressTest } from './RiskTools';
import { compatible, type Saved, type ScenarioMarket } from './riskReview';
import { useState } from 'react';
import { post, type Market, type Portfolio } from './api';
import { useRead } from './read';
import { diversity, exposure, warnings, type Analysis, type Limits, type Result } from './exposure';

const root = '/portfolio/risk';
const off: Limits = { marketPercent: 0, categoryPercent: 0, totalShares: 0 };
const fields = [
  ['marketPercent', 'Single market (%)', 100],
  ['categoryPercent', 'Single category (%)', 100],
  ['totalShares', 'Total directional shares', 1000000000],
] as const;

export function useRiskLimits(enabled: boolean, portfolio?: Portfolio, markets?: Market[]) {
  const [revision, reload] = useState(0);
  const result = useRead<Limits>(enabled ? root : undefined, revision);
  const history = useRead<Breach[]>(enabled && portfolio ? root + '/breaches' : undefined, revision);
  const breaches = history.error ? undefined : history.value;
  const limits = result.error ? undefined : result.value;
  const analysis = enabled && portfolio ? exposure(portfolio.positions) : null;
  return { revision, markets, breaches, pending: breaches?.filter(pendingEvent) ?? [], breachError: history.error,
    limits, analysis, error: result.error, active: analysis && limits ? warnings(analysis, limits) : [],
    refresh: () => reload(n => n + 1) };
}
export type Risk = ReturnType<typeof useRiskLimits>;

export function Diversification({ analysis }: { analysis: Analysis }) {
  const markets = diversity(analysis.rows.map(m => m.directional));
  const categories = diversity([...analysis.categories.values()]);
  if (!markets || !categories) return null;
  return <div className="diversity">
    <h3>Diversification</h3>
    <div>
      <p>Markets with exposure · {markets.count}<strong>{markets.effective} effective markets</strong></p>
      <p>Categories with exposure · {categories.count}<strong>{categories.effective} effective categories</strong></p>
    </div>
    <p className="muted">Effective count shows how many equally weighted exposures would give the same concentration.
      It falls as one holding dominates. It uses unpaired shares and ignores correlations.</p>
  </div>;
}

export function LimitControls({ risk }: { risk: Risk }) {
  const [draft, edit] = useState<Limits>();
  const [busy, setBusy] = useState(false);
  const [message, tell] = useState('');
  const current = draft ?? risk.limits;
  async function submit(limits: Limits) {
    setBusy(true);
    tell('');
    try {
      const { marketPercent, categoryPercent, totalShares } = limits;
      await post(root, { marketPercent, categoryPercent, totalShares });
      risk.refresh();
      edit(undefined);
      tell('Exposure limits saved.');
    } catch {
      tell('Could not confirm your limits. Check the values and retry.');
    } finally {
      setBusy(false);
    }
  }
  return <>
    <div aria-live="polite" className="risk-warning">
      {risk.error ? <p>Exposure limits unavailable. Retrying…</p> : !!risk.active.length && <>
        <h3>Active risk alerts · {risk.active.length}</h3>
        <ul>{risk.active.map((message, index) => <li key={index}>{message}</li>)}</ul>
      </>}
    </div>
    <BreachHistory risk={risk} />
    <details className="alert-controls">
      <summary>Custom exposure limits</summary>
      <p>In-app alerts appear at or above a limit and clear below it. Percentages use all directional shares.
        Zero turns a default off. Individual rules stay in effect. Warnings never block orders.</p>
      {current && <form onSubmit={e => { e.preventDefault(); void submit(current); }}>
        <fieldset disabled={busy || !risk.limits}>
          <div className="alert-options">
            {fields.map(([field, label, max]) => <label key={field}>{label}
              <input type="number" required min="0" max={max} step="1"
                value={Number.isNaN(current[field]) ? '' : current[field]}
                onChange={e => { edit({ ...current, [field]: e.target.valueAsNumber }); tell(''); }} />
            </label>)}
          </div>
          <div className="list-pills">
            <button className="primary" type="submit" disabled={!draft}>Save limits</button>
            <button type="button" onClick={() => { edit(off); tell('Save limits to turn off the defaults.'); }}>Set defaults to zero</button>
            <button type="button" disabled={!draft} onClick={() => { edit(undefined); tell(''); }}>Discard edits</button>
          </div>
        </fieldset>
      </form>}
      <p aria-live="polite">{message}</p>
    </details>
    {risk.limits && <RiskProfiles risk={risk} limits={risk.limits} />}
    {risk.limits && <VersionHistory risk={risk} limits={risk.limits} />}
    {risk.limits && <IndividualLimits risk={risk} limits={risk.limits} />}
  </>;
}

export function ScenarioLibrary({ outcomes, load, markets }: {
  markets: ScenarioMarket[];
  outcomes: Map<string, Result>; load(choices: Map<string, Result>): void;
}) {
  const path = root + '/scenarios';
  const [revision, reload] = useState(0);
  const result = useRead<Saved[]>(path, revision);
  const [name, setName] = useState('');
  const [remove, confirm] = useState('');
  const [message, tell] = useState('');
  const [busy, setBusy] = useState(false);
  async function change(id?: string) {
    setBusy(true);
    tell('');
    try {
      if (id) await post(path + '/' + id + '/delete');
      else await post(path, { name: name.trim(), choices: Object.fromEntries(outcomes) });
      tell(id ? 'Scenario deleted.' : 'Scenario saved.');
      if (!id) setName('');
      confirm('');
    } catch {
      tell(id ? 'Could not confirm deletion.' : 'Check the name, ten-scenario limit and your current holdings before retrying.');
    } finally {
      reload(n => n + 1);
      setBusy(false);
    }
  }
  return <>
    {!!markets.length && <StressTest markets={markets} draft={outcomes} saved={result.error ? undefined : result.value} />}
    <details className="alert-controls scenario-library">
      <summary>Saved scenarios</summary>
      <p>Save up to ten sets of outcomes. Loading uses current shares and payouts. A changed set of eligible markets makes a scenario unavailable.</p>
      {result.error ? <p>Saved scenarios unavailable. Retrying…</p> : !result.value ? <p>Loading scenarios…</p> :
        <fieldset disabled={busy}>
          {outcomes.size > 0 && <form onSubmit={e => { e.preventDefault(); void change(); }}>
            <label>Scenario name<input required maxLength={48} value={name} onChange={e => { setName(e.target.value); tell(''); }} /></label>
            <button className="primary" disabled={!name.trim() || result.value.length >= 10}>Save scenario</button>
          </form>}
          {!result.value.length && <p>No saved scenarios yet.</p>}
          {result.value.map(item => {
            const entries = Object.entries(item.choices);
            const canLoad = compatible(item, outcomes);
            return <article key={item.id}>
              <strong>{item.name}</strong>
              <p>{entries.length} {entries.length === 1 ? 'market' : 'markets'}{!canLoad && ' · Holdings changed'}</p>
              <div className="list-pills">
                <button disabled={!canLoad} onClick={() => {
                  load(new Map(entries));
                  tell('Loaded ' + item.name + ' using current holdings.');
                  confirm('');
                }}>Load scenario</button>
                {remove === item.id ? <>
                  <button onClick={() => void change(item.id)}>Confirm deletion</button>
                  <button onClick={() => confirm('')}>Keep scenario</button>
                </> : <button onClick={() => confirm(item.id)}>Delete scenario</button>}
              </div>
            </article>;
          })}
        </fieldset>}
      <p aria-live="polite">{message}</p>
    </details>
  </>;
}
