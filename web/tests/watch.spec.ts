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
