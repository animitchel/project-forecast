# Stage 4 pilot readiness

Confirmed on 3 December 2026. Mitchel Ani owns technical work, product/operations, legal/compliance coordination, finance and pilot support. Qualified counsel and the legal operating entity still need to be recorded. The team approved taking Lagos State, entertainment only, up to 20 invited adults and a two-week window to counsel as a proposal. Written review and the release evidence are required before recruiting anyone.

## Acceptance criteria

- The default application rejects cohort activation, invitations and enrollment. An explicit loopback-only rehearsal can be activated for 14 days by a separate MFA-authenticated operator. It has a dedicated fictional entertainment market and a maximum of 20 synthetic accounts and active invitations combined.
- An expiring single-use invite grants one synthetic account and 1,000 free virtual credits only after the server checks the synthetic adult/Lagos policy and current terms and privacy acknowledgements. Store only the token hash. Commit the password hash, acknowledgements, redemption and issuance posting atomically. A retry cannot create a second account or grant.
- Recheck membership, cohort window, category and terms at every new pilot trade. Use the PostgreSQL market and policy locks to make pauses take effect consistently. Keep rehearsal and fixture market audiences disjoint. Preserve portfolio access, cancellation, challenges and settlement during a pause.
- Rehearse support and password recovery with synthetic cases. The operator issues expiring one-time recovery codes after simulated account verification. Reset invalidates prior sessions and creates no credits. Staff resolution authority stays separate from the rehearsal operator.
- Verify default denial, policy boundaries, invite reuse and concurrency, issuance conservation, pause and exits, recovery, mobile and keyboard use, constrained-network use, and backup/restore with synthetic data. No email delivery, personal identification, external invitations or cloud deployment are part of this change.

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

## Synthetic rehearsal runbook

1. Start the loopback web app with `--forecast.pilot-rehearsal=true` and the local browser process. Sign in as `pilot-operator` using the generated password and authenticator key. Use a fresh disposable database or schema for another rehearsal.
2. Start the two-week window. This opens the fixed fictional entertainment fixture shipped with the rehearsal. Staff-authored markets still use the existing author and reviewer workflow. Create an invite and copy its code to the sign-in screen in a separate browser profile. Select the synthetic Lagos/adult fixture and accept both notices. Confirm the account has 1,000 virtual credits and its own ledger entry.
3. Place a limit order, pause as the operator, and confirm that submitting another order is rejected. Cancel the resting order and check that the reserve is released. Review positions and the market's rule and challenge details. At cutoff, the separate resolution roles can still complete settlement.
4. Open an account support case from the trader's account. Use it to simulate account verification, issue a 15-minute recovery code, reply and close the case, then reset in a separate browser profile. Sign in again and confirm the earlier session is invalidated and the grant is unchanged.
5. Run `FORECAST_RESTORE_DRILL=1 mvn verify` and the browser suite from the README. The restore drill checks an isolated synthetic grant and interrupted payout. The browser walkthrough checks a 360-pixel mobile viewport, keyboard onboarding controls and a throttled connection. These checks complement a full pre-launch security and accessibility review.
