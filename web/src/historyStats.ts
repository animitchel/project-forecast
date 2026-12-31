import type { ReportRow } from './historyReport';
import { ruleKey } from './limitPlans';

const lagos = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Africa/Lagos', year: 'numeric', month: '2-digit', day: '2-digit',
});
const defaults = [['marketPercent', 'Market default'], ['categoryPercent', 'Category default'],
  ['totalShares', 'Total directional shares']] as const;

export function historyAnalytics(rows: ReportRow[]) {
  const days = new Map<string, ReportRow[]>();
  const edits = new Map<string, { key: string; label: string; versions: number[] }>();
  const rollbacks = rows.filter(r => r.action === 'ROLLBACK');
  const live = rows.filter(r => r.profileName === null).length;
  // Report rows arrive newest first. Use the latest stored label for each stable key.
  for (const row of rows) {
    const day = lagos.format(new Date(row.recordedAt));
    if (!days.has(day)) days.set(day, []);
    days.get(day)!.push(row);
    const { before, after } = row;
    if (!before || !after) continue;
    function count(key: string, label: string) {
      if (!edits.has(key)) edits.set(key, { key, label, versions: [] });
      edits.get(key)!.versions.push(row.version);
    }
    for (const [key, label] of defaults) {
      if (before[key] !== after[key]) count(key, label);
    }
    const previous = new Map(before.rules?.map(r => [ruleKey(r), r]));
    const next = new Map(after.rules?.map(r => [ruleKey(r), r]));
    for (const [key, rule] of new Map([...previous, ...next])) {
      if ((previous.get(key)?.percentLimit ?? null) !== (next.get(key)?.percentLimit ?? null)) {
        count(key, (rule.scope === 'CATEGORY' ? 'Category' : 'Market') + ' · ' + rule.label);
      }
    }
  }
  return { live, saved: rows.length - live, rollbacks,
    days: [...days].sort(([a], [b]) => b.localeCompare(a)),
    ranking: [...edits.values()].sort((a, b) => b.versions.length - a.versions.length || a.key.localeCompare(b.key)) };
}
