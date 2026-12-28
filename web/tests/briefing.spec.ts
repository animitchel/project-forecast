import { expect, test } from '@playwright/test';
import { keySentence, lagosDay, pressure, relatedMarkets } from '../src/intelligence';
import { buildBrief } from '../src/DailyBrief';
import { stories } from '../src/NigeriaStories';
import type { Market } from '../src/api';

test('brief selects complete source sentences, keeps qualifications and distinguishes Lagos days', () => {
  const text = 'Fixtures were published. The next qualifier is on 5 June. However, the date may change.';
  expect(keySentence(text, 'Qualifier')).toBe('The next qualifier is on 5 June. However, the date may change.');
  expect(keySentence('Index closed at 123.45 points. It fell slightly.', 'Index')).toBe('Index closed at 123.45 points.');
  const midnight = Date.parse('2026-12-28T23:00:00Z');
  expect(lagosDay(midnight)).toBe(lagosDay(midnight - 1) + 1);
  const questions = ['mpc-309', 'afcon-27'].map(id => ({
    ...stories.get(id)!, id, cutoff: '2027-01-01T00:00:00Z',
  }));
  const reports = questions.map(q => ({ events: [q.id], headline: q.title, publisher: q.source, url: q.url,
    summary: q.context, insight: 'Test', date: '2026-12-28' }));
  const ranked = (now: number) => buildBrief([...reports, reports[0]!], questions, ['mpc-309'], ['SPORTS'], now);
  expect(ranked(midnight - 1)[0]).toMatchObject({ topic: 'Interest rates', fresh: true });
  expect(ranked(midnight)[0]).toMatchObject({ topic: 'Interest rates', fresh: false });
  expect(ranked(midnight)[0]?.coverage).toHaveLength(1);
  expect(buildBrief([], questions, [], [], midnight)).toHaveLength(0);
  expect(buildBrief([{ ...reports[0]!, publishAt: '2026-12-29T01:00:00Z' }], questions, [], [], midnight)).toHaveLength(0);
});

test('sentiment requires five fills and a strict volume majority over 60 percent', () => {
  expect(pressure(4, 100n, 100n)).toContain('Too few');
  expect(pressure(5, 60n, 100n)).toBe('Mixed activity');
  expect(pressure(5, 40n, 100n)).toBe('Mixed activity');
  expect(pressure(5, 39n, 100n)).toBe('Selling pressure');
  expect(pressure(5, 60000000000000001n, 100000000000000000n)).toBe('Buying pressure');
});

test('recommendations prioritise watched open peers and exclude expired, duplicate and unrelated markets', () => {
  const market: Market = { id: 'current', category: 'SPORTS', question: 'Fixture', closesAt: '2027-01-01',
    status: 'OPEN', openedAt: null, automatic: false, volume: 0, yesAsk: null, noAsk: null };
  const peer = { ...market, id: 'peer' };
  const rows: Market[] = [market, peer, peer, { ...market, id: 'saved', closesAt: '2027-02-01' },
    { ...market, id: 'closed', status: 'CLOSED' }, { ...market, id: 'late', closesAt: '2026-12-27' },
    { ...market, id: 'other', category: 'POLITICS' }];
  expect(relatedMarkets(market, rows, ['saved'], Date.parse('2026-12-28')).map(m => m.id)).toEqual(['saved', 'peer']);
});
