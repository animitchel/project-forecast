import type { Limits } from './exposure';
import { differences } from './limitPlans';
import { cell } from './watchAnalytics';

export type Version = {
  id: string; version: number; recordedAt: string; profileName: string | null;
  before: Limits | null; after: Limits | null;
};

export function snapshotLabel(change: Version) {
  return change.after ? 'After change' : 'Before deletion';
}

export function versionProfile(change: Version) {
  return {
    id: change.id,
    name: ['Version ' + change.version, change.profileName ?? 'Live limits', snapshotLabel(change), change.recordedAt].join(' · '),
    limits: change.after ?? change.before!,
  };
}

export function versionDiff(a: Version, b: Version) {
  const left = a.after ?? a.before!;
  const right = b.after ?? b.before!;
  const defaults = [['marketPercent', 'Market (%)'], ['categoryPercent', 'Category (%)'],
    ['totalShares', 'Total directional shares']] as const;
  return [
    ...defaults.flatMap(([field, label]) => left[field] === right[field] ? [] : [{
      scope: 'Default', label, from: String(left[field]), to: String(right[field]),
    }]),
    ...differences(left, right).map(({ key, label, from, to }) => ({
      scope: key.split('/')[0]!, label, from, to,
    })),
  ];
}

export function versionCsv(a: Version, b: Version) {
  const lines: string[] = [];
  function row(...fields: (string | number)[]) {
    lines.push(fields.map(cell).join(','));
  }
  row('Selection', 'Version', 'Target', 'Recorded UTC', 'Snapshot');
  row('A', a.version, a.profileName ?? 'Live limits', a.recordedAt, snapshotLabel(a));
  row('B', b.version, b.profileName ?? 'Live limits', b.recordedAt, snapshotLabel(b));
  row('Scope', 'Setting', 'A', 'B');
  const changes = versionDiff(a, b);
  if (!changes.length) row('No differences');
  for (const c of changes) row(c.scope, c.label, c.from, c.to);
  return lines.join('\r\n') + '\r\n';
}
