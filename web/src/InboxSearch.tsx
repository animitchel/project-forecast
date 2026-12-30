import { alertGroups, deliveryIssue } from './AlertGroups';
import type { Notice } from './Notifications';

export const initialFilters = {
  query: '', show: 'All', market: '', status: 'Any', priority: 'Any', period: 'Any time', delivery: 'Any',
};
type Filters = typeof initialFilters;
type Change = (filters: Filters) => void;

const windows: Record<string, number> = { 'Last hour': 1, 'Last 24 hours': 24, 'Last 7 days': 168 };

export function hasFilters(filters: Filters) {
  return (Object.keys(initialFilters) as (keyof Filters)[]).some(key => filters[key] !== initialFilters[key]);
}

export function searchAlerts(items: Notice[], filters: Filters, now: number) {
  const { query, show, market, status, priority, period, delivery } = filters;
  const words = query.trim().toLowerCase().split(/\s+/);
  const hours = windows[period];
  return items.filter(n => {
    if (market && n.market.id !== market) return false;
    if (hours && (n.at < now - hours * 3600000 || n.at > now)) return false;
    if (show !== 'All' && !['Unread', 'Snoozed', 'High priority'].includes(show) && !n.kinds.includes(show)) return false;
    if ((show === 'Unread' || status === 'Unread') && (n.read || n.until)) return false;
    if ((show === 'Snoozed' || status === 'Snoozed') && !n.until) return false;
    if (status === 'Read' && !n.read) return false;
    const high = (n.priority ?? 0) >= 2;
    if ((show === 'High priority' || priority === 'High') && !high) return false;
    if (priority === 'Standard' && high) return false;
    if (delivery === 'Pending' && !n.pending) return false;
    if (delivery === 'Needs attention' && !deliveryIssue(n)) return false;
    if (delivery === 'Accepted' && ![n.email, n.push].some(c => c?.state === 'Accepted')) return false;
    const text = [n.market.question, n.message, ...n.kinds].join(' ').toLowerCase();
    return words.every(word => text.includes(word));
  });
}

export function catchUp(items: Notice[]) {
  const unread = items.filter(n => !n.read && !n.until);
  const groups = alertGroups(unread, false);
  return {
    count: unread.length, markets: groups.length,
    high: unread.filter(n => (n.priority ?? 0) >= 2).length,
    targets: unread.filter(n => n.kinds.includes('Targets')).length,
    closing: unread.filter(n => n.kinds.includes('Closing')).length,
    highlights: groups.slice(0, 3).map(group => ({ lead: group[0]!, count: group.length })),
  };
}

export function CatchUp({ items, change }: { items: Notice[]; change: Change }) {
  const summary = catchUp(items);
  return <details className="alert-controls catch-up">
    <summary>Your catch-up · {summary.count ? summary.count + ' unread' : 'All caught up'}</summary>
    {!summary.count ? <p>No active unread alerts. Snoozed markets stay paused.</p> : <>
      <p>Across {summary.markets} {summary.markets === 1 ? 'market' : 'markets'} · {summary.high} high priority
        {' · '}{summary.targets} target {summary.targets === 1 ? 'alert' : 'alerts'}
        {' · '}{summary.closing} closing {summary.closing === 1 ? 'alert' : 'alerts'}</p>
      <p className="muted">Top unread alerts across your inbox, excluding snoozed markets. One alert can cover several updates.</p>
      {summary.highlights.map(({ lead, count }) => <div key={lead.market.id}>
        <strong>{lead.market.question}</strong>
        <p>{lead.message}</p>
        <button aria-label={'View ' + count + ' unread for ' + lead.market.question}
          onClick={() => change({ ...initialFilters, show: 'Unread', market: lead.market.id })}>
          View {count} unread
        </button>
      </div>)}
    </>}
  </details>;
}

export function InboxSearch({ items, filters, change, matches }: {
  items: Notice[]; filters: Filters; change: Change; matches: number;
}) {
  const markets = new Map(items.map(n => [n.market.id, n.market.question]));
  function select(label: string, key: keyof Filters, options: string[]) {
    return <label>{label}<select value={filters[key]} onChange={e => {
      const value = e.target.value;
      const next = { ...filters, [key]: value };
      if (key === 'show' && ['Unread', 'Snoozed'].includes(value)) next.status = 'Any';
      if (key === 'show' && value === 'High priority') next.priority = 'Any';
      change(next);
    }}>{options.map(option => <option key={option}>{option}</option>)}</select></label>;
  }
  const advanced = [filters.market, filters.status, filters.priority, filters.period, filters.delivery]
    .filter(value => value && value !== 'Any' && value !== 'Any time').length;
  return <>
    <div className="alert-options">
      <label>Search notifications<input type="search" maxLength={160} value={filters.query}
        placeholder="Market, message or type" onChange={e => change({ ...filters, query: e.target.value })} /></label>
      {select('Show notifications', 'show', ['All', 'Unread', 'Prices', 'Closing', 'Trades', 'Targets', 'High priority', 'Snoozed'])}
    </div>
    <details className="alert-controls">
      <summary>Advanced filters{advanced > 0 && ' · ' + advanced + ' active'}</summary>
      <div className="alert-options">
        <label>Alert market<select value={filters.market} onChange={e => change({ ...filters, market: e.target.value })}>
          <option value="">All markets</option>
          {filters.market && !markets.has(filters.market) && <option value={filters.market}>Market no longer in inbox</option>}
          {[...markets].map(([id, question]) => <option key={id} value={id}>{question}</option>)}
        </select></label>
        {!['Unread', 'Snoozed'].includes(filters.show) && select('Alert status', 'status', ['Any', 'Unread', 'Read', 'Snoozed'])}
        {filters.show !== 'High priority' && select('Alert priority', 'priority', ['Any', 'High', 'Standard'])}
        {select('Time range', 'period', ['Any time', ...Object.keys(windows)])}
        {select('Delivery status', 'delivery', ['Any', 'Pending', 'Accepted', 'Needs attention'])}
      </div>
      <p className="muted">Delivery matches either email or push. Accepted means a service accepted the request.</p>
    </details>
    {hasFilters(filters) && <div className="list-pills">
      <span role="status">{matches} of {items.length} alerts match</span>
      <button onClick={() => change(initialFilters)}>Reset filters</button>
    </div>}
  </>;
}
