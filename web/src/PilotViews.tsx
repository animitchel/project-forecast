import { StaffHeading } from './StaffTools';
import { LiquidityAlerts } from './LiquidityAlerts';
import { MarketLiquidityView } from './MarketLiquidity';
import { useEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { errorMessage, post } from './api';
import { date, useRead } from './read';
import { PilotMetricsView } from './PilotMetricsView';

type Description = { configured: boolean; enrollmentOpen: boolean; termsVersion: string; privacyVersion: string };
type Code = { username: string; code: string; expiresAt: string };
type Case = { id: string; traderId: string; topic: string; message: string; openedAt: string; reply: string | null };
type SupportPage = { cases: Case[]; nextBefore: string | null };
type Board = { configured: boolean; active: boolean; occupied: number; enrolled: number; cap: number;
  window: { startsAt: string | null; endsAt: string | null; paused: boolean } };
type IntegrityCheck = { label: string; unit: 'credits' | 'count'; expected: number; actual: number; discrepancies: number };
type IntegritySnapshot = { state: 'DISABLED' | 'NOT_STARTED' | 'AVAILABLE'; checkedAt: string | null; checks: IntegrityCheck[] };
const number = new Intl.NumberFormat('en');

function CreditIntegrity({ revision }: { revision: number }) {
  const read = useRead<IntegritySnapshot>('/staff/pilot/reconciliation', revision);
  const snapshot = read.value;
  const failed = (check: IntegrityCheck) => check.discrepancies > 0 || check.expected !== check.actual;
  const issues = snapshot?.checks.filter(failed).length ?? 0;
  return <section className="card stack" aria-labelledby="credit-integrity">
    <h2 id="credit-integrity" tabIndex={-1}>Credit integrity and reconciliation</h2>
    <p className="muted">Synthetic rehearsal only · read-only checks · virtual credits</p>
    {read.error ? <p className="error" role="alert">Integrity snapshot unavailable. Do not treat this as a healthy result. {read.error}</p>
      : !snapshot ? <p>Loading integrity checks…</p>
      : snapshot.state !== 'AVAILABLE' ? <p>{snapshot.state === 'DISABLED' ? 'Rehearsal disabled.' : 'Start the rehearsal to view integrity checks.'}</p>
      : <>
        <p className="muted">Checked {snapshot.checkedAt ? date(snapshot.checkedAt) : '—'}</p>
        {issues > 0 ? <p className="notice error" role="alert">{issues} integrity {issues === 1 ? 'check needs' : 'checks need'} review.
          Pause new trading if active, preserve records and investigate before resuming.</p>
          : <p>All {snapshot.checks.length} integrity checks balanced.</p>}
        <div className="table-scroll" role="region" aria-label="Integrity checks" tabIndex={0}><table>
          <thead><tr>{['Check', 'Expected', 'Observed', 'Discrepancies', 'Status'].map(heading => <th key={heading} scope="col">{heading}</th>)}</tr></thead>
          <tbody>{snapshot.checks.map(check => <tr key={check.label}>
            <th scope="row">{check.label}</th>
            <td>{number.format(check.expected)}{check.unit === 'credits' ? ' credits' : ''}</td>
            <td>{number.format(check.actual)}{check.unit === 'credits' ? ' credits' : ''}</td>
            <td>{number.format(check.discrepancies)}</td>
            <td className={failed(check) ? 'error' : ''}>{failed(check) ? 'Review required' : 'Balanced'}</td>
          </tr>)}</tbody>
        </table></div>
        <p className="muted">This snapshot does not pause trading automatically, repair balances or approve a public pilot.</p>
      </>}
  </section>;
}

function useAction() {
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<{ text: string; error: boolean }>();
  const inFlight = useRef(false);
  async function run<T>(path: string, message: string, body?: unknown, result?: (value: T) => void) {
    if (inFlight.current) return false;
    inFlight.current = true;
    setBusy(true);
    setNotice(undefined);
    try {
      const value = await post<T>(path, body);
      result?.(value);
      setNotice({ text: message, error: false });
      return true;
    } catch (error) {
      setNotice({ text: errorMessage(error), error: true });
      return false;
    } finally {
      setRevision(value => value + 1);
      inFlight.current = false;
      setBusy(false);
    }
  }
  const feedback = notice && <p className={notice.error ? 'notice error' : 'notice'}
    role={notice.error ? 'alert' : 'status'}>{notice.text}</p>;
  return { run, busy, revision, feedback };
}

type Incident = { id: number; operator: string; reason: string; pausedAt: string };
type ResumeRequest = { id: number; incidentId: number; requester: string; reason: string; requestedAt: string; expiresAt: string;
  reviewer: string | null; approved: boolean | null; decisionReason: string | null; decidedAt: string | null; checkedAt: string | null };
type IncidentBoard = { configured: boolean; active: boolean; paused: boolean; observedAt: string;
  incident: Incident | null; requests: ResumeRequest[] };

function IncidentPanel({ reviewer, action }: { reviewer: boolean; action: ReturnType<typeof useAction> }) {
  const read = useRead<IncidentBoard>('/staff/pilot/incidents', action.revision);
  const board = read.value;
  const live = Boolean(board?.configured && board.active && board.paused);
  const pending = board && board.requests.find(request => request.approved === null && Date.parse(request.expiresAt) > Date.parse(board.observedAt));
  return <section className="card stack" aria-labelledby="incident-recovery">
    <h2 id="incident-recovery" tabIndex={-1}>Incident and recovery</h2>
    <p className="muted">Synthetic reasons only. Do not enter personal data or credentials. Resumption requires an independent review.</p>
    {read.error ? <p className="error" role="alert">Incident state unavailable. {read.error}</p> : !board ? <p>Loading incident state…</p> : <>
      <p>{!board.configured ? 'Rehearsal disabled.' : !board.active ? 'No active trading window.' : board.paused ? 'Trading paused.' : 'Trading open.'}</p>
      {board.incident ? <div className="rules">
        <h3>Latest pause #{board.incident.id}</h3>
        <p>{board.incident.reason}</p><p className="muted">{board.incident.operator} · {date(board.incident.pausedAt)}</p>
      </div> : live ? <p>Record a pause reason before requesting resumption of this existing pause.</p> : <p>No pause incident recorded.</p>}
      {board.requests.map(request => <article className="rules" key={request.id}>
        <h3>Request #{request.id} · {request.approved === true ? 'Approved' : request.approved === false ? 'Rejected'
          : Date.parse(request.expiresAt) <= Date.parse(board.observedAt) ? 'Expired' : 'Awaiting independent review'}</h3>
        <p>{request.reason}</p><p className="muted">{request.requester} · {date(request.requestedAt)} · Expires {date(request.expiresAt)}</p>
        {request.decidedAt && <><p>{request.decisionReason}</p><p className="muted">{request.reviewer} · {date(request.decidedAt)}</p></>}
        {request.checkedAt && <p className="muted">Credit integrity checked {date(request.checkedAt)}</p>}
      </article>)}
      {!reviewer && board.configured && board.active && <form className="draft-form" onSubmit={async event => {
        event.preventDefault(); const form = event.currentTarget;
        if (await action.run('/staff/pilot/pause', 'Pilot trading paused.', { reason: new FormData(form).get('reason') })) form.reset();
      }}>
        <label>Pause reason<textarea name="reason" required maxLength={800} rows={2} /></label>
        <button disabled={action.busy}>{board.paused ? 'Record new pause' : 'Pause pilot trading'}</button>
        {board.paused && <p className="muted">Recording a new pause supersedes requests for the previous incident.</p>}
      </form>}
      {!reviewer && live && board.incident && !pending && <form className="draft-form" onSubmit={async event => {
        event.preventDefault(); const form = event.currentTarget;
        if (await action.run(`/staff/pilot/incidents/${board.incident!.id}/resume-requests`, 'Resumption requested.',
          { reason: new FormData(form).get('reason') })) form.reset();
      }}>
        <label>Investigation and resumption rationale<textarea name="reason" required maxLength={800} rows={3} /></label>
        <button disabled={action.busy}>Request resumption</button>
      </form>}
      {reviewer && live && pending && <form className="draft-form" key={pending.id} onSubmit={async event => {
        event.preventDefault(); const form = event.currentTarget; const data = new FormData(form);
        const approved = data.get('decision') === 'approve';
        if (await action.run(`/staff/pilot/resume-requests/${pending.id}/decision`, approved ? 'Pilot trading resumed by independent approval.' : 'Resumption rejected.',
          { approved, reason: data.get('reason') })) form.reset();
      }}>
        <label>Resumption decision<select name="decision" required defaultValue=""><option value="" disabled>Choose a decision</option>
          <option value="approve">Approve</option><option value="reject">Reject</option></select></label>
        <label>Review rationale<textarea name="reason" required maxLength={800} rows={3} /></label>
        <p className="muted">Approval rechecks credit integrity on the server and resumes only if all checks pass.</p>
        <button disabled={action.busy}>Record resumption decision</button>
      </form>}
    </>}
  </section>;
}

export function PilotResumeReviewer() {
  const action = useAction();
  return <section className="staff-list">
    <StaffHeading title="Independent resumption review" role="Resumption reviewer">
      Synthetic participants only. Check reconciliation and incident evidence before deciding on resumption.
    </StaffHeading>
    {action.feedback}
    <CreditIntegrity revision={action.revision} />
    <IncidentPanel reviewer action={action} />
  </section>;
}

export function PilotEntry({ mode, close }: { mode: 'enroll' | 'reset'; close(): void }) {
  const action = useAction();
  const policy = useRead<Description>('/pilot', action.revision);
  const [username, setUsername] = useState('');
  const enrolledUsername = useRef<HTMLOutputElement>(null);
  useEffect(() => { if (username) enrolledUsername.current?.focus(); }, [username]);
  const enroll = mode === 'enroll';

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    const body = { code: String(data.get('code')).trim(), password: data.get('password') };
    const accepted = enroll
      ? await action.run<{ username: string }>('/pilot/enroll', 'Rehearsal account ready.', {
        ...body, territory: data.get('territory'), syntheticAdult: data.has('adult'),
        termsVersion: policy.value?.termsVersion, privacyVersion: policy.value?.privacyVersion,
        acceptedTerms: data.has('terms'), acknowledgedPrivacy: data.has('privacy'),
      }, result => setUsername(result.username))
      : await action.run('/pilot/reset', 'Password changed. Sign in again with the new password.', body);
    if (accepted) form.reset();
  }

  return <section className="card login-form" aria-labelledby="entry-heading">
    <h2 id="entry-heading" tabIndex={-1}>{enroll ? 'Accept a rehearsal invitation' : 'Recover a rehearsal account'}</h2>
    <p className="muted" id="rehearsal-entry-help">Use synthetic details and a code from the rehearsal operator.</p>
    {policy.error && <p className="error" role="alert">{policy.error}</p>}
    {!policy.value && !policy.error && <p role="status">Loading rehearsal policy…</p>}
    {policy.value && !policy.value.configured && <p>This local rehearsal is disabled.</p>}
    {action.feedback}
    {username && <p>Your username <output ref={enrolledUsername} tabIndex={-1} aria-label="New rehearsal username">{username}</output></p>}
    {policy.value?.configured && !username && <form className="draft-form" aria-labelledby="entry-heading" onSubmit={submit}>
      <label>{enroll ? 'Invitation code' : 'Recovery code'}<input name="code" type="password" autoComplete="off"
        required minLength={43} maxLength={43} aria-describedby="rehearsal-entry-help" /></label>
      <label>New password<input name="password" type="password" autoComplete="new-password" required
        minLength={12} maxLength={64} aria-describedby="rehearsal-password-help" /></label>
      <p className="muted" id="rehearsal-password-help">Use a synthetic password of 12 to 64 UTF-8 bytes, at least 12 characters.</p>
      {enroll && <>
        <label>Synthetic territory<select name="territory" required defaultValue="">
          <option value="" disabled>Choose a fixture territory</option>
          <option value="NG-LA">Lagos State fixture</option><option value="OTHER">Outside Lagos fixture</option>
        </select></label>
        <label className="check"><input type="checkbox" name="adult" required />The synthetic participant is an adult.</label>
        <fieldset><legend>Rehearsal terms</legend>
          <p>Credits are free, non-purchasable, and non-redeemable. Direct transfers and prizes are unavailable.
            This rehearsal uses a fictional market for up to two weeks.</p>
          <label className="check"><input type="checkbox" name="terms" required />I accept {policy.value.termsVersion}.</label>
        </fieldset>
        <fieldset><legend>Rehearsal privacy notice</legend>
          <p>The local app stores the synthetic account, eligibility selections, acknowledgements, trades,
            and support messages. Keep real personal details out of this rehearsal.</p>
          <label className="check"><input type="checkbox" name="privacy" required />I acknowledge {policy.value.privacyVersion}.</label>
        </fieldset>
        {!policy.value.enrollmentOpen && <p className="muted">Enrollment is currently unavailable.</p>}
      </>}
      <button className="primary" disabled={action.busy || (enroll && !policy.value.enrollmentOpen)}>
        {enroll ? 'Accept invitation' : 'Reset password'}
      </button>
    </form>}
    <button onClick={close}>Back to sign in</button>
  </section>;
}

function useSupportPage(path: string, revision: number, closed = false) {
  const [cursors, setCursors] = useState<string[]>([]);
  const before = cursors.at(-1);
  const query = new URLSearchParams();
  if (closed) query.set('closed', 'true');
  if (before) query.set('before', before);
  const read = useRead<SupportPage>(path + (query.size ? '?' + query : ''), revision, !closed && !before);
  const next = read.error ? undefined : read.value?.nextBefore;
  return {
    ...read,
    hasNewer: cursors.length > 0,
    hasOlder: Boolean(next),
    newer: () => setCursors(current => current.slice(0, -1)),
    older: () => { if (next) setCursors(current => [...current, next]); },
    first: () => setCursors([]),
  };
}

function SupportPages({ page }: { page: ReturnType<typeof useSupportPage> }) {
  return <>
    {page.error && <p className="error" role="alert">{page.error}</p>}
    {!page.error && !page.value && <p className="muted">Loading support cases…</p>}
    {page.value?.cases.length === 0 && <p className="muted">No cases on this page.</p>}
    <nav className="pager" aria-label="Support case pages">
      <button disabled={!page.hasNewer} onClick={page.newer}>Newer cases</button>
      <button disabled={!page.hasOlder} onClick={page.older}>Older cases</button>
    </nav>
  </>;
}

export function PilotSupport() {
  const action = useAction();
  const cases = useSupportPage('/pilot/support', action.revision);
  return <section className="stack">
    <form className="card draft-form" aria-labelledby="support-heading" onSubmit={async (event: FormEvent<HTMLFormElement>) => {
      event.preventDefault();
      const form = event.currentTarget;
      if (await action.run('/pilot/support', 'Support case opened.', Object.fromEntries(new FormData(form)))) {
        form.reset();
        cases.first();
      }
    }}>
      <h2 id="support-heading">Request rehearsal support</h2>
      <label>Support topic<select name="topic">
        <option value="ACCOUNT">Account access</option><option value="TRADING">Trading</option>
        <option value="RESOLUTION">Market resolution</option><option value="ACCESSIBILITY">Accessibility</option>
      </select></label>
      <label>Synthetic support message<textarea name="message" required maxLength={800} rows={3} /></label>
      <button className="primary" disabled={action.busy}>Send support request</button>
    </form>
    {action.feedback}
    {cases.value?.cases.map(item => <article key={item.id} className="card"><CaseDetail item={item} /></article>)}
    <SupportPages page={cases} />
  </section>;
}

export function PilotOperator() {
  const action = useAction();
  const read = useRead<Board>('/staff/pilot', action.revision);
  const [code, setCode] = useState<Code>();
  const [closedCases, setClosedCases] = useState(false);
  const admin = '/staff/pilot';
  const cases = useSupportPage(admin + '/support', action.revision, closedCases);
  const board = read.value;
  return <section className="staff-list">
    <StaffHeading title="Pilot rehearsal" role="Pilot operator">
      Synthetic participants only. Trading resumption requires independent review.
    </StaffHeading>
    <nav className="staff-shortcuts" aria-label="Operator shortcuts">
      {([
        ['incident-recovery', 'Incidents'], ['credit-integrity', 'Reconciliation'], ['pilot-metrics', 'Performance'],
        ['liquidity-summary', 'Liquidity'], ['alert-centre', 'Alerts'], ['support-queue', 'Support'],
      ] as const).map(([id, label]) => <button key={id} onClick={() => {
        const target = document.getElementById(id);
        target?.focus({ preventScroll: true });
        target?.scrollIntoView({ block: 'start' });
      }}>{label}</button>)}
    </nav>
    {action.feedback}
    {read.error && <p className="error" role="alert">{read.error}</p>}
    {board && <section className="card stack">
      <h2>Rehearsal window</h2>
      <p>Lagos State fixture · Entertainment only · {board.cap} synthetic accounts and active invitations</p>
      {!board.configured ? <p>The local rehearsal is disabled.</p> : !board.window.startsAt
        ? <div><button className="primary" disabled={action.busy}
          onClick={() => void action.run(admin + '/start', 'Rehearsal started.')}>Start two-week rehearsal</button></div>
        : <>
          <p>{board.active ? board.window.paused ? 'Pilot trading paused' : 'Pilot trading open' : 'Rehearsal ended'}
            {board.window.endsAt && ` · Ends ${date(board.window.endsAt)}`}</p>
          <p>{board.enrolled} enrolled · {board.occupied} of {board.cap} places used</p>
          {board.active && <div className="pager">
            {!board.window.paused && <button className="primary" disabled={action.busy || board.occupied >= board.cap}
              onClick={() => void action.run<Code>(admin + '/invites', 'Synthetic invitation created.', undefined, setCode)}>
              Create synthetic invitation
            </button>}
          </div>}
        </>}
    </section>}
    <IncidentPanel reviewer={false} action={action} />
    <CreditIntegrity revision={action.revision} />
    <PilotMetricsView revision={action.revision} />
    <MarketLiquidityView />
    <LiquidityAlerts />
    {code && <section className="card stack">
      <h2>One-time code</h2>
      <p>{code.username} · Expires {date(code.expiresAt)}</p>
      <label>Code to copy<input readOnly value={code.code} onFocus={event => event.currentTarget.select()} /></label>
      <div><button onClick={() => setCode(undefined)}>Hide code</button></div>
    </section>}
    <section className="stack" aria-label="Support queue">
      <h2 id="support-queue" tabIndex={-1}>Support queue</h2>
      <div className="pager">
        <button aria-pressed={!closedCases} onClick={() => { setClosedCases(false); cases.first(); }}>Open cases</button>
        <button aria-pressed={closedCases} onClick={() => { setClosedCases(true); cases.first(); }}>Closed cases</button>
      </div>
      {cases.value?.cases.map(item => <article key={item.id} className="card stack">
        <CaseDetail item={item} />
        <p className="muted">{item.traderId}</p>
        {!item.reply && board?.configured && <>
          {item.topic === 'ACCOUNT' && <form className="draft-form" onSubmit={event => {
            event.preventDefault();
            void action.run<Code>(`${admin}/support/${item.id}/recovery`, 'Recovery code created.',
              { verifiedSyntheticCase: new FormData(event.currentTarget).has('verified') }, setCode);
          }}>
            <label className="check"><input type="checkbox" name="verified" required />I verified this synthetic case.</label>
            <button disabled={action.busy}>Issue recovery code</button>
          </form>}
          <form className="draft-form" onSubmit={async event => {
            event.preventDefault();
            if (await action.run(`${admin}/support/${item.id}/reply`, 'Support case closed.',
                { message: new FormData(event.currentTarget).get('reply') })) cases.first();
          }}>
            <label>Support reply<textarea name="reply" rows={2} required maxLength={800} /></label>
            <button disabled={action.busy}>Reply and close</button>
          </form>
        </>}
      </article>)}
      <SupportPages page={cases} />
    </section>
  </section>;
}

function CaseDetail({ item }: { item: Case }) {
  return <div className="resolution">
    <h3>Case {item.id} · {item.topic.toLowerCase()}</h3>
    <p className="muted">{item.reply ? 'Closed' : 'Open'} · {date(item.openedAt)}</p>
    <p className="evidence">{item.message}</p>
    {item.reply && <p className="evidence"><strong>Reply</strong> {item.reply}</p>}
  </div>;
}
