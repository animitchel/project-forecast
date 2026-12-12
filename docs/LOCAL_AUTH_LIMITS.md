# Local authentication admission limits

Accepted internal scope, 12 December 2026. Owner: Mitchel Ani. Synthetic loopback demo only.

## Requirements and acceptance

- Failed sign-ins for one account must not consume the allowance of another account, including staff. Use the exact username accepted by Spring authentication; do not trust forwarded IP headers, browser cookies or asserted roles as identity.
- Bound unknown-user verification work, tracked account keys and concurrent verification. No unbounded state keyed by attacker-supplied names/codes, no unlimited staff bypass, no different login failure status based on account existence.
- Separate invitation and recovery admission; invalid/unknown codes must not consume a valid code holder's allowance. Validate existing server-issued capabilities before assigning subject budgets; business transactions still enforce expiry, single use, enrollment/eligibility, recovery and credit conservation. Preserve authenticated write limits and CSRF/MFA.
- Verify account isolation, unknown-name spray, aliases/whitespace, successful legitimate sign-ins, staff MFA, separate enrollment and recovery, invalid/replayed codes, bounded state, concurrency and fixed-window rollover. Retain existing browser and Java regressions.

## Design

Use per-process, synchronized fixed-minute counters and separate nonblocking concurrency permits. Each existing account has eight attempts per minute; unknown names share ten dummy-password verification attempts. At most 28 account keys (eight fixtures and twenty synthetic participants) are tracked in one minute. No role-based bypass. Sign-in saturation and invalid credentials return the same generic 401; the UI advises trying again after a minute. Unknown usernames are not retained. This avoids a distinct HTTP enumeration signal, not a guarantee of constant response timing.

Invitation and recovery each have a separate eight-attempt-per-subject budget, up to twenty recovery subjects and forty enrollment subjects per minute (to allow one expired cohort to be replaced within a window), and independent concurrency cap. Resolve a syntactically valid code's digest against the corresponding eligible record before charging a subject. Invalid, expired or superseded codes fail without password work; enrollment retries for an already-used invitation retain their existing semantics. Throttled invitation or recovery attempts return 429 with a conservative 60-second retry hint. Never retain raw credentials or tokens in limiter state. Admission is not authorization: the transactional service must recheck all conditions.

Login verification uses at most four concurrent permits (supporting the existing four-role local walkthrough); enrollment and recovery each use at most two. A rejected or failed attempt releases its permit. Excess work fails immediately; a sustained local connection/lookup flood can still cause temporary resource contention. A targeted account can exhaust its own budget, and restarting the local process clears counters. These are bounded single-instance rehearsal controls, not public availability guarantees; distributed limits, network edge controls and measured production capacity remain later design decisions. Do not infer public release approval or collect real identity/retention data.
