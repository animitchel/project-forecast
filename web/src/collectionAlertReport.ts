import { cell } from './watchAnalytics';

export type AlertRow = { timeWat: string; undo: boolean; added: number; removed: number; unread: boolean };

export function collectionAlertCsv(rows: AlertRow[], daily: boolean) {
  const lines: (string | number)[][] = [];
  if (daily) {
    lines.push(['Date WAT', 'Alerts', 'Unread', 'Cleared', 'Edits', 'Undos', 'Additions', 'Removals']);
    const days = new Map<string, AlertRow[]>();
    for (const row of rows) {
      const day = row.timeWat.slice(0, 10);
      const events = days.get(day) ?? [];
      events.push(row);
      days.set(day, events);
    }
    for (const day of [...days.keys()].sort().reverse()) {
      const events = days.get(day)!;
      const unread = events.filter(e => e.unread).length;
      const undos = events.filter(e => e.undo).length;
      lines.push([day, events.length, unread, events.length - unread, events.length - undos, undos,
        events.reduce((sum, e) => sum + e.added, 0), events.reduce((sum, e) => sum + e.removed, 0)]);
    }
  } else {
    lines.push(['Time WAT', 'Status', 'Action', 'Additions', 'Removals']);
    for (const row of rows) {
      lines.push([row.timeWat, row.unread ? 'Unread' : 'Cleared', row.undo ? 'Undo' : 'Edit', row.added, row.removed]);
    }
  }
  return lines.map(row => row.map(cell).join(',')).join('\r\n') + '\r\n';
}
