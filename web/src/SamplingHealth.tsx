import { useRead } from './read';

type Capture = {
  scheduledAt: string; startedAt: string; observedAt: string | null; durationMs: number;
  expected: number | null; written: number; retries: number; failure: string | null; committed: boolean;
};
type Health = {
  state: string; retriesEnabled: boolean; asOf: string; intervalSeconds: number; latest: Capture | null;
  lastSuccess: string | null; latestFailure: Capture | null; cycles: number;
  successful: number; recovered: number; consecutiveFailures: number;
};
const time = (value: string | null) => value ? new Date(value).toUTCString() : 'None recorded';
const descriptions: Record<string, string> = {
  DISABLED: 'Sampling is disabled.',
  STARTING: 'Waiting for the first capture.',
  HEALTHY: 'The latest capture succeeded on schedule.',
  DELAYED: 'Sampling is behind schedule. Check observation times before reviewing market activity.',
  DEGRADED: 'The latest capture succeeded after a retry.',
  GAP: 'The latest capture failed. Evidence may be incomplete. Check each market’s history for gaps.',
  RECOVERING: 'Sampling resumed. Earlier gaps remain in the history.',
};

export function SamplingHealth({ revision }: { revision: number }) {
  const { value, error } = useRead<Health>('/staff/market-liquidity/sampling', revision, false);
  const last = value?.latest;
  const failure = value?.latestFailure;
  return <section aria-label="Sampling health">
    <h3>Sampling health</h3>
    {error ? <p role="alert">Sampling status unavailable. {error}</p> : !value ? <p>Checking sampler…</p> : <>
      <p role="status"><strong>{value.state}</strong> · {descriptions[value.state]}</p>
      <p className="muted">Checked {time(value.asOf)} · Every {value.intervalSeconds / 60} minutes.
        Capture retries {value.retriesEnabled ? 'enabled' : 'disabled'}. Refresh the snapshot to check again.</p>
      {last && <>
        <p>Last successful observation · {time(value.lastSuccess)}</p>
        <dl className="liquidity-stats">
          <div><dt>Successful cycles</dt><dd>{value.successful} / {value.cycles}</dd></div>
          <div><dt>Recovered by retry</dt><dd>{value.recovered}</dd></div>
          <div><dt>Failed cycles</dt><dd>{value.cycles - value.successful}</dd></div>
          <div><dt>Consecutive failures</dt><dd>{value.consecutiveFailures}</dd></div>
        </dl>
        <p className="muted">Cycle totals cover up to 288 runs since startup. Market history survives restarts.</p>
        {failure && <p>Latest failure · {failure.failure?.toLowerCase().replaceAll('_', ' ')} · cycle started {time(failure.startedAt)}
          {failure.committed ? ' · recovered' : ' · capture failed'}</p>}
        <details>
          <summary>Latest capture details</summary>
          <p>Scheduled {time(last.scheduledAt)} · Started {time(last.startedAt)}</p>
          <p>Snapshot {time(last.observedAt)} · {last.durationMs} ms · Retries {last.retries}</p>
          <p>Rows written {last.written} · Expected {last.expected ?? 'unknown'}. Existing observations in the same interval are preserved.</p>
        </details>
      </>}
    </>}
  </section>;
}
