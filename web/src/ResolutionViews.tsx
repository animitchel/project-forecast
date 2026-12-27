import { StaffHeading, StaffQueue } from './StaffTools';
import { useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { errorMessage, post } from './api';
import { date, useRead } from './read';

type Outcome = 'YES' | 'NO' | 'VOID';
type Terms = { primarySource: string; fallbackSource: string; evidenceDeadline: string;
  winningPayout: number; voidPayout: number; challengeHours: number };
type Proposal = { version: number; outcome: Outcome; sourceKind: 'PRIMARY' | 'FALLBACK' | 'NONE'; evidence: string;
  rationale: string; resolver: string; reviewer: string | null; proposedAt: string;
  publishedAt: string | null; finalizedAt: string | null; deadline: string | null; finalReviewer: string | null };
type Challenge = { id: number; version: number; reason: string; traderId: string; submittedAt: string;
  upheld: boolean | null; decision: string | null; reviewer: string | null; decidedAt: string | null };
type Progress = { status: 'PROCESSING' | 'FAILED' | 'SETTLED'; collateral: number; failure: string | null;
  finishedAt: string | null; totalPositions: number; redeemedPositions: number };
type TraderView = { terms: Terms | null; proposals: Proposal[]; ownChallenge: Challenge | null;
  settlement: Progress | null; canChallenge: boolean };
type StaffView = { market: { id: string; question: string; closesAt: string }; terms: Terms;
  proposals: Proposal[]; challenges: Challenge[]; settlement: Progress | null; status: string;
  canPropose: boolean; canFinalize: boolean };
type Action = (path: string, message: string, body?: unknown) => Promise<boolean>;

const statuses: Record<string, string> = {
  AWAITING_PROPOSAL: 'Awaiting proposal', AWAITING_PUBLICATION: 'Awaiting publication',
  CHALLENGED: 'Challenge pending', REVISION_REQUIRED: 'Replacement required', CHALLENGE_WINDOW: 'Challenge review',
  PROCESSING: 'Settling', FAILED: 'Reconciliation blocked', SETTLED: 'Settled',
};
const source = { PRIMARY: 'Primary source', FALLBACK: 'Fallback source', NONE: 'Neither source available' };

function useMutation() {
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<{ value: string; error: boolean }>();
  const writing = useRef(false);
  const run: Action = async (path, message, body) => {
    if (writing.current) return false;
    writing.current = true;
    setBusy(true);
    setNotice(undefined);
    try {
      await post(path, body);
      setNotice({ value: message, error: false });
      return true;
    } catch (e) {
      setNotice({ value: errorMessage(e), error: true });
      return false;
    } finally {
      setRevision(value => value + 1);
      writing.current = false;
      setBusy(false);
    }
  };
  const feedback = notice && <p className={notice.error ? 'notice error' : 'notice'}
    role={notice.error ? 'alert' : 'status'}>{notice.value}</p>;
  return { run, busy, revision, feedback };
}

export function TraderResolution({ marketId, closed }: { marketId: string; closed: boolean }) {
  const action = useMutation();
  const result = useRead<TraderView>(`/markets/${marketId}/resolution`, action.revision);
  if (result.error && (!result.value || !result.transient)) return <p className="error" role="alert">{result.error}</p>;
  if (!result.value) return null;
  const { terms, ownChallenge, proposals, settlement, canChallenge } = result.value;
  const active = proposals[0];
  return <section className="card resolution">
    <h2>Resolution</h2>
    {!result.error && active?.finalizedAt && <p className="decision" role="status">
      Final outcome <strong>{active.outcome}</strong>
    </p>}
    {result.error && <p className="error" role="alert">Resolution could not refresh. Submission is paused
      until the latest proposal is available. {result.error}</p>}
    {!terms ? <p className="muted">This legacy market has no published settlement terms and is excluded from automated settlement.</p>
      : <>
        <TermsSummary terms={terms} />
        <p>Winning shares pay {terms.winningPayout} credits each. A VOID pays {terms.voidPayout} credits per YES or NO share
          regardless of what you paid.</p>
        {!active && closed && <p className="muted">Awaiting a published proposal.</p>}
        {active && <ProposalDetail proposal={active} />}
        {settlement && <SettlementProgress progress={settlement} staff={false} />}
        {ownChallenge && <p>Your challenge: {ownChallenge.upheld === null ? 'Awaiting decision'
          : ownChallenge.upheld ? 'Upheld' : 'Rejected'}{ownChallenge.decision ? ` · ${ownChallenge.decision}` : ''}</p>}
        {action.feedback}
        {active && <ChallengeForm marketId={marketId} version={active.version} eligible={canChallenge}
          disabled={action.busy || Boolean(result.error)} run={action.run} />}
        {proposals.slice(1).map(proposal => <details key={proposal.version} className="rules">
          <summary>Superseded proposal · Version {proposal.version}</summary><ProposalDetail proposal={proposal} />
        </details>)}
      </>}
  </section>;
}

// Exchange and MarketPanel are keyed by participant and market. Keep the draft in this form only.
function ChallengeForm({ marketId, version, eligible, disabled, run }: {
  marketId: string; version: number; eligible: boolean; disabled: boolean; run: Action;
}) {
  const [draft, setDraft] = useState({ version, focus: false });
  if (draft.version !== version) return <div>
    <p className="notice" role="alert">Proposal changed to version {version}. Review the new evidence and deadline.
      Any previous draft was discarded.</p>
    {eligible && <button type="button" disabled={disabled} onClick={() => setDraft({ version, focus: true })}>
      Start challenge for version {version}
    </button>}
  </div>;
  if (!eligible) return null;
  return <form key={version} className="draft-form" aria-label="Challenge proposal"
    onSubmit={async event => {
      event.preventDefault();
      if (disabled) return;
      const form = event.currentTarget;
      const reason = new FormData(form).get('reason');
      if (await run(`/markets/${marketId}/resolution/${version}/challenges`, 'Challenge submitted.', { reason })) form.reset();
    }}>
    <label>Challenge reason<textarea name="reason" rows={3} required maxLength={2000}
        autoComplete="off" autoFocus={draft.focus} /></label>
    <button disabled={disabled}>Submit challenge</button>
  </form>;
}

export function ResolutionWorkspace({ resolver }: { resolver: boolean }) {
  const action = useMutation();
  const result = useRead<{ markets: StaffView[] }>('/staff/resolutions', action.revision);
  return <section className="staff-list">
    <StaffHeading title="Market resolution" role={resolver ? 'Resolver' : 'Resolution reviewer'}>
      {resolver ? 'Compare the published terms with the evidence before recording a proposal.'
        : 'Review proposals and challenges against the evidence before final approval.'}
    </StaffHeading>
    {action.feedback}
    {result.error && <p className="error" role="alert">{result.error}</p>}
    {!result.value && !result.error && <p>Loading resolution queue…</p>}
    {result.value && <StaffQueue empty="No closed markets with published resolution terms."
      rows={result.value.markets.map(item => ({
        id: item.market.id, question: item.market.question, stage: resolutionStage(item),
        content: <StaffMarket item={item} resolver={resolver} busy={action.busy || Boolean(result.error)} run={action.run} />,
      }))} />}
  </section>;
}

function resolutionStage(item: StaffView) {
  return item.canFinalize ? 'Ready for final approval' : statuses[item.status] ?? item.status;
}

function StaffMarket({ item, resolver, busy, run }: { item: StaffView; resolver: boolean; busy: boolean; run: Action }) {
  const active = item.proposals[0];
  const path = '/staff/resolutions/' + item.market.id;
  const versionPath = `${path}/${active?.version}`;
  async function propose(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    if (await run(path + '/proposals', 'Proposal recorded.', Object.fromEntries(new FormData(form)))) form.reset();
  }
  return <article className="card resolution">
    <div className="market-meta"><span className="tag">{resolutionStage(item)}</span></div>
    <h2>{item.market.question}</h2>
    <small className="market-id">{item.market.id}</small>
    <TermsSummary terms={item.terms} />
    {active && <ProposalDetail proposal={active} />}
    {item.settlement && <SettlementProgress progress={item.settlement} staff />}
    {item.challenges.map(challenge => <section className="rules" key={challenge.id}>
      <h3>Challenge on version {challenge.version}</h3>
      <p>{challenge.reason}</p>
      <p className="muted">{challenge.traderId} · {date(challenge.submittedAt)}</p>
      {challenge.decision && <p>{challenge.upheld ? 'Upheld' : 'Rejected'} by {challenge.reviewer} · {challenge.decision}</p>}
      {!resolver && challenge.upheld === null && challenge.version === active?.version &&
        <form className="draft-form" aria-label="Decide challenge" onSubmit={event => {
          event.preventDefault();
          const data = new FormData(event.currentTarget);
          void run(`${versionPath}/challenges/${challenge.id}/decision`, 'Challenge decision recorded.',
            { upheld: data.get('decision') === 'uphold', rationale: data.get('rationale') });
        }}>
          <label>Decision<select name="decision" defaultValue="" required>
            <option value="" disabled>Choose a decision</option><option value="uphold">Uphold</option><option value="reject">Reject</option>
          </select></label>
          <label>Decision rationale<textarea name="rationale" required maxLength={2000} rows={3} /></label>
          <button disabled={busy}>Record decision</button>
        </form>}
    </section>)}
    {resolver && item.canPropose && <form className="draft-form rules" aria-label="Outcome proposal" onSubmit={propose}>
      <div className="form-grid">
        <label>Outcome<select name="outcome"><option>YES</option><option>NO</option><option>VOID</option></select></label>
        <label>Evidence source<select name="sourceKind"><option value="PRIMARY">Primary source</option>
          <option value="FALLBACK">Fallback source</option><option value="NONE">Neither source available</option></select></label>
      </div>
      <label>Evidence snapshot<textarea name="evidence" required maxLength={4000} rows={4} /></label>
      <label>Proposal rationale<textarea name="rationale" required maxLength={2000} rows={3} /></label>
      <button className="primary" disabled={busy}>Record proposal</button>
    </form>}
    {!resolver && active && !active.publishedAt && <button className="primary" disabled={busy}
      onClick={() => void run(versionPath + '/publish', 'Proposal published.')}>Publish proposal</button>}
    {!resolver && item.canFinalize && <button className="primary" disabled={busy}
      onClick={() => void run(versionPath + '/finalize', 'Final outcome approved.')}>Approve final outcome</button>}
    {item.proposals.slice(1).map(proposal => <details key={proposal.version} className="rules">
      <summary>Previous proposal · Version {proposal.version}</summary><ProposalDetail proposal={proposal} />
    </details>)}
  </article>;
}

function TermsSummary({ terms }: { terms: Terms }) {
  return <dl className="resolution-terms">
    <div><dt>Primary source</dt><dd>{terms.primarySource}</dd></div>
    <div><dt>Fallback source</dt><dd>{terms.fallbackSource}</dd></div>
    <div><dt>Evidence deadline</dt><dd>{date(terms.evidenceDeadline)}</dd></div>
    <div><dt>Challenge window</dt><dd>{terms.challengeHours} hours after publication</dd></div>
  </dl>;
}

function ProposalDetail({ proposal }: { proposal: Proposal }) {
  return <div className="rules" role="group" aria-label="Outcome evidence" tabIndex={0}>
    <h3>{proposal.finalizedAt ? 'Final outcome' : 'Proposed outcome'}: {proposal.outcome} · Version {proposal.version}</h3>
    <p className="muted">{source[proposal.sourceKind]} · Recorded {date(proposal.proposedAt)} by {proposal.resolver}</p>
    {proposal.publishedAt && <p className="muted">Published {date(proposal.publishedAt)} by {proposal.reviewer}</p>}
    {proposal.finalizedAt && <p className="muted">Approved {date(proposal.finalizedAt)} by {proposal.finalReviewer}</p>}
    {proposal.deadline && <p>Challenge deadline {date(proposal.deadline)}</p>}
    <p className="evidence">{proposal.evidence}</p>
    <p>{proposal.rationale}</p>
  </div>;
}

function SettlementProgress({ progress, staff }: { progress: Progress; staff: boolean }) {
  return <div className="rules">
    <h3>{statuses[progress.status]}</h3>
    {progress.status === 'FAILED'
      ? <p className="error">{staff ? progress.failure : 'Settlement is paused for staff review.'}</p>
      : <p>{progress.redeemedPositions} of {progress.totalPositions} positions redeemed
        {progress.finishedAt ? ` · ${date(progress.finishedAt)}` : ''}</p>}
  </div>;
}
