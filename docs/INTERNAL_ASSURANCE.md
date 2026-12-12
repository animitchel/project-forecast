# Internal security and operational assurance baseline

**12 December 2026 — [Consolidated A03 review](A03_ASSURANCE_REVIEW.md).** Internal regression evidence is available through PR #31. A03 remains partial. Target verification and independent review are pending. The records below describe their own revisions.

**11 December 2026 — PARTIAL / HOLD.** Source baseline: merged `main` at `e2b28bf353e312392b3533099e80480faa607231`. Owner: Mitchel Ani, technical and product/operations coordination. Internal fictional markets, synthetic accounts and free virtual credits only. This is an engineering evidence inventory, not a completed security audit or permission to recruit external participants.

**12 December 2026 — [A01 control evidence](A01_CONTROL_EVIDENCE.md).** Repository setup validated and the six preliminary boundaries were mapped to implementation and test references. Registered assessment and independent decisions remain pending.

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

## A03 supply-chain and runtime review

**12 December 2026 — PARTIAL / HOLD.** Reviewed merged `main` at `17615189ef4e7bf1bdc1f5529d92537ee07e13c0` and its [successful CI run](https://github.com/animitchel/project-forecast/actions/runs/48930174438). Detailed inventories, redacted results and triage remain outside Git under `PF-A03-2026-12-12-1761518`. Advisory matches identify components to review. They do not establish exploitability in this rehearsal.

| Area | Evidence and remaining work |
| --- | --- |
| Database image | The cached ARM64 image and current registry tag resolved to different indexes. [Grype](https://github.com/anchore/grype/releases/tag/v0.122.1) with the 11 December database scanned the cached image and current AMD64 and ARM64 manifests. The [Debian tracker](https://security-tracker.debian.org/tracker/) confirmed available base package fixes across all three. The [PostgreSQL 18 advisory list](https://www.postgresql.org/support/security/18/) showed fixes through 18.7, the configured tag. CI did not log the resolved digest, so neither index can be attributed to that run. |
| Build and test runtimes | Compared hosted and local inputs with [OpenJDK](https://openjdk.org/groups/vulnerability/advisories/2026-10-20), [Node.js](https://nodejs.org/en/blog/vulnerability/december-2026-security-releases) and [Chrome](https://chromereleases.googleblog.com/) releases. Local Maven and shell Java differed. Local and hosted Node versions preceded the December security release. Review the Playwright shell separately from desktop Chrome. The [runner inventory](https://github.com/actions/runner-images/blob/ubuntu24/20261129.29/images/ubuntu/Ubuntu2404-Readme.md) describes the base image only. |
| Actions and provenance | All three workflow pins matched upstream release commits and logged downloads. [npm audit](https://docs.npmjs.com/cli/v11/commands/npm-audit/) flagged production dependencies in all three upstream lockfiles. Static inspection of shipped scripts could not establish exact affected versions or reachability. All 71 frontend lockfile entries had SHA-512 integrity values. CI uses read-only contents access and disables checkout credential persistence. Caches, downloaded tools and build outputs lack an independently verified end-to-end provenance record. |
| Configuration and history | Reviewed loopback bindings, session defaults, database roles and credential handling. The wrapper passes all three database credentials to child commands, so the local process tree remains trusted. Check narrower credential scope before broader use. Checksum-verified [Gitleaks v8.30.1](https://github.com/gitleaks/gitleaks/releases/tag/v8.30.1) found no matches with full redaction across all 46 commits reachable from this merge. Other refs, unreachable objects, local files outside Git and hosted logs were outside the history scan. |

The database image was prioritized first. Action bundle review and verification in the intended environment remain pending. This review leaves A01 and all release gates unchanged.

### PostgreSQL image remediation

**12 December 2026.** Starting from merged `4cb5e57`, built the [patched database image](LOCAL_DATABASE_SECURITY.md#refreshing-the-database-image) for Linux AMD64 and ARM64. Compared each with its pinned upstream platform image using the same Grype 0.122.1 database dated 11 December. On each platform, 75 package/advisory pairs with available fixes cleared, with no new matches. The remaining 324 pairs per platform were classified as unfixed or marked for no fix. These are scanner matches, not counts of distinct vulnerabilities or validated exposures.

The build rejected a mismatched snapshot hash. A disposable ARM64 database preserved a synthetic record across container replacement. All 37 Java tests, the backup/restore drill, frontend build and six browser tests passed. Restricted evidence reference `PF-PG-2026-12-12-4cb5e57`. A03 stays open for residual triage, other runtime and Action dependencies, and target environment verification.

### Java and Node runtime alignment

**12 December 2026.** Starting from [merged main](https://github.com/animitchel/project-forecast/actions/runs/48935460593), selected Temurin 25.0.5.1+2 and Node 24.24.0 for local verification and CI. Verified the macOS ARM64 archive checksums against publisher metadata. The [runtime checks](CI.md#runtime-maintenance) rejected the previous shell Java, Maven JVM and Node versions individually before database credential creation. A frontend install under the old Node failed its engine check. These checks cover the documented project commands. The runner's internal Action runtimes, bundled dependencies, Playwright browser and release environment remain separate A03 work.

### GitHub Actions dependency review

**12 December 2026 — partial.** On merged `13ecaf2`, all three full commit pins matched the [latest stable releases checked](CI.md#action-maintenance). [OSV](https://google.github.io/osv.dev/post-v1-querybatch/) returned zero matches for the three tags and three commits. Production-only npm audits of the upstream lockfiles still reported advisory matches for each Action. The shipped JavaScript and upstream source were reviewed separately. Lockfile results alone cannot confirm which vulnerable functions execute.

The workflow now bypasses the Node version-file parser, narrows Maven cache inputs and requires verification for Temurin downloads. Checkout retains read-only access and no persisted credentials. No upstream bundle changed. Reassess advisory applicability and compare shipped bundles when new releases appear. Detailed evidence remains restricted under `PF-ACTIONS-2026-12-12-13ecaf2`. A03 and release approvals remain open.

**12 December 2026, after PR #28.** The [Action provenance review](ACTIONS_PROVENANCE.md) matched all 49 retained distribution files to their commit archives. Upstream distribution checks passed. A separate Node build audit failed. The three production audits contained 16 distinct advisory IDs. Independent build verification, residual dispositions and signing eligibility remain open.

### Browser dependency review

**12 December 2026.** Compared merged `6a04e71` with [Playwright 1.66.0](https://github.com/microsoft/playwright/releases/tag/v1.66.0). The [release manifest](https://github.com/microsoft/playwright/blob/v1.66.0/packages/playwright-core/browsers.json) advances Chrome Headless Shell from 159.0.8154.6 (revision 1255) to 160.0.8195.19 (1259). The latter version launched in an isolated macOS check. The [9 December Chrome announcement](https://chromereleases.googleblog.com/2026/12/early-stable-update-for-desktop_01645175185.html) covers early stable desktop builds. It cannot establish the security status of the test shell.

The updated npm lockfile audit returned zero advisory matches. Registry signatures verified for 45 locally installed packages, with 18 verified attestations. These results exclude the separate browser download. The optional Vite watcher received a macOS file event with its install script denied. Restricted evidence reference `PF-BROWSER-2026-12-12-6a04e71`. A03 remains partial and independent accessibility sign-off is pending.

**12 December 2026, after PR #29.** The [browser review](BROWSER_PROVENANCE.md) records the two platform comparisons and managed test checks. The [candidate run](https://github.com/animitchel/project-forecast/actions/runs/49001394778) compared archive bytes without executing them. Verify the actual version and regression results on the intended platform. Publisher authentication, host dependencies and independent review remain open.

## Consolidated A03 retest

**12 December 2026 — PARTIAL / HOLD.** Retested PRs #21–24 together on merged `f0b494ee10d49300835bf041dbfd9684d4c2ff9d`. [Hosted Linux CI](https://github.com/animitchel/project-forecast/actions/runs/48940794075) passed. The local ARM64 run used cached image layers matched to the previous review. Both runs passed 37 Java tests, the restore drill, frontend build and six browser journeys including 17 axe checks. Detailed evidence is restricted under `PF-A03-RETEST-2026-12-12-f0b494e`.

**Cold build correction.** Fresh builds of merged main failed closed on both architectures. The midnight archive cutoff returned different signed metadata. The [exact archive entry](LOCAL_DATABASE_SECURITY.md#refreshing-the-database-image) reproduced the previously reviewed InRelease file byte for byte. The correction changes only the timestamp in the build recipe. Both uncached builds passed the unchanged signature and checksum checks. The ARM64 package inventory matched the cached build and a synthetic record survived container replacement.

| Area | Verified for the internal demo | Remaining risk and next check |
| --- | --- | --- |
| PostgreSQL | With Grype 0.122.1 data dated 12 December, the corrected AMD64 and ARM64 images each cleared 75 of 399 upstream package/advisory matches. No new matches appeared. | All 324 residual pairs per platform remained open in the [Debian tracker](https://security-tracker.debian.org/tracker/). No fix was reported. Prioritize higher-severity library exposure review and repeat scans on advisory or image changes. |
| Java and Node | Java and Maven used 25.0.5.1 and Node used 24.24.0 locally and in CI. The hosted log confirmed the Temurin signature step. [OSV](https://google.github.io/osv.dev/post-v1-querybatch/) returned no matches for 92 resolved Maven dependencies. | Maven plugins, preinstalled tools and the full hosted runner remain outside this dependency result. Recheck the intended environment. |
| GitHub Actions | Three pinned commits matched stable releases and hosted downloads. Six direct OSV queries returned no matches. Read-only permissions, disabled credential persistence and the restricted setup inputs remain in place. | All three upstream production lockfiles still had npm matches. Recheck bundled code and applicable paths on upstream fixes. Build provenance remains incomplete. |
| Playwright | Shell 160.0.8195.19 launched locally and CI downloaded revision 1259. The npm lockfile audit was clear. All 45 locally installed packages had verified registry signatures. File watching worked with the optional install script denied. | npm verification excludes the browser binary. Review new shell releases and verify provenance in the intended environment. Automated checks do not close accessibility review. |

The redacted history scan found no matches in 56 reachable commits. At that revision the database wrapper exported all three credentials to child commands. The [credential isolation change](LOCAL_DATABASE_SECURITY.md#operation-scopes) limits inheritance by operation. Verify the launcher fixtures, repeated packaged migration, runtime demo, administrator TCP denial, recovery and browser journeys on the exact candidate. Local file and Docker access remain trusted. The technical owner must document residual dispositions, verify target inputs and obtain independent review before relying on A03 for a pilot. No risk acceptance or release approval is implied.

### PostgreSQL residual review

**12 December 2026 — PARTIAL / HOLD.** The [residual review](POSTGRES_SUPPLY_CHAIN_REVIEW.md) reconciled the corrected reports to 130 distinct IDs per platform, including 27 Critical or High. No supported Trixie fix was identified for the priority set. The [PR #26 main run](https://github.com/animitchel/project-forecast/actions/runs/48991713857) passed the credential isolation and regression checks. Its AMD64 image config digest differs from the recorded scan target. Fresh target scans, applicability evidence and independent review remain open.

### Automated image verification

The [container checks](CI.md#postgresql-image-verification-requirements) compare the tested AMD64 image and a native ARM64 build to their respective bases. Review the exact commit's two scan steps and common database job together. A green comparison cannot close the historical digest discrepancy retroactively. Preserve restricted evidence and independently verify the intended pilot image, build chain and outstanding advisories before any A03 conclusion.

### Concurrent support submissions after login

**12 December 2026.** The [failed job](https://github.com/animitchel/project-forecast/actions/runs/49001146684/job/150717938600) observed one 201 and three 403 responses. Its unchanged retry passed. A local simulation using the resolved Spring Security 7.0.9 CSRF filter, session repository and authentication strategy reproduced three denials when four first token reads overlapped before storage. Without forcing that ordering, 27 of 100 trials rejected at least one submission. Resolving the deferred replacement during login admitted all four through CSRF validation in 100 of 100 comparison trials. These are filter simulations, separate from database quota tests. The historical job did not log its precise rejection cause.

The [login regression](../src/test/java/com/projectforecast/web/LoginCsrfTest.java) failed with the original success handler and passed after the fix. The [integration suite](../src/test/java/com/projectforecast/web/PilotRehearsalTest.java) repeats the quota race in 100 fresh sessions, closing the three cases and moving the fixture clock forward one hour between rounds. It separately covers shared quotas across sessions, rejection of stale or missing tokens and account recovery. The [browser journey](../web/tests/pilot.spec.ts) starts with zero cases for its second participant and requires three creations and one conflict.

## Prioritized follow-up register

| ID | Priority | Open work and required evidence | Owner / status |
| --- | --- | --- | --- |
| A01 | Before internal assurance conclusion | Recover or obtain a registered source assessment, validate the preliminary threat model against code, review all enforcement boundaries and triage confirmed findings. A workbench startup timeout is not a clean scan. | Mitchel Ani. [Control mapping](A01_CONTROL_EVIDENCE.md) available. Registered report outstanding. |
| A02 | Before relying on mandatory CI | Resolve repository required-check capability without changing repository visibility. If the available plan permits, explicitly approve and configure a required CI check in a separate settings review; until then, check the exact PR run before merging and the resulting `main` run after merging. | Mitchel Ani; open, plan restriction observed. |
| A03 | Before approved pilot environment | Resolve or document residual image, runtime and Action advisory matches. Verify build provenance, credential scope and actual target environment inputs, then retest. | Technical owner; partial, see [evidence and closure criteria](A03_ASSURANCE_REVIEW.md#open-work-and-closure-criteria). |
| A04 | Before independently approved pilot | Appoint independent security and accessibility reviewers; test the intended environment, document recovery targets, support coverage and incident roles, and obtain written sign-off on applicable conditions. | Mitchel Ani, reviewers to be named; open. |
| A05 | Before external participation | Confirm operating entity, appoint counsel, obtain written legal review and resolve age/location, identity handling and retention decisions. | Mitchel Ani, qualified counsel pending; HOLD. |

Priorities above describe engineering sequencing. The 11 December baseline ended before registered source validation. The initial 12 December retest covered PRs #21–24. The [consolidated review](A03_ASSURANCE_REVIEW.md#verification-after-pr-37) separates the PR #31 snapshot from the checks through PR #37. The [next proposed product task](MVP_ROADMAP.md#next-internal-product-task) can proceed with fictional accounts while the assessment and independent decisions remain open. Create narrow remediation work for confirmed issues and record regression evidence and independent review as appropriate. R1–R8 remain pending under the [release checklist](PILOT_RELEASE_CHECKLIST.md), and real-money operation remains disabled.
