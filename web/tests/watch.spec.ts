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
