# A01 control and test evidence

**12 December 2026 · Partial · Registered assessment outstanding**

The internal demo has regression evidence for each of the six boundaries in the [preliminary threat model](INTERNAL_ASSURANCE.md#preliminary-threat-model-documented-architecture-not-source-validated). This inventory supports an independent review of the controls. It grants no security sign-off. Keep recruitment and real-money functions disabled.

## Scope and evidence standard

Review [merged PR #32](https://github.com/animitchel/project-forecast/commit/71ae5acc85e88bb7c31c76dd0d89746b8f53b466) against the [security requirements](SECURITY_REQUIREMENTS.md). For each boundary, identify the expected behaviour, an implementation reference, a repeatable test and what the evidence covers. Keep individual findings, personal information and diagnostics in restricted evidence outside Git.

The local Standard setup check accepted the repository root on a clean checkout of the same tracked tree (`b7451e58f77c2f49fb0a7f843a60514e46b57f76`). The local commit differs from the GitHub merge commit. The setup check did not launch a scan or issue a scan ID. No registered report was available for this review. The [earlier timeout](INTERNAL_ASSURANCE.md#observed-independent-checks) remains a separate event.

## Regression evidence

The [PR #32 verification job](https://github.com/animitchel/project-forecast/actions/runs/49008787229/job/150742625023) recorded 41 Java tests with zero failures, errors or skips. The per-suite totals were 11 trading, 19 pilot, 9 settlement, 1 credential limits and 1 login CSRF. Six browser journeys and the recovery drill also passed. The 100 quota races are iterations inside one pilot test. The nine settlement results include YES, NO and VOID runs of the same parameterised test. Use the [post-merge run](https://github.com/animitchel/project-forecast/actions/runs/49009385199) for the exact main revision.

### Merged candidate verification

On 12 December 2026, [CI run 67](https://github.com/animitchel/project-forecast/actions/runs/49011502306) checked out `94a0298b465c549bd2a942ebeccfc5f0f7920d6d` on `main` after PR #33. Use this revision when reconciling the control mapping with the registered assessment.

| Evidence | Result on this revision | Remaining review |
| --- | --- | --- |
| [Backend and browser verification](https://github.com/animitchel/project-forecast/actions/runs/49011502306/job/150751647446) | All 41 Java tests passed with no skips. The five suite totals matched PR #32. All six browser journeys passed. | Record a source review decision for each boundary below. The test totals alone cannot establish coverage. |
| Recovery and database roles in the same job | The restore drill verified a partial payout, remaining collateral and one pilot account grant. Credential scope checks and the separate migration and runtime step passed. | Check recovery targets and access controls in the intended environment. |
| AMD64 verification, [ARM64 build](https://github.com/animitchel/project-forecast/actions/runs/49011502306/job/150751647664) and [advisory database comparison](https://github.com/animitchel/project-forecast/actions/runs/49011502306/job/150753770321) | Both image jobs passed and used matching advisory archive digests. | Track residual package decisions under [A03](A03_ASSURANCE_REVIEW.md#open-work-and-closure-criteria). Image checks do not assess application source. |

No registered report or independent decision was available for this revision. All six source review decisions remain pending. If a report covers another revision, record the changed files and affected boundaries in the restricted register. Obtain reviewer confirmation of coverage or repeat the affected checks before carrying a decision forward.

## Control mapping

| Boundary | Behaviour observed in source | Existing regression evidence |
| --- | --- | --- |
| Identity and sessions | [LocalSecurity] and [StaffAuthentication] apply role checks and staff authentication. Successful login initialises the replacement CSRF token. [PilotSessionWrites] checks session revision inside the write transaction. | [LoginCsrfTest] checks rotation before a follow-up request. [CredentialLimitsTest] covers admission windows. [PilotRehearsalTest] exercises both recovery orderings and 100 fresh-session support races. [Staff browser journey] checks MFA and permissions. |
| Audience and eligibility | [ExchangeApi] uses the authenticated identity for trading and private reads. [TradingEngine] applies the audience and active rehearsal policy. [PilotRehearsal] records enrolment and the initial grant. | [Trading browser journeys] cover ownership, idempotency and private history. [PilotRehearsalTest] checks default denial, eligibility acknowledgements, invitation replay, the cohort limit and expiry. |
| Staff publication, resolution and recovery | [StaffMarkets] separates authorship from review and records transitions. [Resolutions] checks review decisions. [PilotRehearsal] ties recovery to an account case. | [Staff browser journey] checks recorded actors and transitions. [SettlementTest] covers challenge review, deadlines and conflicts. [Pilot browser journey] exercises recovery and prior-session revocation. |
| Matching, collateral and journal | [TradingEngine] orders commands within transactions and checks request identity. [CreditLedger] records paired account movements. | [TradingEngineTest] covers price and time priority, duplicate commands, concurrent spending, fill and cancellation ordering, rollback and replay. [PilotRehearsalTest] checks account and reserve reconciliation. |
| Payout and operational resumption | [Settlement] reconciles planned redemptions. [PilotIncidents] requires an independent decision and a current reconciliation before resumption. | [SettlementTest] exercises YES, NO and VOID across restart and replay, and atomic rollback. [Resolution browser journey] checks settlement receipts. [PilotRehearsalTest] covers stale decisions and concurrent approval. |
| Local database, recovery and build environment | The [database launcher] limits password inheritance by operation. The [CI workflow] verifies the local demo and both platform images. | [Launcher checks] exercise credential scopes. [TradingEngineTest] checks database role permissions. The [A03 review](A03_ASSURANCE_REVIEW.md) separates the recovery drill, build checks and outstanding target evidence. |

## Evidence needed to complete A01

1. **Technical owner.** Record a registered assessment identifier, reviewer, scope, revision, exclusions and completion status in the restricted register. Reconcile any difference between the assessed revision and the proposed candidate.
2. **Source reviewer.** Validate the six boundaries against the accepted requirements, including sensitive data handling, logs, retention and audit access. Record the decision and supporting evidence for each control. A test link alone cannot establish complete coverage.
3. **Technical owner and reviewer.** Assign each confirmed issue a disposition, owner and retest requirement. Link any narrow remediation to the candidate that was verified. Record unresolved or unassessed items explicitly.
4. **Independent reviewer.** Record a dated conclusion, scope limitations and conditions. Update [the assurance register](INTERNAL_ASSURANCE.md#prioritized-follow-up-register) only from that evidence. A01 contributes to [R3](PILOT_RELEASE_CHECKLIST.md#gates-and-sign-off). It cannot grant the other approvals.

[LocalSecurity]: ../src/main/java/com/projectforecast/web/LocalSecurity.java
[StaffAuthentication]: ../src/main/java/com/projectforecast/web/StaffAuthentication.java
[PilotSessionWrites]: ../src/main/java/com/projectforecast/web/PilotSessionWrites.java
[ExchangeApi]: ../src/main/java/com/projectforecast/web/ExchangeApi.java
[TradingEngine]: ../src/main/java/com/projectforecast/TradingEngine.java
[PilotRehearsal]: ../src/main/java/com/projectforecast/web/PilotRehearsal.java
[StaffMarkets]: ../src/main/java/com/projectforecast/web/StaffMarkets.java
[Resolutions]: ../src/main/java/com/projectforecast/web/Resolutions.java
[CreditLedger]: ../src/main/java/com/projectforecast/CreditLedger.java
[Settlement]: ../src/main/java/com/projectforecast/Settlement.java
[PilotIncidents]: ../src/main/java/com/projectforecast/web/PilotIncidents.java
[LoginCsrfTest]: ../src/test/java/com/projectforecast/web/LoginCsrfTest.java
[CredentialLimitsTest]: ../src/test/java/com/projectforecast/web/CredentialLimitsTest.java
[PilotRehearsalTest]: ../src/test/java/com/projectforecast/web/PilotRehearsalTest.java
[TradingEngineTest]: ../src/test/java/com/projectforecast/TradingEngineTest.java
[SettlementTest]: ../src/test/java/com/projectforecast/web/SettlementTest.java
[Staff browser journey]: ../web/tests/workflow.spec.ts
[Trading browser journeys]: ../web/tests/trading.spec.ts
[Pilot browser journey]: ../web/tests/pilot.spec.ts
[Resolution browser journey]: ../web/tests/zz-resolution.spec.ts
[database launcher]: ../local/with-db.sh
[CI workflow]: ../.github/workflows/ci.yml
[Launcher checks]: ../local/test-with-db.sh
