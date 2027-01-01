import type { Change } from './VersionSearch';
import { actions } from './versionActions';
import { cell } from './watchAnalytics';

type Membership = {
  member: Pick<Change, 'version' | 'recordedAt' | 'action' | 'profileName'>;
  left: boolean; right: boolean;
};
export type Snapshot = { leftName: string; rightName: string; rows: Membership[] };
export const groups = ['All', 'Shared', 'A only', 'B only', 'Differences'] as const;
export type Group = typeof groups[number];

export function compareCollections(snapshot: Snapshot, swap: boolean) {
  const a = swap ? snapshot.rightName : snapshot.leftName;
  const b = swap ? snapshot.leftName : snapshot.rightName;
  const rows = snapshot.rows.map(({ member, left, right }) => {
    const inA = swap ? right : left;
    const inB = swap ? left : right;
    return { ...member, inA, inB, membership: inA && inB ? 'Shared' : inA ? 'A only' : 'B only' };
  });
  const shared = rows.filter(r => r.inA && r.inB).length;
  const onlyA = rows.filter(r => !r.inB).length;
  const onlyB = rows.length - shared - onlyA;
  const counts = { All: rows.length, Shared: shared, 'A only': onlyA, 'B only': onlyB, Differences: onlyA + onlyB };
  function matching(group: Group) {
    if (group === 'All') return rows;
    return rows.filter(r => group === 'Differences' ? r.membership !== 'Shared' : r.membership === group);
  }
  return { a, b, counts, matching, totalA: shared + onlyA, totalB: shared + onlyB };
}

export function collectionCsv(view: ReturnType<typeof compareCollections>, differences: boolean, names: boolean) {
  const lines: string[] = [];
  function row(...fields: (string | number)[]) {
    lines.push(fields.map(cell).join(','));
  }
  row('Collection comparison', differences ? 'Differences only' : 'All versions');
  row('Collection', 'Name', 'Members', 'Unique to collection');
  row('A', names ? view.a : '', view.totalA, view.counts['A only']);
  row('B', names ? view.b : '', view.totalB, view.counts['B only']);
  row('Shared', view.counts.Shared, 'Distinct versions', view.counts.All);
  row('Version', 'Recorded UTC', 'Action', 'Target', 'In A', 'In B', 'Membership');
  for (const r of view.matching(differences ? 'Differences' : 'All')) {
    row(r.version, r.recordedAt, actions[r.action], r.profileName ?? 'Live limits',
      r.inA ? 'Yes' : 'No', r.inB ? 'Yes' : 'No', r.membership);
  }
  return lines.join('\r\n') + '\r\n';
}
