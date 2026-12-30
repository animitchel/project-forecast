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
