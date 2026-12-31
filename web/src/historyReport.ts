import { differences } from './limitPlans';
import { cell } from './watchAnalytics';
import type { Change } from './VersionSearch';

export type ReportRow = Pick<Change, 'version' | 'recordedAt' | 'profileName' | 'action' | 'sourceVersion' |
  'sourceSide' | 'before' | 'after'>;

export function historyCsv(rows: ReportRow[]) {
  const lines: string[] = [];
  const empty = { marketPercent: 0, categoryPercent: 0, totalShares: 0 };
  function line(...fields: (string | number | undefined)[]) {
    lines.push(fields.map(cell).join(','));
  }
  line('Version', 'Recorded UTC', 'Target', 'Action', 'Source version', 'Source side',
    'Scope', 'Setting', 'Before', 'After');
  for (const r of rows) {
    const prefix = [r.version, r.recordedAt, r.profileName ?? 'Live limits', r.action,
      r.sourceVersion ?? '', r.sourceSide ?? ''];
    const defaults = [['marketPercent', 'Market %'], ['categoryPercent', 'Category %'],
      ['totalShares', 'Total shares']] as const;
    const start = lines.length;
    for (const [field, label] of defaults) {
      const from = r.before?.[field], to = r.after?.[field];
      if (from !== to) line(...prefix, 'Default', label, from, to);
    }
    for (const d of differences(r.before ?? empty, r.after ?? empty)) {
      line(...prefix, d.key.split('/')[0], d.label, r.before ? d.from : '', r.after ? d.to : '');
    }
    if (lines.length === start) line(...prefix, '', 'No threshold changes', '', '');
  }
  return lines.join('\r\n') + '\r\n';
}
