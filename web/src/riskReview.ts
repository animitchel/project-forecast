import type { Position } from './api';
import { exposure, warnings, type Result, type Payouts, type Limits } from './exposure';
import { cell } from './watchAnalytics';

export type ScenarioMarket = { marketId: string; category: string; question: string; values: Payouts };
export type Saved = { id: string; name: string; choices: Record<string, Result> };
export type MarketNet = { marketId: string; question: string; category: string; net: string };
export type RiskDay = { markets: MarketNet[]; day: string; directional: string; largestMarket: string; largestCategory: string };
export type Report = { asOf: string; positions: Position[]; limits: Limits; history: RiskDay[]; scenarios: Saved[] };
export type StressCase = { id: string; name: string; choices: Map<string, Result> };

export function compatible(item: Saved, outcomes: Map<string, Result>) {
  const ids = Object.keys(item.choices);
  return ids.length === outcomes.size && ids.every(id => outcomes.has(id));
}

export function stressCases(markets: ScenarioMarket[], draft: Map<string, Result>, saved: Saved[]): StressCase[] {
  const options: Result[] = ['YES', 'NO', 'VOID'];
  function extreme(high: boolean) {
    return new Map(markets.map(m => [m.marketId, options.reduce((best, r) =>
      (high ? m.values[r] > m.values[best] : m.values[r] < m.values[best]) ? r : best)]));
  }
  return [
    { id: 'draft', name: 'Current simulation', choices: draft },
    { id: 'low', name: 'Lowest payouts', choices: extreme(false) },
    { id: 'high', name: 'Highest payouts', choices: extreme(true) },
    ...options.map(result => ({ id: result, name: 'All ' + result,
      choices: new Map(markets.map(m => [m.marketId, result])) })),
    ...saved.filter(item => compatible(item, draft)).map(item => ({
      id: item.id, name: 'Saved · ' + item.name, choices: new Map(Object.entries(item.choices)),
    })),
  ];
}

export function evaluate(markets: ScenarioMarket[], choices: Map<string, Result>, category = '', draft = choices) {
  const rows = markets.map(m => {
    const outcome = (category && category !== m.category ? draft : choices).get(m.marketId)!;
    return { outcome, amount: m.values[outcome] };
  });
  return { rows, total: rows.reduce((sum, row) => sum + row.amount, 0n) };
}

export function weight(amount: string, total: string) {
  if (BigInt(total) === 0n) return '—';
  const tenths = BigInt(amount) * 1000n / BigInt(total);
  return tenths / 10n + '.' + tenths % 10n + '%';
}

export function riskCsv(report: Report) {
  const data = exposure(report.positions);
  if (!data) throw new Error('Invalid quantities');
  const lines: string[] = [];
  function row(...fields: (string | number | bigint | undefined)[]) {
    lines.push(fields.map(cell).join(','));
  }
  row('Portfolio risk report', 'Virtual credits', 'Snapshot UTC', new Date(report.asOf).toISOString());
  row('Directional shares', data.total, 'Pairs', data.pairs, 'Reserved shares', data.reserved);
  row('Limits (zero disables)', 'Market %', 'Category %', 'Directional shares');
  row('Configured', report.limits.marketPercent, report.limits.categoryPercent, report.limits.totalShares);
  if (report.limits.rules?.length) {
    row('Scope', 'Applies to', 'Threshold (%)', 'Breach notifications', 'Recovery notifications');
    for (const r of report.limits.rules) row(r.scope, r.subject ? r.label : 'Default',
      r.percentLimit ?? 'Portfolio default', r.notifyBreach ? 'On' : 'Off', r.notifyRecovery ? 'On' : 'Off');
  }
  for (const alert of warnings(data, report.limits)) row('Active warning', alert);
  row();
  row('Market', 'Category', 'YES held', 'NO held', 'Pairs', 'Directional shares', 'Simulation eligibility');
  for (const m of data.rows) row(m.question, m.category, m.yes, m.no, m.matched, m.directional,
    m.values ? 'Included' : m.finalized ? 'Final decision' : 'Missing terms');
  row();
  row('Day WAT', 'Period', 'Directional shares', 'Largest market share', 'Largest category share');
  for (const d of report.history) row(d.day, d === report.history.at(-1) ? 'Partial' : 'Day end', d.directional,
    weight(d.largestMarket, d.directional), weight(d.largestCategory, d.directional));
  row();
  row('Stress case', 'Gross payout (credits)', 'Difference vs all VOID (credits)', 'Eligible markets');
  const markets = data.rows.flatMap(m => m.values ? [{ ...m, values: m.values }] : []);
  const baseline = new Map<string, Result>(markets.map(m => [m.marketId, 'VOID']));
  const base = evaluate(markets, baseline).total;
  if (markets.length) {
    for (const test of stressCases(markets, baseline, report.scenarios).slice(1)) {
      const value = evaluate(markets, test.choices).total;
      row(test.name, value, value - base, markets.length);
    }
  } else row('No eligible holdings');
  for (const item of report.scenarios) {
    if (!compatible(item, baseline)) row('Saved · ' + item.name, 'Holdings changed');
  }
  row('Independent hypothetical outcomes. No further fills. Costs and previous sales excluded.');
  return lines.join('\r\n') + '\r\n';
}
