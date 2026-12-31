import type { Market } from './api';

export type Sample = { at: string; yes: number | null; no: number | null; volume: string; seriesStart: boolean };
export type Side = 'yes' | 'no';
type Point = { at: number; price: number };

export function series(samples: Sample[], side: Side, since: number, until = Infinity) {
  const rows = samples.filter(s => Date.parse(s.at) >= since && Date.parse(s.at) < until);
  const lines: Point[][] = [];
  const quotes: number[] = [];
  let line: Point[] = [];
  let previous: Sample | undefined;
  let traded: bigint | undefined;
  let largest: number | undefined;
  for (const row of rows) {
    const price = row[side];
    if (previous && !row.seriesStart) {
      const difference = BigInt(row.volume) - BigInt(previous.volume);
      if (difference >= 0n) traded = (traded ?? 0n) + difference;
    }
    previous = row;
    if (row.seriesStart || price === null) line = [];
    if (price === null) continue;
    const prior = line.at(-1);
    if (prior) largest = Math.max(largest ?? 0, Math.abs(price - prior.price));
    if (!line.length) lines.push(line);
    line.push({ at: Date.parse(row.at), price });
    quotes.push(price);
  }
  const first = rows[0], last = rows.at(-1);
  const net = rows.length >= 2 && quotes.length === rows.length && lines.length === 1
    ? quotes.at(-1)! - quotes[0]! : undefined;
  quotes.sort((a, b) => a - b);
  const median = quotes.length
    ? (quotes[Math.floor((quotes.length - 1) / 2)]! + quotes[Math.floor(quotes.length / 2)]!) / 2 : undefined;
  return { lines, rows, first, last, traded, count: quotes.length, median, largest, net,
    low: quotes[0], high: quotes.at(-1) };
}

export function periods(samples: Sample[], side: Side, hours: number, now: number) {
  const span = hours * 3600000;
  const since = hours ? now - span : 0;
  return {
    current: series(samples, side, since, now + 1),
    previous: hours ? series(samples, side, since - span, since) : undefined,
  };
}

export function suggestions(catalogue: Market[], saved: string[], selected: Market[], topics: string[], now: number) {
  const seen = new Set(saved);
  const counts = new Map<string, number>();
  for (const m of selected) counts.set(m.category, (counts.get(m.category) ?? 0) + 1);
  return catalogue.flatMap(market => {
    const count = counts.get(market.category) ?? 0;
    const topic = topics.includes(market.category);
    if ((!count && !topic) || seen.has(market.id) || market.status !== 'OPEN' || !(Date.parse(market.closesAt) > now))
      return [];
    seen.add(market.id);
    return [{ market, topic, count }];
  }).sort((a, b) => Number(b.topic) - Number(a.topic) || b.count - a.count
    || Date.parse(a.market.closesAt) - Date.parse(b.market.closesAt)
    || a.market.id.localeCompare(b.market.id)).slice(0, 3);
}

export function cell(value: string | number | bigint | undefined) {
  let text = String(value ?? '').replace(/[\r\n\t]+/g, ' ');
  if (typeof value === 'string' && /^[\s\p{Cf}\p{Cc}]*[=+@＝＋＠－-]/u.test(text)) text = "'" + text;
  return '"' + text.replaceAll('"', '""') + '"';
}

export function reportCsv(markets: Market[], records: Record<string, Sample[]>, hours: number, now: number) {
  const header = ['Market ID', 'Question', 'Category', 'Cutoff UTC', 'Report UTC', 'Window hours', 'Period',
    'Outcome', 'First sample UTC', 'Last sample UTC', 'Samples', 'Quotes', 'Low cr', 'Median cr', 'High cr',
    'Net change cr', 'Largest absolute move cr', 'Observed shares'];
  const lines = [header.map(cell).join(',')];
  for (const m of markets) {
    if (!Object.hasOwn(records, m.id)) throw new Error('Watchlist changed');
    for (const side of ['yes', 'no'] as const) {
      const { current, previous } = periods(records[m.id]!, side, hours, now);
      for (const stats of [current, previous]) {
        if (!stats) continue;
        lines.push([m.id, m.question, m.category, new Date(m.closesAt).toISOString(), new Date(now).toISOString(),
          hours || 'All retained', stats === current ? 'Current' : 'Previous', side.toUpperCase(),
          stats.first && new Date(stats.first.at).toISOString(), stats.last && new Date(stats.last.at).toISOString(),
          stats.rows.length, stats.count, stats.low, stats.median, stats.high, stats.net, stats.largest, stats.traded]
          .map(cell).join(','));
      }
    }
  }
  return lines.join('\r\n') + '\r\n';
}

// Each line is an uninterrupted run of numeric quotes. Match sampler timestamps
// before differencing so both changes cover the same interval.
export function correlation(left: Point[][], right: Point[][]) {
  function index(lines: Point[][]) {
    const points = new Map<number, { price: number; segment: number }>();
    lines.forEach((line, segment) => line.forEach(({ at, price }) => points.set(at, { price, segment })));
    return points;
  }
  const a = index(left), b = index(right);
  const times = [...a.keys()].filter(at => b.has(at)).sort((x, y) => x - y);
  let n = 0, x = 0, y = 0, xx = 0, yy = 0, xy = 0;
  for (let i = 1; i < times.length; i++) {
    const before = times[i - 1]!, after = times[i]!;
    const a0 = a.get(before)!, a1 = a.get(after)!, b0 = b.get(before)!, b1 = b.get(after)!;
    if (a0.segment !== a1.segment || b0.segment !== b1.segment) continue;
    const dx = a1.price - a0.price, dy = b1.price - b0.price;
    n++;
    x += dx;
    y += dy;
    xx += dx * dx;
    yy += dy * dy;
    xy += dx * dy;
  }
  const denominator = Math.sqrt((n * xx - x * x) * (n * yy - y * y));
  return { pairs: n, value: n >= 5 && denominator > 0 ? (n * xy - x * y) / denominator : null };
}
