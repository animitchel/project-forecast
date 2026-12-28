import type { Market } from './api';

const sentences = new Intl.Segmenter('en', { granularity: 'sentence' });
const words = (text: string) => new Set(text.toLowerCase().match(/[\p{L}\d]{4,}/gu) ?? []);

// Select a whole source sentence. Avoid detaching a qualification from its preceding statement.
export function keySentence(text: string, subject: string) {
  const parts = Array.from(sentences.segment(text), part => part.segment.trim()).filter(Boolean);
  const keywords = words(subject);
  let best = '', high = -1;
  for (let i = 0; i < parts.length; i++) {
    const sentence = parts[i]!;
    if (i && /^(it|they|this|these|those|he|she|but|however|instead|yet|that)\b/i.test(sentence)) continue;
    const overlap = [...words(sentence)].filter(w => keywords.has(w)).length;
    const score = overlap * 2 + Number(/\d/.test(sentence)) + Number(i === 0);
    if (score > high) {
      const next = parts[i + 1];
      best = next && /^(but|however|instead|yet)\b/i.test(next) ? sentence + ' ' + next : sentence;
      high = score;
    }
  }
  return best || text;
}

export function lagosDay(ms: number) {
  return Math.floor((ms + 3600000) / 86400000);
}

export function pressure(fills: number, buys: bigint, total: bigint) {
  if (fills < 5 || total <= 0n) return 'Too few fills for a direction';
  if (buys * 5n > total * 3n) return 'Buying pressure';
  if ((total - buys) * 5n > total * 3n) return 'Selling pressure';
  return 'Mixed activity';
}

export function relatedMarkets(current: Market, markets: Market[], watched: string[], now: number) {
  const seen = new Set([current.id]);
  return markets.filter(m => {
    if (seen.has(m.id) || m.category !== current.category || m.status !== 'OPEN' || !(Date.parse(m.closesAt) > now))
      return false;
    seen.add(m.id);
    return true;
  }).sort((a, b) => Number(watched.includes(b.id)) - Number(watched.includes(a.id))
    || Date.parse(a.closesAt) - Date.parse(b.closesAt) || a.id.localeCompare(b.id)).slice(0, 3);
}
