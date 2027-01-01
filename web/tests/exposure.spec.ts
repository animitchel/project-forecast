import { collectionAlertCsv } from '../src/collectionAlertReport';
import { compareCollections, collectionCsv } from '../src/collectionReport';
import { historyAnalytics } from '../src/historyStats';
import { historyCsv } from '../src/historyReport';
import { versionDiff, versionCsv, versionProfile } from '../src/versionDiff';
import { comparisonCsv, hitOverlap, profileOptions, replay } from '../src/replayLimits';
import { bulkLimits, recommend, differences } from '../src/limitPlans';
import { changesCsv, compareExposure } from '../src/riskChanges';
import { stressCases, evaluate, riskCsv, weight } from '../src/riskReview';
import { test, expect } from '@playwright/test';
import { exposure, payouts, simulate, diversity, warnings, projectFill, limitWarnings } from '../src/exposure';
import type { Position } from '../src/api';

const yes: Position = { marketId: 'cup', question: 'Cup?', category: 'SPORTS', outcome: 'YES',
  available: 3, reserved: 2, cost: null, acquired: null, bidValue: null, winningPayout: 100,
  voidPayout: 50, finalized: false };

test('reserved shares count once and opposing shares offset only within a market', () => {
  const data = exposure([yes, { ...yes, outcome: 'NO', available: 1, reserved: 1 },
    { ...yes, marketId: 'award', category: 'ENTERTAINMENT', outcome: 'NO', available: 3, reserved: 0 }])!;
  expect(data).toMatchObject({ total: 6n, pairs: 2n, reserved: 3n });
  expect(data.categories.get('SPORTS')).toBe(3n);
  expect(data.rows.find(m => m.marketId === 'cup')?.values).toEqual({ YES: 500n, NO: 200n, VOID: 350n });
  expect(exposure([yes, { ...yes, outcome: 'NO' }])?.total).toBe(0n);
  expect(exposure([])?.rows).toEqual([]);
});

test('payouts preserve exact integers, exclude unavailable terms and respect finality', () => {
  expect(exposure([{ ...yes, winningPayout: null }])?.rows[0]?.values).toBeNull();
  expect(exposure([{ ...yes, finalized: true }])?.rows[0]?.values).toBeNull();
  expect(exposure([{ ...yes, available: Number.MAX_SAFE_INTEGER + 1 }])).toBeNull();
  const big = payouts(9007199254740993n, 0n, 100n, 50n);
  expect(big.YES).toBe(900719925474099300n);
  const positions = [payouts(3n, 1n, 100n, 50n), payouts(0n, 2n, 100n, 50n)];
  expect(simulate(positions, ['NO', 'NO'])).toEqual({ selected: 300n, low: 100n, high: 500n });
  expect(simulate(positions, ['YES', 'VOID']).selected).toBe(400n);
});

test('effective counts reflect concentration and handle large or fully paired portfolios', () => {
  expect(diversity([])).toBeNull();
  expect(diversity([0n, 0n])).toBeNull();
  expect(diversity([0n, 4n, 4n])).toEqual({ count: 2, effective: '2.00' });
  expect(diversity([3n, 1n])).toEqual({ count: 2, effective: '1.60' });
  expect(diversity([9007199254740993n, 9007199254740993n])?.effective).toBe('2.00');
});

test('personal warnings apply inclusive thresholds and clear with offsetting holdings', () => {
  const other = { ...yes, marketId: 'second', question: 'Second?' };
  const limits = { marketPercent: 50, categoryPercent: 100, totalShares: 10 };
  const holdings = exposure([yes, other])!;
  expect(warnings(holdings, limits)).toHaveLength(4);
  expect(warnings(holdings, { marketPercent: 51, categoryPercent: 0, totalShares: 11 })).toEqual([]);
  expect(warnings(exposure([yes, { ...yes, outcome: 'NO' }])!, limits)).toEqual([]);
  expect(warnings(holdings, { marketPercent: 0, categoryPercent: 0, totalShares: 0 })).toEqual([]);
});

test('stress cases use independent extremes and preserve choices outside the category', () => {
  const markets = [
    { ...yes, values: payouts(9007199254740993n, 0n, 100n, 50n) },
    { ...yes, marketId: 'rate', category: 'ECONOMICS', values: payouts(0n, 4n, 100n, 50n) },
  ];
  const draft = new Map<string, 'VOID'>([['cup', 'VOID'], ['rate', 'VOID']]);
  const cases = stressCases(markets, draft, [
    { id: 'a', name: 'A', choices: { cup: 'NO', rate: 'NO' } },
    { id: 'b', name: 'B', choices: { cup: 'YES', stale: 'NO' } },
  ]);
  const total = (id: string, scope = '') => evaluate(markets, cases.find(c => c.id === id)!.choices, scope, draft).total;
  expect(total('low')).toBe(0n);
  expect(total('high')).toBe(900719925474099700n);
  expect(total('YES')).toBe(900719925474099300n);
  expect(total('a')).toBe(400n);
  expect(total('low', 'SPORTS')).toBe(200n);
  expect(cases.some(c => c.id === 'b')).toBe(false);
  expect(draft.get('cup')).toBe('VOID');
});

test('risk CSV protects spreadsheet cells and distinguishes missing terms and stale scenarios', () => {
  const csv = riskCsv({ asOf: '2026-01-01T00:00:00Z', limits: { marketPercent: 0, categoryPercent: 0, totalShares: 5 },
    positions: [yes, { ...yes, marketId: 'other', question: '=1', voidPayout: null }],
    history: [{ markets: [], day: '2026-01-01', directional: '10', largestMarket: '5', largestCategory: '10' }],
    scenarios: [{ name: 'Old', id: 'old', choices: { other: 'YES' } }] });
  expect(csv).toContain("'=1");
  expect(csv).toContain('Missing terms');
  expect(csv).toContain('"Saved · Old","Holdings changed"');
  expect(csv).toContain('"Lowest payouts","0","-250","1"');
  expect(csv).toContain('"Partial","10","50.0%","100.0%"');
  expect(weight('0', '0')).toBe('—');
});

test('exposure changes reconcile across side reversals, exits and new positions', () => {
  const market = (marketId: string, net: string, category = 'SPORTS') =>
    ({ marketId, question: '=' + marketId, net, category });
  const big = '9007199254740993';
  const from = { day: '2026-01-01', directional: '9007199254740995', largestMarket: big,
    largestCategory: big, markets: [market('old', big), market('flip', '-2', 'POLITICS')] };
  const to = { day: '2026-01-03', directional: '9', largestMarket: '4', largestCategory: '7',
    markets: [market('flip', '2', 'POLITICS'), market('first', '4'), market('second', '-3')] };
  const data = compareExposure(from, to);
  expect(data).toMatchObject({ increases: 7n, decreases: BigInt(big), net: -9007199254740986n });
  for (const rows of [data.markets, data.categories]) {
    expect(rows.reduce((sum, r) => sum + r.change, 0n)).toBe(BigInt(to.directional) - BigInt(from.directional));
  }
  expect(data.categories[0]).toMatchObject({ category: 'SPORTS', after: 7n });
  expect(data.markets.at(-1)).toMatchObject({ fromSide: 'NO', toSide: 'YES', change: 0n });
  const csv = changesCsv(data, true);
  expect(csv).toContain('"2026-01-01","2026-01-03","Partial"');
  expect(csv).toContain("'=flip");
  expect(changesCsv(data, false)).toContain('"Day end"');
});

const cup = { id: yes.marketId, category: yes.category, question: yes.question };

test('buy projections pair then reverse exposure, preserving reservations and exact large quantities', () => {
  const buy = { market: cup, side: 'BUY', outcome: 'NO' } as const;
  const held = [{ ...yes }];
  expect(projectFill(held, buy, 5)).toMatchObject({ total: 0n, pairs: 5n, reserved: 2n });
  const reversed = projectFill(held, buy, 7)!;
  expect(reversed.rows[0]).toMatchObject({ yes: 5n, no: 7n, directional: 2n });
  expect(held).toEqual([yes]);
  const large = [{ ...yes, available: Number.MAX_SAFE_INTEGER }];
  expect(projectFill(large, { ...buy, outcome: 'YES' }, 10)?.total).toBe(9007199254741003n);
  expect(projectFill(held, buy, 1.5)).toBeNull();
});

test('sell projections unpair holdings and cannot spend reserved shares', () => {
  const sell = { market: cup, side: 'SELL', outcome: 'NO' } as const;
  const held: Position[] = [yes, { ...yes, outcome: 'NO' }];
  expect(projectFill(held, sell, 3)).toMatchObject({ total: 3n, pairs: 2n, reserved: 4n });
  expect(projectFill(held, sell, 4)).toBeNull();
  expect(projectFill([yes], sell, 1)).toBeNull();
  expect(held[1]?.available).toBe(3);
});

test('limits track unaffected markets by ID when the portfolio denominator changes', () => {
  const held = [yes, { ...yes, marketId: 'second', category: 'ECONOMICS' }];
  const limits = { marketPercent: 100, categoryPercent: 50, totalShares: 10 };
  const current = exposure(held)!;
  const projected = projectFill(held, { market: cup, side: 'BUY', outcome: 'NO' }, 5)!;
  expect([...limitWarnings(current, limits).keys()]).toEqual(['total', 'category/SPORTS', 'category/ECONOMICS']);
  expect([...limitWarnings(projected, limits).keys()]).toEqual(['category/ECONOMICS', 'market/second']);
  expect(diversity([...current.categories.values()])?.effective).toBe('2.00');
  expect(diversity([...projected.categories.values()])?.effective).toBe('1.00');
});

test('individual rules apply equally to current and projected exposure, including zero and inherited limits', () => {
  const second = { ...yes, marketId: 'other', category: 'ECONOMICS' };
  const limits = { marketPercent: 50, categoryPercent: 70, totalShares: 0, rules: [
    { scope: 'MARKET' as const, subject: 'cup', label: 'Cup?', percentLimit: 0, notifyBreach: true, notifyRecovery: true },
    { scope: 'CATEGORY' as const, subject: 'SPORTS', label: 'Sports', percentLimit: 50, notifyBreach: false, notifyRecovery: false },
    { scope: 'MARKET' as const, subject: 'other', label: 'Other', percentLimit: null, notifyBreach: false, notifyRecovery: true },
  ] };
  const held = [yes, second];
  expect([...limitWarnings(exposure(held)!, limits).keys()]).toEqual(['category/SPORTS', 'market/other']);
  const next = projectFill(held, { market: cup, side: 'BUY', outcome: 'YES' }, 5)!;
  expect([...limitWarnings(next, limits).keys()]).toEqual(['category/SPORTS']);
  expect([...limitWarnings(next, { ...limits, rules: [] }).keys()]).toEqual(['market/cup']);
});

test('recommendations use rounded-up weights and share counts with explicit caps', () => {
  expect(recommend(exposure([])!, 10)).toBeNull();
  expect(recommend(exposure([yes, { ...yes, outcome: 'NO' }])!, 5)).toBeNull();
  const spread = exposure([yes, { ...yes, marketId: 'other', reserved: 0 }])!;
  expect(recommend(spread, 10)).toEqual({ marketPercent: 73, categoryPercent: 100, totalShares: 9 });
  expect(recommend(exposure([{ ...yes, available: Number.MAX_SAFE_INTEGER }])!, 20)?.totalShares).toBe(1000000000);
});

test('bulk editing preserves unrelated overrides and inherited notification settings', () => {
  const defaults = { marketPercent: 40, categoryPercent: 50, totalShares: 25 };
  const muted = { scope: 'MARKET' as const, subject: '', label: 'MARKET', percentLimit: null,
    notifyBreach: false, notifyRecovery: true };
  const sports = { scope: 'CATEGORY' as const, subject: 'SPORTS', label: 'Sports', percentLimit: 20,
    notifyBreach: true, notifyRecovery: false };
  const current = { ...defaults, rules: [muted, sports] };
  const changed = bulkLimits(current, [{ scope: 'MARKET', subject: 'cup', label: 'Cup?' }, sports], 0);
  expect(changed.rules).toEqual([muted, { ...sports, percentLimit: 0 },
    { ...muted, subject: 'cup', label: 'Cup?', percentLimit: 0 }]);
  expect(differences(current, changed)).toHaveLength(2);
  expect(current.rules[1]?.percentLimit).toBe(20);
  expect(bulkLimits(changed, [sports], null).rules?.[1]?.percentLimit).toBeNull();
});

test('profile replay distinguishes initial, continuous and recurring limits within each window', () => {
  const current = { marketPercent: 50, categoryPercent: 0, totalShares: 1, rules: [
    { scope: 'MARKET' as const, subject: 'cup', label: '=Cup', percentLimit: 0, notifyBreach: true, notifyRecovery: true },
    { scope: 'CATEGORY' as const, subject: 'SPORTS', label: 'Sports', percentLimit: 100, notifyBreach: false, notifyRecovery: false },
  ] };
  const history = [1, 0, 1, 1, 0, 1, 1, 1].map((n, i) => ({
    day: '2026-01-0' + (i + 1), directional: String(n), largestMarket: String(n), largestCategory: String(n),
    markets: n ? [{ marketId: 'cup', question: '=Cup', category: 'SPORTS', net: '-1' }] : [],
  }));
  const profile = { id: 'saved', name: '=Profile', limits: current };
  const a = replay(profile, history, 30);
  expect(a).toMatchObject({ daysAtLimit: 6, distinct: 2, crossings: 4 });
  expect(a.days[0]?.hits.map(h => h.state)).toEqual(['At start', 'At start']);
  expect(a.days[3]?.hits[0]?.state).toBe('Continuing');
  expect(a.affected.get('category/SPORTS')?.count).toBe(6);
  const week = replay(profile, history, 7);
  expect(week.days).toHaveLength(7);
  expect(week.days[1]?.hits[0]?.state).toBe('New crossing');
  const b = replay({ ...profile, limits: { ...current, rules: [] } }, history, 30);
  expect(hitOverlap(a.days[0]!, b.days[0]!)).toEqual({ onlyA: 1, shared: 1, onlyB: 1 });
  expect(hitOverlap(a.days[0]!, a.days[0]!)).toEqual({ onlyA: 0, shared: 2, onlyB: 0 });
  expect(hitOverlap(a.days[0]!, a.days[1]!)).toEqual({ onlyA: 2, shared: 0, onlyB: 0 });
  const csv = comparisonCsv('2026-01-08T12:00:00Z', a, b);
  expect(csv).toContain("'=Profile");
  expect(csv).toContain("'=Cup");
  expect(csv).toContain('"2026-01-08","Partial","1","2","2"');
  expect(profileOptions({ asOf: '', current, saved: [], history })[1]?.limits.rules).toEqual(current.rules);
  expect(replay(profile, [], 7).daysAtLimit).toBe(0);
});

test('historical comparisons retain exact opposite exposures in separate markets', () => {
  const history = [{ day: '2026-01-01', directional: '18014398509481985', largestMarket: '9007199254740993',
    largestCategory: '18014398509481985', markets: [
      { marketId: 'x', category: 'SPORTS', question: 'X', net: '-9007199254740993' },
      { marketId: 'y', category: 'SPORTS', question: 'Y', net: '9007199254740992' },
    ] }];
  const limits = { marketPercent: 50, categoryPercent: 100, totalShares: 0 };
  const result = replay({ id: 'x', name: 'Exact', limits }, history, 7);
  expect([...result.affected.keys()]).toEqual(['category/SPORTS', 'market/x']);
});

test('version differences preserve direction, deleted settings and spreadsheet safety', () => {
  const rule = { scope: 'MARKET' as const, subject: 'cup', label: '=Cup', percentLimit: 10,
    notifyBreach: true, notifyRecovery: true };
  const limits = { marketPercent: 20, categoryPercent: 30, totalShares: 9, rules: [rule] };
  const a = { id: 'a', version: 1, profileName: '=Private', recordedAt: '2026-01-01T00:00:00Z', before: limits, after: null };
  const b = { ...a, id: 'b', version: 2, profileName: null, after: { ...limits, totalShares: 0,
    rules: [{ ...rule, notifyRecovery: false }] } };
  expect(versionProfile(a).limits).toEqual(limits);
  expect(versionProfile(a).name).toContain('Version 1 · =Private · Before deletion');
  expect(versionProfile(b).limits.totalShares).toBe(0);
  const rows = versionDiff(a, b);
  expect(rows).toHaveLength(2);
  expect(rows[0]).toMatchObject({ from: '9', to: '0' });
  expect(rows[1]?.to).toContain('Recovery muted');
  const csv = versionCsv(a, b);
  expect(csv).toContain("'=Private");
  expect(csv).toContain("'=Cup");
  expect(csv).toContain('Before deletion');
  expect(csv).not.toContain('trader_id');
  expect(versionCsv(b, a)).toContain('"Total directional shares","0","9"');
  expect(versionCsv(a, { ...b, after: limits })).toContain('No differences');
  expect(versionDiff(a, { ...b, after: { ...limits, rules: [] } })[0]?.to).toBe('Use defaults');
});

test('history CSV quotes labels, omits private data and preserves zero and absent settings', () => {
  const limits = { marketPercent: 0, categoryPercent: 5, totalShares: 1 };
  const entry = { version: 7, recordedAt: '2026-12-01T12:00:00Z', profileName: '=Name,"A"',
    action: 'CREATE' as const, sourceVersion: null, sourceSide: null, before: null, after: limits,
    annotation: { note: 'private note', tags: 'private tag' } };
  const csv = historyCsv([entry, { ...entry, version: 8, action: 'DELETE', before: limits, after: null }]);
  expect(csv).toContain("'=Name,\"\"A\"\"");
  expect(csv).toContain('"Market %","","0"');
  expect(csv).toContain('"Market %","0",""');
  expect(csv).not.toContain('private');
});

test('history activity separates Lagos days, lifecycle events, notification edits and threshold changes', () => {
  const rule = { scope: 'MARKET' as const, label: 'Cup', subject: 'cup', percentLimit: 0,
    notifyBreach: true, notifyRecovery: true };
  const limits = { marketPercent: 30, categoryPercent: 0, totalShares: 6, rules: [rule] };
  const row = { version: 14, action: 'ROLLBACK' as const, recordedAt: '2026-12-01T23:00:00Z',
    profileName: null, sourceSide: 'before', sourceVersion: 3, before: limits,
    after: { ...limits, marketPercent: 0, rules: [] } };
  const older = { ...row, recordedAt: '2026-12-01T22:59:59Z', sourceSide: null, sourceVersion: null,
    profileName: 'Archive' };
  const result = historyAnalytics([row,
    { ...older, version: 13, action: 'DELETE', after: null },
    { ...older, version: 12, action: 'CREATE', before: null },
    { ...older, version: 11, action: 'RULE', after: { ...limits, rules: [{ ...rule, notifyRecovery: false }] } },
    ...Array.from({ length: 10 }, (_, i) => ({ ...older, version: 10 - i, action: 'UPDATE' as const,
      after: { ...limits, rules: [{ ...rule, label: 'Older label', percentLimit: 9 }] } })),
  ]);
  expect(result.days.map(([day, rows]) => [day, rows.length])).toEqual([['2026-12-02', 1], ['2026-12-01', 13]]);
  expect(result.live).toBe(1);
  expect(result.saved).toBe(13);
  expect(result.rollbacks).toEqual([row]);
  expect(result.ranking.map(e => [e.key, e.versions.length])).toEqual([['MARKET/cup', 11], ['marketPercent', 1]]);
  expect(result.ranking[0]?.label).toContain('Cup');
  expect(historyAnalytics([]).days).toHaveLength(0);
});

test('collection reports keep shared members once and respect orientation and name privacy', () => {
  const member = { version: 12, action: 'CREATE' as const, recordedAt: '2026-12-15T00:00:00Z', profileName: '=Finals' };
  const snapshot = { leftName: '=West', rightName: 'East', rows: [
    { left: true, right: true, member },
    { left: true, right: false, member: { ...member, version: 11 } },
    { left: false, right: true, member: { ...member, version: 10 } },
  ] };
  const view = compareCollections(snapshot, false);
  expect(view.counts).toEqual({ All: 3, Shared: 1, 'A only': 1, 'B only': 1, Differences: 2 });
  expect(view.matching('A only')[0]?.version).toBe(11);
  const full = collectionCsv(view, false, false);
  expect(full).not.toContain('West');
  expect(full).toContain("'=Finals");
  expect(full.match(/"12",/g)).toHaveLength(1);
  const swapped = compareCollections(snapshot, true);
  expect(swapped.matching('A only')[0]?.version).toBe(10);
  const delta = collectionCsv(swapped, true, true);
  expect(delta).toContain("'=West");
  expect(delta).not.toContain('"12",');
  expect(delta).toContain('"No","Yes","B only"');
  expect(compareCollections({ ...snapshot, rows: [] }, false).counts.All).toBe(0);
  expect(compareCollections({ ...snapshot, rows: snapshot.rows.slice(1) }, false).counts.Shared).toBe(0);
});

test('alert reports group active Lagos dates, count mixed edits once and omit private fields', () => {
  const rows = [
    { timeWat: '2026-12-21 00:00:00', unread: true, undo: true, added: 2, removed: 1, name: 'Private', entry: 12345 },
    { timeWat: '2026-12-20 23:59:59', unread: false, undo: false, added: 1, removed: 0 },
    { timeWat: '2026-12-20 12:00:00', unread: true, undo: false, added: 0, removed: 3 },
  ];
  const daily = collectionAlertCsv(rows, true);
  expect(daily.trim().split('\r\n').slice(1)).toEqual([
    '"2026-12-21","1","1","0","0","1","2","1"',
    '"2026-12-20","2","1","1","2","0","1","3"',
  ]);
  const detail = collectionAlertCsv(rows, false);
  expect(detail).toContain('"2026-12-21 00:00:00","Unread","Undo","2","1"');
  expect(detail + daily).not.toMatch(/Private|12345/);
});
