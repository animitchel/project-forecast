import { correlation, series, periods, suggestions, reportCsv } from '../src/watchAnalytics';
import { dashboard, observe } from '../src/WatchDashboard';
import { catchUp, initialFilters, searchAlerts } from '../src/InboxSearch';
import { alertGroups } from '../src/AlertGroups';
import { test, expect } from '@playwright/test';
import { priceChanges, defaults } from '../src/WatchRules';
import type { Market } from '../src/api';

test('market overrides respect outcome, direction, inclusive minimum, missing quotes and mute', () => {
  const start: Market = { id: 'cup', question: 'Cup?', category: 'SPORTS', volume: 0, yesAsk: 50, noAsk: 48,
    automatic: true, openedAt: null, closesAt: '2027-02-01', status: 'OPEN' };
  const end = { ...start, yesAsk: 54, noAsk: 43 };
  const rule = { ...defaults, movement: 4, direction: 'Rise' };
  expect(priceChanges(start, end, rule, 10)).toEqual(['YES ask 50 → 54']);
  expect(priceChanges(start, end, { ...rule, direction: 'Fall' }, 1)).toEqual(['NO ask 48 → 43']);
  expect(priceChanges(start, end, { ...rule, movement: 5 }, 1)).toEqual([]);
  expect(priceChanges(start, end, { ...rule, outcome: 'NO' }, 1)).toEqual([]);
  expect(priceChanges(start, end, { ...rule, muted: true }, 1)).toEqual([]);
  expect(priceChanges(start, end, { ...defaults, movement: 0 }, 1)).toEqual([]);
  expect(priceChanges({ ...start, yesAsk: null }, end, { ...rule, movement: 1 }, 1)).toEqual([]);
});

test('market groups preserve priority and newest first breaks timestamp ties without rounding ids', () => {
  const first = { id: '9007199254740992', at: 1000, market: { id: 'a', question: 'Cup?' },
    message: 'Closing', read: false, kinds: ['Closing'], priority: 3 };
  const second = { ...first, id: '9007199254740993', priority: 0, message: 'Trade', kinds: ['Trades'] };
  expect(alertGroups([first, second], false)).toEqual([[first, second]]);
  expect(alertGroups([first, second], true)).toEqual([[second], [first]]);
  expect(alertGroups([{...first, id: '9'}, {...second, id: '10'}], true)[0]?.[0]?.id).toBe('10');
});

test('inbox search combines words and filters on one alert, including the time boundary', () => {
  const now = Date.parse('2026-12-30T14:00:00Z');
  const entry = { market: { id: 'cup', question: 'Cup final?' }, message: 'YES ask 41 → 45',
    at: now - 3600000, priority: 2, kinds: ['Prices', 'Targets'], read: false, pending: true,
    push: { state: 'Accepted', attempts: 1, changed: null, next: null } };
  const filters = { ...initialFilters, query: '  FINAL   yes targets ', show: 'Prices', market: 'cup',
    period: 'Last hour', status: 'Unread', priority: 'High', delivery: 'Accepted' };
  const paused = { ...entry, until: '2026-12-30T15:00:00Z' };
  const rows = [entry, paused, { ...entry, at: entry.at - 1 }, { ...entry, read: true },
    { ...entry, priority: 1 }, { ...entry, message: 'NO ask' }, { ...entry, market: { ...entry.market, id: 'other' } }];
  expect(searchAlerts(rows, filters, now)).toEqual([entry]);
  expect(searchAlerts(rows, { ...filters, status: 'Snoozed', delivery: 'Pending' }, now)).toEqual([paused]);
  expect(searchAlerts(rows, { ...filters, delivery: 'Needs attention' }, now)).toEqual([]);
  expect(searchAlerts(rows, initialFilters, now)).toEqual(rows);
});

test('catch-up preserves inbox ranking and highlights three distinct active unread markets', () => {
  const items = ['a', 'b', 'c', 'd'].map(id => ({ market: { id, question: id }, message: id,
    at: 1, priority: 1, kinds: ['Trades'], read: false }));
  const lead = { ...items[0]!, priority: 3, kinds: ['Closing', 'Targets'] };
  const summary = catchUp([{ ...lead, read: true }, { ...lead, until: 'later' }, lead, ...items]);
  expect(summary).toMatchObject({ count: 5, markets: 4, closing: 1, targets: 1, high: 1 });
  expect(summary.highlights.map(h => h.lead.market.id)).toEqual(['a', 'b', 'c']);
  expect(summary.highlights[0]).toEqual({ lead, count: 2 });
  expect(catchUp([]).count).toBe(0);
});

const startTime = Date.parse('2026-12-31T22:00:00Z');
function fixture(id: string, hours: number): Market {
  return { id, question: id, status: 'OPEN', category: 'SPORTS', automatic: false,
    openedAt: null, closesAt: new Date(startTime + hours * 3600000).toISOString(),
    yesAsk: 50, noAsk: 48, volume: 100 };
}

test('dashboard ranks observed moves, respects filtered markets and expires cutoffs', () => {
  const markets = [fixture('later', 48), fixture('day', 24), fixture('first', 1), fixture('now', 0),
    { ...fixture('closed', 2), status: 'CLOSED' as const }, fixture('unsaved', 1), fixture('second', 2)];
  const watched = markets.map(m => m.id).filter(id => id !== 'unsaved');
  const initial = observe(new Map(), markets, watched);
  expect(dashboard(markets, initial, startTime)).toMatchObject({ count: 4, soon: 3, shares: 0, movers: [] });
  const next = markets.map(m => ({ ...m, volume: 103, yesAsk: 54, noAsk: m.id === 'later' ? 42 : null }));
  const trends = observe(initial, next, watched);
  const view = dashboard(next, trends, startTime);
  expect(view.cutoffs.map(r => r.market.id)).toEqual(['first', 'second', 'day']);
  expect(view.movers.map(r => r.market.id)).toEqual(['later', 'first', 'second']);
  expect(view.shares).toBe(12);
  expect(dashboard(next.slice(0, 1), trends, startTime)).toMatchObject({ count: 1, shares: 3, soon: 0 });
  expect(dashboard(next, trends, startTime + 3600000).count).toBe(3);
});

test('watchlist observations are bounded and restart after gaps or removal', () => {
  const market = fixture('cup', 6);
  let trends = observe(new Map(), [market], ['cup']);
  for (let yesAsk = 51; yesAsk <= 65; yesAsk++) {
    trends = observe(trends, [{ ...market, yesAsk }], ['cup']);
  }
  expect(trends.get('cup')?.yes).toHaveLength(12);
  expect(trends.get('cup')?.no).toEqual([48]);
  const missing = observe(trends, [{ ...market, yesAsk: null, noAsk: 45 }], ['cup']);
  expect(missing.get('cup')).toMatchObject({ yes: [], no: [48, 45] });
  expect(observe(missing, [market], ['cup']).get('cup')?.yes).toEqual([50]);
  expect(observe(trends, [market], []).size).toBe(0);
  expect(observe(trends, [], ['cup']).size).toBe(0);
  expect(observe(trends, [{ ...market, status: 'CLOSED' }], ['cup']).size).toBe(0);
});

test('saved series preserve gaps, time windows and exact volume differences', () => {
  const samples = [51, null, 52, 50, 55].map((yes, i) => ({
    at: new Date(i * 1000).toISOString(), yes, no: 40 + i, seriesStart: i === 3,
    volume: String(9007199254740993n + BigInt(i)),
  }));
  const all = series(samples, 'yes', 0);
  expect(all.lines.map(line => line.map(p => p.price))).toEqual([[51], [52], [50, 55]]);
  expect(all.traded).toBe(3n);
  expect(series(samples, 'no', 1000).lines.map(line => line.length)).toEqual([2, 2]);
  expect(series(samples, 'no', 4000).traded).toBeUndefined();
  expect(series(samples, 'no', 5000).rows).toEqual([]);
});

test('analytics use adjacent windows and exclude discontinuities', () => {
  const hour = 3600000;
  const rows = [15, 30, 40, 47, 41, 80].map((yes, i) => ({
    at: new Date(i * hour).toISOString(), yes, no: null, seriesStart: i === 0,
    volume: String(9007199254740993n + BigInt(i)),
  }));
  const { current, previous } = periods(rows, 'yes', 2, hour * 4);
  expect(current).toMatchObject({ count: 3, low: 40, high: 47, median: 41, largest: 7, net: 1, traded: 2n });
  expect(previous).toMatchObject({ count: 2, median: 22.5, largest: 15, net: 15, traded: 1n });
  expect(periods(rows, 'no', 0, hour * 4).current).toMatchObject({ count: 0, net: undefined, median: undefined });
  const gap = series(rows.map((s, i) => ({ ...s, seriesStart: i === 2 })), 'yes', 0);
  expect(gap.net).toBeUndefined();
  expect(gap.traded).toBe(4n);
});

test('suggestions use explicit interests and saved categories within open unsaved markets', () => {
  const cup = fixture('cup', 10);
  const pick = { ...fixture('award', 48), category: 'ENTERTAINMENT' };
  const results = suggestions([cup, pick, pick, fixture('peer', 4), fixture('late', -2),
    { ...cup, id: 'closed', status: 'CLOSED' }, { ...cup, id: 'other', category: 'ECONOMICS' }],
  ['cup'], [cup], ['ENTERTAINMENT'], startTime);
  expect(results.map(r => r.market.id)).toEqual(['award', 'peer']);
  expect(results[0]?.topic).toBe(true);
  expect(results[1]?.count).toBe(1);
});

test('watchlist CSV excludes non-selected records and quotes spreadsheet text', () => {
  const cup = { ...fixture('cup', 3), question: '  =1+1,"Cup"\nfinal' };
  const csv = reportCsv([cup], { cup: [], excluded: [] }, 24, startTime);
  expect(csv.trim().split('\r\n')).toHaveLength(5);
  expect(csv).toContain('"\'  =1+1,""Cup"" final"');
  expect(csv).toContain('"Previous","NO"');
  expect(csv).not.toContain('excluded');
  expect(() => reportCsv([cup], {}, 0, startTime)).toThrow('Watchlist changed');
});

test('correlation compares aligned changes only and requires variation and five pairs', () => {
  const line = [40, 45, 42, 42, 48, 50].map((price, at) => ({ price, at }));
  const opposite = line.map(p => ({ ...p, price: 100 - p.price }));
  expect(correlation([line], [line])).toEqual({ pairs: 5, value: 1 });
  expect(correlation([line], [opposite])).toEqual({ pairs: 5, value: -1 });
  expect(correlation([line], [line.map(p => ({ ...p, price: 10 }))]).value).toBeNull();
  expect(correlation([line], [line.slice(0, 3), line.slice(3)])).toEqual({ pairs: 4, value: null });
  expect(correlation([line], [line.map(p => ({ ...p, at: p.at + 0.5 }))])).toEqual({ pairs: 0, value: null });
});
