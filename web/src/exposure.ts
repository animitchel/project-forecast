import type { Market, Outcome, Position, Side } from './api';

export type Result = 'YES' | 'NO' | 'VOID';
export type Payouts = Record<Result, bigint>;
export function payouts(yes: bigint, no: bigint, win: bigint, refund: bigint): Payouts {
  return { YES: yes * win, NO: no * win, VOID: (yes + no) * refund };
}

type Holding = Omit<Position, 'cost' | 'acquired' | 'bidValue'>;
export type DraftOrder = { market: Pick<Market, 'id' | 'category' | 'question'>; outcome: Outcome; side: Side };

export function projectFill(positions: Position[], { market, outcome, side }: DraftOrder, shares: number) {
  if (!Number.isSafeInteger(shares) || shares < 1) return null;
  if (side === 'SELL') {
    const held = positions.find(p => p.marketId === market.id && p.outcome === outcome);
    if (!held || !Number.isSafeInteger(held.available) || held.available < shares) return null;
    return exposure(positions.map(p => p === held ? { ...p, available: p.available - shares } : p));
  }
  // Use a separate lot so even large holdings are added as exact integers.
  return exposure([...positions, {
    marketId: market.id, category: market.category, question: market.question, outcome,
    available: shares, reserved: 0, winningPayout: null, voidPayout: null, finalized: false,
  }]);
}

export function exposure(positions: Holding[]) {
  const holdings = new Map<string, { source: Holding; yes: bigint; no: bigint }>();
  let reserved = 0n;
  for (const p of positions) {
    if (![p.available, p.reserved].every(n => Number.isSafeInteger(n) && n >= 0)) return null;
    const row = holdings.get(p.marketId) ?? { source: p, yes: 0n, no: 0n };
    const shares = BigInt(p.available) + BigInt(p.reserved);
    reserved += BigInt(p.reserved);
    if (p.outcome === 'YES') row.yes += shares;
    else row.no += shares;
    holdings.set(p.marketId, row);
  }
  const categories = new Map<string, bigint>();
  let pairs = 0n, total = 0n;
  const rows = [...holdings.values()].map(({ source, yes, no }) => {
    const { category, winningPayout, voidPayout, finalized } = source;
    const matched = yes < no ? yes : no;
    const directional = yes + no - 2n * matched;
    pairs += matched;
    total += directional;
    categories.set(category, (categories.get(category) ?? 0n) + directional);
    const values = !finalized && winningPayout != null && voidPayout != null
      ? payouts(yes, no, BigInt(winningPayout), BigInt(voidPayout)) : null;
    return { ...source, yes, no, matched, directional, values };
  }).sort((a, b) => a.directional === b.directional ? a.marketId.localeCompare(b.marketId)
    : a.directional > b.directional ? -1 : 1);
  return { rows, total, pairs, reserved, categories };
}

export function simulate(values: Payouts[], outcomes: Result[]) {
  let low = 0n, high = 0n, selected = 0n;
  values.forEach((p, i) => {
    const amounts = [p.YES, p.NO, p.VOID];
    low += amounts.reduce((a, b) => a < b ? a : b);
    high += amounts.reduce((a, b) => a > b ? a : b);
    selected += p[outcomes[i] ?? 'VOID'];
  });
  return { low, high, selected };
}

export type Rule = {
  scope: 'MARKET' | 'CATEGORY' | 'TOTAL'; subject: string; label: string;
  percentLimit: number | null; notifyBreach: boolean; notifyRecovery: boolean;
};
export type Limits = { marketPercent: number; categoryPercent: number; totalShares: number; rules?: Rule[] };
export type Analysis = NonNullable<ReturnType<typeof exposure>>;

export function diversity(amounts: bigint[]) {
  const positive = amounts.filter(value => value > 0n);
  const total = positive.reduce((sum, value) => sum + value, 0n);
  if (!total) return null;
  const squares = positive.reduce((sum, value) => sum + value * value, 0n);
  const hundredths = (100n * total * total + squares / 2n) / squares;
  return { count: positive.length, effective: hundredths / 100n + '.' + String(hundredths % 100n).padStart(2, '0') };
}

export function warnings(analysis: Analysis, limits: Limits) {
  return [...limitWarnings(analysis, limits).values()];
}

type DirectionalHoldings = Pick<Analysis, 'categories' | 'total'> & {
  rows: Pick<Analysis['rows'][number], 'marketId' | 'question' | 'directional'>[];
};

export function limitWarnings({ rows, categories, total }: DirectionalHoldings, limits: Limits) {
  const active = new Map<string, string>();
  if (total === 0n) return active;
  const fmt = (value: bigint) => value.toLocaleString('en');
  if (limits.totalShares && total >= BigInt(limits.totalShares)) {
    active.set('total', fmt(total) + ' directional shares · limit ' + limits.totalShares.toLocaleString('en'));
  }
  function check(key: string, label: string, amount: bigint, threshold: number) {
    if (threshold && amount * 100n >= total * BigInt(threshold)) {
      active.set(key, label + ' · ' + fmt(amount) + ' of ' + fmt(total) + ' directional shares · limit ' + threshold + '%');
    }
  }
  const custom = new Map(limits.rules?.map(r => [r.scope + '/' + r.subject, r.percentLimit]));
  for (const [name, count] of categories) check('category/' + name, name, count,
    custom.get('CATEGORY/' + name) ?? limits.categoryPercent);
  for (const row of rows) check('market/' + row.marketId, row.question, row.directional,
    custom.get('MARKET/' + row.marketId) ?? limits.marketPercent);
  return active;
}
