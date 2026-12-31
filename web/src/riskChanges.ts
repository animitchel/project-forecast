import type { RiskDay } from './riskReview';
import { cell } from './watchAnalytics';

const abs = (n: bigint) => n < 0n ? -n : n;
const side = (n: bigint) => n > 0n ? 'YES' : n < 0n ? 'NO' : 'None';

function contribution(label: string, category: string, start: bigint, end: bigint, market: boolean) {
  const before = abs(start), after = abs(end);
  return { label, category, before, after, change: after - before,
    fromSide: market ? side(start) : '', toSide: market ? side(end) : '' };
}

function rank(a: ReturnType<typeof contribution>, b: ReturnType<typeof contribution>) {
  const difference = abs(b.change) - abs(a.change);
  return difference === 0n ? a.label.localeCompare(b.label) : difference > 0n ? 1 : -1;
}

export function compareExposure(from: RiskDay, to: RiskDay) {
  const left = new Map(from.markets.map(m => [m.marketId, m]));
  const right = new Map(to.markets.map(m => [m.marketId, m]));
  const groups = new Map<string, { start: bigint; end: bigint }>();
  const markets = [];
  let increases = 0n, decreases = 0n;
  for (const [id, m] of new Map([...left, ...right])) {
    const row = contribution(m.question, m.category, BigInt(left.get(id)?.net ?? 0), BigInt(right.get(id)?.net ?? 0), true);
    markets.push(row);
    const group = groups.get(m.category) ?? { start: 0n, end: 0n };
    group.start += row.before;
    group.end += row.after;
    groups.set(m.category, group);
    if (row.change > 0n) increases += row.change;
    else decreases -= row.change;
  }
  const categories = Array.from(groups, ([name, g]) => contribution(name, name, g.start, g.end, false));
  return { from, to, increases, decreases, net: increases - decreases,
    markets: markets.sort(rank), categories: categories.sort(rank) };
}

export function changesCsv(data: ReturnType<typeof compareExposure>, partial: boolean) {
  const lines: string[] = [];
  function row(...fields: (string | bigint)[]) {
    lines.push(fields.map(cell).join(','));
  }
  row('Directional shares', 'Start WAT', 'End WAT', 'End period', 'Before', 'After', 'Net change');
  row('Portfolio', data.from.day, data.to.day, partial ? 'Partial' : 'Day end',
    data.from.directional, data.to.directional, data.net);
  row('Group', 'Category', 'Market', 'Start side', 'End side', 'Before', 'After', 'Change');
  for (const item of data.categories) row('Category', item.category, '', '', '', item.before, item.after, item.change);
  for (const item of data.markets) row('Market', item.category, item.label, item.fromSide, item.toSide,
    item.before, item.after, item.change);
  return lines.join('\r\n') + '\r\n';
}
