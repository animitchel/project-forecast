import { date, useRead } from './read';

type Trading = { enrolled: number; orderingParticipants: number; filledParticipants: number; medianFirstFillSeconds: number | null;
  acceptedOrders: number; openOrders: number; filledOrders: number; cancelledOrders: number; fills: number; matchedShares: number };
type Support = { totalCases: number; openCases: number; closedCases: number; medianReplySeconds: number | null };
type Snapshot = { state: 'DISABLED' | 'NOT_STARTED' }
  | { state: 'AVAILABLE'; startsAt: string; endsAt: string; observedAt: string; trading: Trading; support: Support };

const number = new Intl.NumberFormat('en');
const decimal = new Intl.NumberFormat('en', { maximumFractionDigits: 2 });
const percent = new Intl.NumberFormat('en', { style: 'percent', maximumFractionDigits: 1 });

function elapsed(seconds: number | null) {
  if (seconds === null) return 'Not available';
  if (seconds < 60) return `${decimal.format(seconds)} s`;
  if (seconds < 3600) return `${decimal.format(seconds / 60)} min`;
  return `${decimal.format(seconds / 3600)} h`;
}

export function PilotMetricsView({ revision }: { revision: number }) {
  const read = useRead<Snapshot>('/staff/pilot/metrics', revision);
  const snapshot = read.value;
  return <section className="card stack" aria-labelledby="pilot-metrics">
    <h2 id="pilot-metrics" tabIndex={-1}>Rehearsal performance</h2>
    <p className="muted">Synthetic cohort only · read-only observations · not a release decision</p>
    {read.error ? <p className="error" role="alert">Performance snapshot unavailable. {read.error}</p>
      : !snapshot ? <p>Loading rehearsal metrics…</p>
      : snapshot.state !== 'AVAILABLE' ? <p>{snapshot.state === 'DISABLED'
        ? 'Rehearsal disabled.' : 'Start the rehearsal to view performance metrics.'}</p>
      : <>
        <p className="muted">Trading window: {date(snapshot.startsAt)} – {date(snapshot.endsAt)} · Observed {date(snapshot.observedAt)}</p>
        <MetricsTable title="Participation and liquidity" rows={[
          ['Enrolled participants', number.format(snapshot.trading.enrolled)],
          ['Participants placing orders', number.format(snapshot.trading.orderingParticipants)],
          ['Participants completing a fill', number.format(snapshot.trading.filledParticipants)],
          ['Participants without a fill', number.format(snapshot.trading.enrolled - snapshot.trading.filledParticipants)],
          ['First-trade completion rate', snapshot.trading.enrolled ? percent.format(snapshot.trading.filledParticipants / snapshot.trading.enrolled) : 'Not available'],
          ['Median time to first fill', `${elapsed(snapshot.trading.medianFirstFillSeconds)} (${number.format(snapshot.trading.filledParticipants)} filled ${snapshot.trading.filledParticipants === 1 ? 'participant' : 'participants'})`],
        ]} />
        <p className="muted">Proposed targets for a future approved pilot: at least 60% of enrolled participants filled; median first fill under 24 hours. Not sign-off thresholds for this rehearsal.</p>
        <MetricsTable title="Trading activity" rows={[
          ['Accepted orders', number.format(snapshot.trading.acceptedOrders)],
          ['Currently open orders', number.format(snapshot.trading.openOrders)],
          ['Filled orders', number.format(snapshot.trading.filledOrders)],
          ['Cancelled orders', number.format(snapshot.trading.cancelledOrders)],
          ['Matched fills', number.format(snapshot.trading.fills)],
          ['Matched shares', number.format(snapshot.trading.matchedShares)],
        ]} />
        <MetricsTable title="Support activity" rows={[
          ['Support cases', number.format(snapshot.support.totalCases)],
          ['Open cases', number.format(snapshot.support.openCases)],
          ['Closed cases', number.format(snapshot.support.closedCases)],
          ['Median time to reply', `${elapsed(snapshot.support.medianReplySeconds)} (${number.format(snapshot.support.closedCases)} closed ${snapshot.support.closedCases === 1 ? 'case' : 'cases'})`],
        ]} />
        <p className="muted">Fill time starts at each participant’s first accepted order. Matched shares are counted once per fill.
          Support includes post-window cases; reply times are elapsed time, not business-day compliance. No comprehension survey is collected.</p>
      </>}
  </section>;
}

function MetricsTable({ title, rows }: { title: string; rows: string[][] }) {
  return <section className="stack" aria-label={title}>
    <h3>{title}</h3>
    <div className="table-scroll" role="region" aria-label={`${title} table`} tabIndex={0}><table>
      <thead><tr><th scope="col">Metric</th><th scope="col">Observed</th></tr></thead>
      <tbody>{rows.map(([label, value]) => <tr key={label}><th scope="row">{label}</th><td>{value}</td></tr>)}</tbody>
    </table></div>
  </section>;
}
