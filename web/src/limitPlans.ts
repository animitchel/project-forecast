import type { Analysis, Limits, Rule } from './exposure';

export const templates = [
  { name: 'Earlier alerts', marketPercent: 20, categoryPercent: 40 },
  { name: 'Moderate alerts', marketPercent: 35, categoryPercent: 60 },
  { name: 'Higher thresholds', marketPercent: 50, categoryPercent: 80 },
];

export type Target = Pick<Rule, 'scope' | 'subject' | 'label'>;
export const ruleKey = (r: Target) => r.scope + '/' + r.subject;

export function bulkLimits(current: Limits, selected: Target[], percent: number | null): Limits {
  const rules = new Map(current.rules?.map(r => [ruleKey(r), r]));
  for (const target of selected) {
    const key = ruleKey(target);
    const existing = rules.get(key);
    if (!existing && percent === null) continue;
    const prefs = existing ?? rules.get(target.scope + '/');
    rules.set(key, { ...target, percentLimit: percent,
      notifyBreach: prefs?.notifyBreach ?? true, notifyRecovery: prefs?.notifyRecovery ?? true });
  }
  return { ...current, rules: [...rules.values()] };
}

export function recommend(analysis: Analysis, margin: number) {
  const { total, rows, categories } = analysis;
  if (!total) return null;
  const extra = BigInt(margin);
  function threshold(amounts: bigint[]) {
    const peak = amounts.reduce((largest, n) => n > largest ? n : largest, 0n);
    return Math.min(100, Number((peak * 100n + total - 1n) / total + extra));
  }
  const shares = (total * (100n + extra) + 99n) / 100n;
  return { marketPercent: threshold(rows.map(r => r.directional)),
    categoryPercent: threshold([...categories.values()]),
    totalShares: Number(shares > 1000000000n ? 1000000000n : shares) };
}

export function describeRule(rule?: Rule) {
  if (!rule) return 'Use defaults';
  const limit = rule.percentLimit === null ? 'Default threshold' : rule.percentLimit ? rule.percentLimit + '%' : 'Off';
  return limit + ' · Breach ' + (rule.notifyBreach ? 'on' : 'muted') + ' · Recovery ' + (rule.notifyRecovery ? 'on' : 'muted');
}

export function differences(current: Limits, next: Limits) {
  const before = new Map(current.rules?.map(r => [ruleKey(r), r]));
  const after = new Map(next.rules?.map(r => [ruleKey(r), r]));
  return [...new Map([...before, ...after])].flatMap(([key, r]) => {
    const from = describeRule(before.get(key)), to = describeRule(after.get(key));
    return from === to ? [] : [{ key, label: r.label, from, to }];
  });
}
