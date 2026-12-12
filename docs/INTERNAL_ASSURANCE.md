# Internal security and operational assurance baseline

**11 December 2026 — PARTIAL / HOLD.** Source baseline: merged `main` at `e2b28bf353e312392b3533099e80480faa607231`. Owner: Mitchel Ani, technical and product/operations coordination. Internal fictional markets, synthetic accounts and free virtual credits only. This is an engineering evidence inventory, not a completed security audit or permission to recruit external participants.

## Scope and acceptance criteria

Complete a registered read-only source assessment across identity, eligibility, orders, matching, ledger, resolution, pilot operations and supply chain; validate each candidate against the actual enforcement point and its callers; retain sensitive details in restricted evidence outside Git. Separately verify current dependency advisories, tracked-source secret patterns, isolated regression and recovery behavior, and repository verification controls. Record evidence, limitations, prioritized follow-ups and retest results. Do not change production infrastructure, collect real participant data, publish detailed findings, or relax authorization and release gates. No confirmed source finding means no speculative patch.

## Preliminary threat model (documented architecture, not source-validated)

This map derives from the [architecture](SYSTEM_ARCHITECTURE.md), [local prototype](LOCAL_PROTOTYPE.md), [browser experience](STAGE_2_VIRTUAL_EXPERIENCE.md), [settlement](STAGE_3_RESOLUTION.md), [rehearsal](STAGE_4_PILOT_READINESS.md), and [CI](CI.md). It identifies the boundaries and abuse cases to validate; it does not establish that their controls are effective.

| Boundary / asset | Actor and plausible threat | Intended control and verification target |
| --- | --- | --- |
| Browser to loopback API; session and account state | Anonymous or registered synthetic participant attempts takeover, session replay, forgery or recovery abuse | Password hashing, staff TOTP, server session, CSRF, rate limits, single-use recovery and prior-session invalidation; check actual endpoint enforcement and concurrency. |
| Fixture and rehearsal audiences | Trader attempts cross-account reads, cancellation, or entry outside their permitted audience or window | Authenticated principal and server-side ownership/eligibility checks; inspect all reads and writes, including during pause. |
| Staff publication, resolution and recovery boundaries | Operator or staff identity attempts unauthorized actions or bypasses independent review | Distinct roles, immutable rules, challenge/approval constraints and audit records; verify transition, stale/replay and self-approval behavior at the write boundary. |
| Matching, collateral and journal | Participant attempts overspend, duplicate commands, adverse race, self-trading or invalid quantity | PostgreSQL transactions, integer accounting, deterministic order priority, locks, request idempotency and immutable balanced ledger; verify concurrent and interrupted execution. |
| Payout and operational resumption | Staff or participant attempts duplicate settlement, unsafe reopening or alteration of evidence | Frozen payout plan, uniquely recorded redemption, reconciliation, immediate pause and independent resumption with current checks; verify actual lock ordering and atomic rollback. |
| Local setup, databases, backups and CI | Source reader, local process or dependency compromise exposes credentials or alters verification | Owner-only ignored credentials, loopback binding, disposable test schemas, pinned review workflow, read-only CI permissions and restricted evidence handling; inspect secret handling, dependency provenance and environment assumptions. |

No external APIs, payment integration, customer identity proofing, production hosting or live financial custody are in the authorized review scope. The local workstation, database administrator, dependency registries and hosted CI are distinct trusted or supply-chain environments; synthetic checks do not prove production isolation or resilience.

## Observed independent checks

| Check | Result / coverage | Limitations |
| --- | --- | --- |
| Source identity | Remote `main` fetched; tracked checkout tree matched the merge. | Current snapshot, not history or untracked local data. |
| Hosted regression | [Main CI run 48776033786](https://github.com/animitchel/project-forecast/actions/runs/48776033786) succeeded for `e2b28bf`. Logs: 29 Java tests, 6 browser tests and interrupted payout/grant restore drill. | Existing checks provide regression evidence for covered behavior, not independent exploit validation. |
| Independent local regression | Fresh archived checkout and uniquely named disposable Compose database on a separate loopback port. `FORECAST_RESTORE_DRILL=1 mvn -B -ntp clean verify`: 29 passed; `npm ci`, frontend production build and `npm test`: 6 passed, including the existing 17 accessibility scan points. Restore and disposable-container/volume cleanup succeeded. | Exercises existing ownership, MFA, CSRF, concurrency, replay, recovery, pause/resumption and settlement scenarios; not an adversarial source assessment or a production recovery-time measurement. |
| Public Maven advisories | Resolved 92 compile/runtime/test artifacts using `mvn dependency:list`; queried published coordinates and exact versions with [OSV querybatch](https://google.github.io/osv.dev/post-v1-querybatch/). Zero matching query inputs. | Point-in-time database coverage only; does not prove absence of unknown flaws or cover JDK/container OS packages. |
| Public npm advisories | `npm audit --package-lock-only --json` succeeded for the committed frontend lockfile including dev dependencies; registry reported 71 dependencies and zero advisories. | Registry coverage only; no behavioral or package provenance guarantee. [npm audit documentation](https://docs.npmjs.com/cli/v11/commands/npm-audit/). |
| Pinned workflow actions | Checked the three public action release versions and corresponding pinned commit hashes via OSV (6 queries, zero matches). | Does not scan all bundled transitive action code, runner images, or future releases. |
| Secret patterns | [Gitleaks v8.30.1](https://github.com/gitleaks/gitleaks/releases/tag/v8.30.1), release archive checksum verified; `gitleaks dir` over a fresh tracked Git archive with full redaction. Exit 0, zero detected leaks. | Current tracked tree only; not proof that credentials never existed in history or ignored local files. No actual credentials were read or contacted. |
| Repository controls | GitHub branch endpoint returned `protected: false` for `main`; workflow settings reported default read permissions and no workflow-initiated PR approvals. Branch rules API returned HTTP 403 with a plan/visibility restriction. | Required merge checks cannot be assumed. Settings were not modified; do not make the repository public to bypass the restriction. |
| Registered source assessment | **Not completed.** Codex Security Standard workbench startup timed out after 300 seconds without returning a scan ID or report. | No authenticated scan context was available; no claim of source audit coverage, confirmed source findings, or a completed threat model. |

Public advisory and upstream tool evidence checked 11 December 2026 using the linked primary sources. Record only aggregate results in Git; keep raw manifests, redacted scanner output and any future detailed findings in the restricted evidence register outside Git. Findings may be added only after validation and owner review.

## Independent remediation retest

**12 December 2026.** Verified the four merged remediations in a fresh loopback rehearsal archived from `8063366257b8821317b8ca8cb923e555f74e1fae`, which includes PRs #15–18. A fresh reviewer traced each control in source. The isolated run passed 37 Java tests, six browser tests, the frontend build and the backup/restore drill. [GitHub CI for the same commit also passed](https://github.com/animitchel/project-forecast/actions/runs/48927999072).

| Control | Result in the synthetic rehearsal |
| --- | --- |
| PostgreSQL authentication and least privilege | **Verified.** Database authentication and privilege regressions passed with the restricted runtime role and separate migration identity. |
| Credential admission isolation | **Verified.** Unrelated trader and MFA staff sign-ins remained available with exhausted account and unknown-name budgets. Separate enrollment and recovery allowances and concurrent work limits passed. |
| Atomic session revocation | **Verified.** Both recovery/write transaction orderings passed. A stale write left no order or balance change when recovery committed first. Fresh-session cancellation remained available during a pause. |
| Bounded support queue | **Verified.** Pagination, concurrent intake, and account recovery with a full routine queue passed. The V11-to-V12 upgrade preserved existing cases and replies and indexed pending cases. |

The support list and intake are bounded. The separate support metrics still aggregate retained case history and need performance evidence before any broader availability claim. Detailed evidence is in the restricted local register under `PF-RETEST-2026-12-12-8063366`. The registered source assessment, independent release sign-offs and written counsel review remain pending. The synthetic rehearsal remains on **HOLD** for external participation.

## Prioritized follow-up register

| ID | Priority | Open work and required evidence | Owner / status |
| --- | --- | --- | --- |
| A01 | Before internal assurance conclusion | Recover or obtain a registered source assessment, validate the preliminary threat model against code, review all enforcement boundaries and triage confirmed findings. A workbench startup timeout is not a clean scan. | Mitchel Ani; blocked on registered scan context. |
| A02 | Before relying on mandatory CI | Resolve repository required-check capability without changing repository visibility. If the available plan permits, explicitly approve and configure a required CI check in a separate settings review; until then, manually verify the exact PR and `main` CI runs before merging. | Mitchel Ani; open, plan restriction observed. |
| A03 | Before approved pilot environment | Review container/base OS, runtime and bundled action dependencies, build provenance, historical secret exposure and runtime configuration in an authorized scope. Keep scanned inputs and dates with the evidence. | Technical owner; open. |
| A04 | Before independently approved pilot | Appoint independent security and accessibility reviewers; test the intended environment, document recovery targets, support coverage and incident roles, and obtain written sign-off on applicable conditions. | Mitchel Ani, reviewers to be named; open. |
| A05 | Before external participation | Confirm operating entity, appoint counsel, obtain written legal review and resolve age/location, identity handling and retention decisions. | Mitchel Ani, qualified counsel pending; HOLD. |

Priorities above describe engineering sequencing. The 11 December baseline ended before registered source validation. The 12 December retest records scoped verification for the four merged remediations. Create narrow remediation work for confirmed issues and record regression evidence and independent review as appropriate. R1–R8 remain pending under the [release checklist](PILOT_RELEASE_CHECKLIST.md), and real-money operation remains disabled.
