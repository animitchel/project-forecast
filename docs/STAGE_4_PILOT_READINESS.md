# Stage 4 pilot readiness

Confirmed on 3 December 2026. Mitchel Ani owns technical work, product/operations, legal/compliance coordination, finance and pilot support. Qualified counsel and the legal operating entity still need to be recorded. The team approved taking Lagos State, entertainment only, up to 20 invited adults and a two-week window to counsel as a proposal. Written review and the release evidence are required before recruiting anyone.

## Acceptance criteria

- The default application rejects cohort activation, invitations and enrollment. An explicit loopback-only rehearsal can be activated for 14 days by a separate MFA-authenticated operator. It has a dedicated fictional entertainment market and a maximum of 20 synthetic accounts and active invitations combined.
- An expiring single-use invite grants one synthetic account and 1,000 free virtual credits only after the server checks the synthetic adult/Lagos policy and current terms and privacy acknowledgements. Store only the token hash. Commit the password hash, acknowledgements, redemption and issuance posting atomically. A retry cannot create a second account or grant.
- Recheck membership, cohort window, category and terms at every new pilot trade. Use the PostgreSQL market and policy locks to make pauses take effect consistently. Keep rehearsal and fixture market audiences disjoint. Preserve portfolio access, cancellation, challenges and settlement during a pause.
- Rehearse support and password recovery with synthetic cases. The operator issues expiring one-time recovery codes after simulated account verification. Reset invalidates prior sessions and creates no credits. Staff resolution authority stays separate from the rehearsal operator.
- Verify default denial, policy boundaries, invite reuse and concurrency, issuance conservation, pause and exits, recovery, mobile and keyboard use, constrained-network use, and backup/restore with synthetic data. No email delivery, personal identification, external invitations or cloud deployment are part of this change.

### Recovery and concurrent writes

A successful password reset takes effect at database commit. A request from a prior pilot session may commit before recovery, or it must be rejected before any write if recovery commits first. Apply this rule to pair commands, orders, cancellations, challenges and new support cases. Take a shared lock on the pilot member row at the start of the write transaction and check the authenticated revision while holding it. Recovery already takes an exclusive lock on that row before consuming the code and updating the account. Market, policy and trader locks remain in their existing order within the write transaction.

Acceptance checks cover both lock orderings in PostgreSQL. When recovery holds the member lock first, the stale write must return unauthorized and leave balances, orders and command history unchanged. When the write holds the lock first, recovery waits for its commit and exactly one write remains recorded. After recovery, a fresh session can still cancel an existing order during a pause. Recovery changes neither the credit grant nor the trading rules.

### Concurrent requests after login

Requirements and acceptance, 12 December 2026. Four first writes sharing a fresh authenticated session must reach the routine case quota. Starting with two routine cases, require one 201 and three 409 responses, exactly three persisted cases and an independent account recovery slot. Compare sequential, pre-initialised and independent sessions. Require 100 consecutive fresh-session races with no retries, plus concurrent browser requests. Missing, invalid and pre-login CSRF tokens must still be denied without creating cases. Retain the existing recovery, expired-session and rolling-hour checks. No token, cookie or password values belong in diagnostics.

### Bounded support queue

The participant sees their own cases. The operator opens the pending queue by default and can switch to closed history. Each response returns at most 20 cases in descending case ID order. An exclusive cursor retrieves older cases. Poll the newest participant and open operator pages and fetch older and closed pages on demand. Keep existing messages and replies in their append-only tables. Index the pending queue separately so reading it does not scan closed history.

Allow one open account-access case and three open routine cases per participant. Admit at most three routine cases in a rolling hour, including closed cases. Lock the pilot member row exclusively before checking session revision and quota, and update the pending queue in the same transaction as the case or reply. Account-access cases use their own allowance so a full routine queue leaves recovery available. Support remains available after the trading window.

Verify stable page boundaries and role scoping, concurrent submissions at the limit, the rolling limit after replies, and successful account recovery with a full routine queue.

## Implementation decisions

- Keep the pilot authorization separate from the synthetic policy. The rehearsal uses existing local web infrastructure and an additional explicitly enabled mode. Participant decisions are synthetic inputs, not age or location verification. The repository has no implementation for approving customers for a public pilot.
- Use PostgreSQL for eligibility, one-time grants, and policy state. Retain the existing market writer, double-entry journal, HTTP rate limits, staff MFA and resolution roles. The pause holds new reservations and pair commands while allowing existing liabilities to run through normal cancellation and settlement.
- The operator copies synthetic invite and recovery codes to a separate browser profile. Codes are never sent by the app. Use a short-lived recovery code after checking the synthetic support case. Actual proofing, notices, retention, operations coverage and lawful hosting require review.

## Internal rehearsal credit integrity dashboard

The MFA-authenticated pilot operator can inspect a timestamped, read-only reconciliation snapshot after the local rehearsal starts, including during a pause or after the window ends. Disabled or unstarted rehearsals show no measurements. Compute all checks within a single repeatable-read PostgreSQL transaction; scope inputs to synthetic members and the dedicated pilot market, never expose fixture account balances, tokens or credentials.

- Verify one 1,000-credit journal grant per enrolled member and the cohort's total issued credits against available, reserved and collateral balances. Compare each required account with its own signed journal total (missing accounts and offsetting individual discrepancies must fail, even when aggregate totals agree).
- Compare each member's buy reserve against remaining open buy orders and each pilot position's share reserve against remaining open sell orders, in integer units. Check market collateral against both outstanding complete-set sides before a payout plan; after planning, compare collateral to outstanding unredeemed payout obligations, not the original share counts. Flag blocked settlement batches separately.
- Display expected and observed quantities, failing-check counts and clear pause/review guidance. A failed or unavailable snapshot is not a healthy result. This is an observation and rehearsal tool, not an automatic pause, repair, approval or payout mechanism. Existing authorization, cancellation, settlement, and release controls remain unchanged.

Acceptance checks: disabled and unstarted state; healthy grant, mint, order, fill, cancellation and partial/final settlement; incorrect/missing grants or accounts, offsetting ledger mismatches, reserve and collateral discrepancies, failed settlement; denied access by other roles. Rehearse a discrepancy in a disposable test schema, pause new exposure, preserve exits, and verify the UI reports the integrity check without changing state. No production sign-off follows from this snapshot.

## Counsel handoff

Use the [draft counsel packet](PILOT_COUNSEL_PACKET.md) for the review request and the [release checklist](PILOT_RELEASE_CHECKLIST.md) to track evidence and sign-off.

Refer to the [Nigerian source review](NIGERIA_PILOT_REVIEW.md) and [project release gates](REGULATORY_COMPLIANCE.md). Send the proposed operator, complete credit flow, sample entertainment market and resolution rules, draft user notices, fields collected, intended hosting and processor details, limits, support plan and recruitment copy for written review. Obtain an answer on classification, territorial and category scope, age and location checks, permissions, evidence and content rights, data safeguards, and the claims the team can make in recruitment. Record approved versions, date, named reviewers and open conditions in the restricted release register.

The legal entity, consent language, proofing, notice retention, recruitment copy, production account recovery, host and backup targets, and any required authorization remain open. Keep approval records and personal information out of Git. The real-money release gate is separate, including independent sign-off for regulated actions.

## Proposed pilot measures

Agree thresholds and support coverage before recruitment. Initial targets for counsel and product review:

| Measure | Proposed threshold |
| --- | --- |
| First trade | At least 60% of enrolled participants complete a fill in the two-week window. Report enrolled and filled counts. |
| Liquidity | Median time from each filled participant's first eligible order to first fill is under 24 hours. Also report unfilled participants and open orders. |
| Comprehension | At least 80% of survey respondents correctly explain free credits, settlement and VOID. Report response count. |
| Support | At least 90% of cases receive an initial response within one business day. Agree coverage and backup responders first. |
| Safety | Zero ledger discrepancies and zero unauthorized orders. Pause new trading on a credible control failure, preserve the timeline and evidence, and review the pause before resuming. |

Concentrate early liquidity in a few clearly resolvable markets. Allow support and resolution to continue beyond the trading window while challenges and settlement complete. Mitchel Ani coordinates the go/no-go with counsel and records the outcome. The targets above are proposals, not observed pilot results.

## Internal rehearsal performance dashboard

The MFA-authenticated pilot operator can read an aggregate, timestamped performance snapshot once the local rehearsal starts. Disabled/unstarted states have no measurements. Use a repeatable-read PostgreSQL snapshot of the existing synthetic records, not analytics tracking or new identity/survey data. Show the UTC cohort window and the observation time, including after pause or expiry.

| Metric | Definition |
| --- | --- |
| Enrolled | Distinct synthetic members whose acceptance is within the rehearsal trading window and no later than the observation time. Active invitations are not enrollment. |
| Ordering/filled participants | Distinct enrolled members with at least one accepted limit order / at least one matched fill (maker or taker) in the dedicated pilot market during the window. Report filled/enrolled and the count without a fill; no rate if none enrolled. |
| Time to first fill | Per filled participant, elapsed time from earliest accepted order (including subsequently cancelled orders) to earliest fill, timestamped by the taker command. Report median elapsed seconds, averaging the two middle values for even samples; include the sample count and show unavailable for zero filled participants. |
| Order and fill activity | Count accepted orders within the window, their current open/cancelled/filled status, distinct fill records and total shares matched once per fill, not per side. A partial fill counts as a fill regardless of later cancellation. |
| Support | Count cohort cases opened from enrollment through observation, including after trading ends. Open cases lack a reply; closed cases have a reply. Report median elapsed time to reply for closed cases only, with sample count. Do not claim business-day compliance until coverage is agreed. |

Trade activity is restricted to the half-open trading window (start inclusive, end exclusive) and observation time. Current order statuses and support can change after the window. Proposed 60% / 24-hour targets remain provisional context only; this dashboard is not a release decision. Comprehension surveys, production metrics, independent resumption and legal review remain separate.

Acceptance checks: disabled and unstarted, empty enrollment and no-fill samples, distinct makers/takers across multiple matches and retries, cancelled and partially filled orders, exact odd/even medians, fixture-market isolation, support before/after trading cutoff, inactive history, and denied access for other roles. Browser checks confirm display and sample sizes. No modification to trading, recovery, eligibility or ledger state.

## Internal independent trading resumption

An MFA-authenticated `pilot-operator` can immediately pause the active synthetic rehearsal with a reason (1–800 characters). Each pause, including a new incident while already paused, creates a new immutable incident; it supersedes outstanding requests from older incidents. An existing paused rehearsal upgraded from an earlier schema stays paused and must record an incident before requesting resumption. Initial rehearsal start is unchanged.

The operator requests resumption for the current incident with an investigation rationale. Only one undecided, unexpired request per incident is active; a rejected or expired request may be replaced. Requests expire at the earlier of 24 hours after submission and the cohort end. A distinct MFA-authenticated `pilot-resume-reviewer` sees the incident, rationale and aggregate credit integrity checks, but cannot invite, pause, recover accounts, resolve markets or submit requests. No direct operator resume route remains.

The independent reviewer records approval or rejection and rationale. Approval rechecks the current paused state, incident/request identity, expiry, reviewer independence and all current credit integrity checks inside a repeatable-read transaction holding the existing pilot policy lock. Only a healthy available snapshot allows the transaction to write the immutable decision, append the audit event and reopen trading. A failed/unavailable check, concurrent supersession or expired request leaves trading paused; no historical records are rewritten. Rejection leaves trading paused. The latest incident and request history are visible in both restricted workspaces; earlier incidents remain in the immutable database history.

Acceptance checks cover existing and new pauses, request validation and expiry, rejection/retry, supersession, self/unauthorized approval, failed checks, concurrent duplicate decisions, immutable history, and successful resumption. Cancellation, challenges, portfolio access and settlement remain available during a pause. The workflow is internal only and does not clear R8 or any public release gate.

## Synthetic rehearsal runbook

1. Follow the [local browser setup](../README.md#run-the-local-browser-exchange). After migration, use `FORECAST_PILOT_REHEARSAL=true ./local/with-db.sh web` for the loopback web launch and start the frontend in the second terminal. Sign in as `pilot-operator` using the generated password and authenticator key. Use a fresh disposable database or schema for another rehearsal.
2. Start the two-week window. This opens the fixed fictional entertainment fixture shipped with the rehearsal. Staff-authored markets still use the existing author and reviewer workflow. Create an invite and copy its code to the sign-in screen in a separate browser profile. Select the synthetic Lagos/adult fixture and accept both notices. Confirm the account has 1,000 virtual credits and its own ledger entry.
3. Place a limit order, pause as the operator with a synthetic incident reason, and confirm that submitting another order is rejected. Cancel the resting order and check that the reserve is released. Review positions and the market's rule and challenge details. To resume, submit an investigation rationale; use a separate browser profile and generated MFA credentials for `pilot-resume-reviewer`, inspect the request and credit integrity, then approve or reject with a reason. At cutoff, the separate resolution roles can still complete settlement while paused.
4. Open an account support case from the trader's account. Use it to simulate account verification, issue a 15-minute recovery code, reply and close the case, then reset in a separate browser profile. Sign in again and confirm the earlier session is invalidated and the grant is unchanged.
5. Run `FORECAST_RESTORE_DRILL=1 python3 local/test_db.py run` and the browser suite from the README. The restore drill checks an isolated synthetic grant and interrupted payout. The browser walkthrough checks narrow viewports, keyboard navigation, accessibility scans and a throttled connection. See the [accessibility scope](ACCESSIBILITY.md). These checks complement a full pre-launch security and accessibility review.
