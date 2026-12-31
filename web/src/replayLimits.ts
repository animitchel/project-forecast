import { limitWarnings, type Limits } from './exposure';
import { templates } from './limitPlans';
import type { RiskDay } from './riskReview';
import { cell } from './watchAnalytics';

export type Profile = { id: string; name: string; limits: Limits };
export type ComparisonSnapshot = { asOf: string; current: Limits; saved: Profile[]; history: RiskDay[] };

export function profileOptions({ current, saved }: ComparisonSnapshot): Profile[] {
  return [
    { id: 'current', name: 'Current limits', limits: current },
    ...saved.map(p => ({ ...p, name: 'Saved · ' + p.name })),
    ...templates.map((t, i) => ({ id: 'template-' + i, name: 'Template · ' + t.name,
      limits: { ...current, marketPercent: t.marketPercent, categoryPercent: t.categoryPercent } })),
  ];
}

function holdings(day: RiskDay) {
  const categories = new Map<string, bigint>();
  const rows = day.markets.map(m => {
    const net = BigInt(m.net);
    const directional = net < 0n ? -net : net;
    categories.set(m.category, (categories.get(m.category) ?? 0n) + directional);
    return { marketId: m.marketId, question: m.question, directional };
  });
  return { rows, categories, total: BigInt(day.directional) };
}

export function replay(profile: Profile, history: RiskDay[], span: number) {
  const affected = new Map<string, { first: string; text: string; count: number }>();
  let previous = new Set<string>();
  let crossings = 0;
  const days = history.slice(-span).map((day, index) => {
    const warnings = limitWarnings(holdings(day), profile.limits);
    const hits = [...warnings].map(([key, text]) => {
      const item = affected.get(key) ?? { first: day.day, text, count: 0 };
      item.count++;
      affected.set(key, item);
      const state = !index ? 'At start' : previous.has(key) ? 'Continuing' : 'New crossing';
      if (state === 'New crossing') crossings++;
      return { key, text, state };
    });
    previous = new Set(warnings.keys());
    return { day: day.day, total: day.directional, hits };
  });
  return { profile, days, crossings, affected, distinct: affected.size, daysAtLimit: days.filter(d => d.hits.length).length };
}

type Replay = ReturnType<typeof replay>;

export function hitOverlap(a: Replay['days'][number], b: Replay['days'][number]) {
  const keys = new Set(a.hits.map(h => h.key));
  const shared = b.hits.filter(h => keys.has(h.key)).length;
  return { onlyA: a.hits.length - shared, shared, onlyB: b.hits.length - shared };
}

export function comparisonCsv(asOf: string, a: Replay, b: Replay) {
  const lines: string[] = [];
  function row(...values: (string | number)[]) {
    lines.push(values.map(cell).join(','));
  }
  row('Hypothetical daily limits', 'Snapshot UTC', asOf, 'Calendar', 'Africa/Lagos');
  row('Profile', 'Name', 'Market %', 'Category %', 'Total shares', 'Days at limit', 'Distinct limits', 'New crossings');
  const profiles = [['A', a], ['B', b]] as const;
  for (const [letter, result] of profiles) {
    const p = result.profile;
    row(letter, p.name, p.limits.marketPercent, p.limits.categoryPercent, p.limits.totalShares,
      result.daysAtLimit, result.distinct, result.crossings);
  }
  row('Profile', 'Scope', 'Subject', 'Individual threshold % (zero disables)');
  for (const [letter, result] of profiles) {
    for (const r of result.profile.limits.rules ?? []) {
      if (r.subject) row(letter, r.scope, r.label, r.percentLimit ?? 'Default');
    }
  }
  row('Day WAT', 'Period', 'Directional shares', 'A limits met', 'B limits met', 'A only', 'Both', 'B only');
  a.days.forEach((d, i) => {
    const other = b.days[i]!;
    const { onlyA, shared, onlyB } = hitOverlap(d, other);
    row(d.day, i === a.days.length - 1 ? 'Partial' : 'Day end',
      d.total, d.hits.length, other.hits.length, onlyA, shared, onlyB);
  });
  row('Profile', 'Day WAT', 'Scope', 'State', 'Observed exposure and threshold');
  for (const [letter, result] of profiles) {
    for (const d of result.days) {
      for (const hit of d.hits) row(letter, d.day, hit.key.split('/')[0]!, hit.state, hit.text);
    }
  }
  return lines.join('\r\n') + '\r\n';
}
