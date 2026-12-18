import { useEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { errorMessage, post } from './api';
import { date, useRead } from './read';

type Description = { configured: boolean; enrollmentOpen: boolean; termsVersion: string; privacyVersion: string };
type Case = { id: string; traderId: string; topic: string; message: string; openedAt: string; reply: string | null };
type SupportPage = { cases: Case[]; nextBefore: string | null };

export function useAction() {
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

export function useSupportPage(path: string, revision: number, closed = false) {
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

export function SupportPages({ page }: { page: ReturnType<typeof useSupportPage> }) {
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

export function CaseDetail({ item }: { item: Case }) {
  return <div className="resolution">
    <h3>Case {item.id} · {item.topic.toLowerCase()}</h3>
    <p className="muted">{item.reply ? 'Closed' : 'Open'} · {date(item.openedAt)}</p>
    <p className="evidence">{item.message}</p>
    {item.reply && <p className="evidence"><strong>Reply</strong> {item.reply}</p>}
  </div>;
}
