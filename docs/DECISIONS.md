# Decisions and open questions

19 November 2026. “Confirmed scope” records the requested direction; it is not legal or market validation. Proposed decisions must be approved before becoming contracts or production architecture.

| ID | Status | Decision and rationale | Revisit trigger |
| --- | --- | --- | --- |
| D001 | Confirmed scope | Nigeria first, Ghana second; focus initial learning and expansion | Legal feasibility or demand contradicts sequence |
| D002 | Confirmed scope | Centralized P2P, naira first | Custody/payment/legal constraints |
| D003 | Confirmed scope | Four categories in shared binary model | Per-category approval or integrity constraints |
| D004 | Confirmed scope | Virtual-credit start; required licences before money | No waiver; implement approved legal conditions |
| D005 | Prior planning preference | Java/Spring Boot, PostgreSQL, Redis, React/TypeScript, Docker | Existing repository, team or deployment evidence |
| D006 | Proposed | Modular monolith; PostgreSQL authority; Redis auxiliary | Measured scale or isolation needs |
| D007 | Proposed | 100-unit complete sets; inventory-backed books; no leverage | Contract review and user comprehension |
| D008 | Proposed | Per-market serialization plus transactional account reserves | Concurrency evidence and performance tests |
| D009 | Proposed | 50/50 VOID payout; retained past fees | Counsel/product contract review |
| D010 | Proposed | 48-hour challenge period; independent reviewer | Applicable requirements and operations capacity |
| D011 | Open | Fee schedule, rounding and rebates | Resolve before fee implementation |
| D012 | Open | Legal entity, competent authorities, territory/category permissions | Resolve before public release as applicable |
| D013 | Open | Custody, payment and identity providers; safeguarding | Licensing and approved procurement |
| D014 | Open | Name/brand, budget, staffing and commercial milestones | Founder decision and research |
| D016 | Confirmed scope | Project Forecast is the internal MVP name. The team will choose the public brand together. | Team branding discussion |
| D015 | Open | Hosting, supported versions, RPO/RTO, performance SLOs | Repository inspection and pilot planning |

## Prototype approvals

On 2 December 2026, D005–D008 were accepted with the local scope in [ADR 001 and ADR 002](LOCAL_PROTOTYPE.md). D011 is zero fees in the local simulation. Fee policy for later stages remains open. D009 and D010 remain settlement proposals. D015 records an open production decision, with the local baseline in ADR 001.

Mitchel Ani owns technical, product/operations, legal/compliance coordination, finance and pilot support work. Qualified counsel and the operating entity are open. D012 and D013 remain open. The [preliminary counsel brief](NIGERIA_PILOT_REVIEW.md) records source evidence and unanswered pilot questions.

**D017 — Accepted for Stage 2 local work, 2 December 2026.** Mitchel Ani approved building an end-to-end browser simulation on the existing exchange with generated local trader and staff accounts and MFA for staff. React/TypeScript and a thin Spring Boot API reuse the existing engine and PostgreSQL. A separate trading service or live streaming would add state coordination before there is a demonstrated need. Polling and local fixture sessions keep this milestone testable. Revisit authentication, production deployment, and update delivery before any approved public pilot. See the [Stage 2 acceptance criteria and decisions](STAGE_2_VIRTUAL_EXPERIENCE.md).

**D018 — Accepted for Stage 3 local work, 2 December 2026.** Mitchel Ani approved the local parts of D009 and D010: 50 credits per outcome share on VOID and a 48-hour challenge window. An independent resolution reviewer adjudicates and explicitly approves the outcome. Historical markets without these terms keep their published rules and assets. They cannot enter automated settlement. Preserving those terms avoids retroactively changing payouts. Use a PostgreSQL payout plan and bounded transactions so an interruption can resume from durable redemptions. Public counsel approval, future fee policies, and exceptional post-settlement appeals remain open. See [Stage 3 acceptance criteria and decisions](STAGE_3_RESOLUTION.md).

**D019 — Accepted for Stage 4 rehearsal, 3 December 2026.** Mitchel Ani approved Lagos State, entertainment only, up to 20 invited adults and two weeks as the proposal for counsel, with the roles recorded above. The default-disabled, loopback rehearsal uses synthetic decisions and an isolated market audience. Keeping the rehearsal and public policy separate avoids relying on a self-attestation or fixture control for real eligibility. Public scope and readiness must be reviewed independently of this change. See the [Stage 4 plan](STAGE_4_PILOT_READINESS.md).

**D020 — Accepted for internal rehearsal, 11 December 2026.** Mitchel Ani approved a read-only pilot operator credit integrity dashboard. Use a consistent database snapshot and existing journal, reserve, collateral and redemption records rather than a new accounting store or automated balance repair. Keep the operator's manual pause authority unchanged; an alert is not automatic suspension or independent resumption approval. See the [rehearsal checks](STAGE_4_PILOT_READINESS.md#internal-rehearsal-credit-integrity-dashboard). Production monitoring and release sign-off remain open.

**D021 — Accepted for internal rehearsal, 11 December 2026.** Mitchel Ani approved aggregate rehearsal performance reporting from existing synthetic records. Use an operator-only read snapshot rather than analytics SDKs or additional personal data; count distinct maker/taker participants and each matched fill once. Measure elapsed support time rather than business-day compliance until coverage is agreed, and leave proposed pilot targets provisional. See the [metric definitions](STAGE_4_PILOT_READINESS.md#internal-rehearsal-performance-dashboard). No public pilot approval follows from synthetic observations.

**D022 — Accepted for internal rehearsal, 11 December 2026.** Mitchel Ani approved independent trading resumption. Supersedes the single-operator resumption arrangement described by D020 while retaining immediate manual pause authority. A separate MFA reviewer can inspect incidents and credit integrity only, and approve or reject a versioned, expiring request; approval checks reconciliation and records the decision atomically with reopening. Rejecting, expiring or superseding a request does not reopen trading. See the [incident recovery workflow](STAGE_4_PILOT_READINESS.md#internal-independent-trading-resumption). Independent production reviewer appointment and R8 sign-off remain pending.

**D023 — Accepted for internal development, 11 December 2026.** Mitchel Ani approved GitHub continuous verification of the local demo. Reuse the existing Compose database, Maven and locked frontend build rather than introducing an external test service or deployment pipeline. Verify the review branch and PR merge candidate with read-only permissions, ephemeral synthetic data and no sensitive artifacts. See the [CI plan](CI.md). Required repository checks, production deployment and release approvals remain separate decisions.

**D024 — Accepted for internal development, 11 December 2026.** Mitchel Ani approved incremental accessibility improvements using the existing frontend and Playwright infrastructure, with WCAG 2.2 AA as an engineering target and a locked test-only axe dependency. Retain functional regression coverage and add keyboard and responsive checks; do not infer conformance or release approval from automated results. See the [accessibility scope](ACCESSIBILITY.md). Independent assistive-technology review and R6 sign-off remain pending.

**D025 — Accepted assessment scope, 11 December 2026.** Mitchel Ani approved an internal security and operational review of the synthetic demo, with detailed evidence restricted and validated, narrowly scoped remediation preferred over speculative patches. The [partial assurance baseline](INTERNAL_ASSURANCE.md) records observed dependency, secret-pattern and CI checks, a provisional threat map, and pending registered source review. No security audit or release gate has been signed off.

**D026 — Accepted for internal development, 11 December 2026.** Mitchel Ani approved authenticated local PostgreSQL and least-privilege application database access. Keep the local administrator socket-only, use separate generated migration-owner and runtime credentials, and grant explicit application privileges with a forward-only migration. Rehearsal data must not be silently deleted or copied from the legacy database. See [local database security](LOCAL_DATABASE_SECURITY.md). This is an internal hardening decision, not completion of the source assessment or a release sign-off.

**D027 — Accepted for internal development, 12 December 2026.** Mitchel Ani approved isolated authentication admission limits for the synthetic local demo. Bound login verification by existing account, separate unknown-name work and invitation/recovery admission, and cap concurrent verification without bypassing MFA, CSRF or transactional policy gates. See [local authentication admission limits](LOCAL_AUTH_LIMITS.md). Public abuse controls and release review remain open.

**D028 — Accepted for internal development, 12 December 2026.** Use the pilot member's database row to order authenticated writes against password recovery. Reuse the existing session revision and keep the row locked through the enclosing write transaction. Recovery commit is the point after which no prior session can commit a pilot write. See [recovery and concurrent writes](STAGE_4_PILOT_READINESS.md#recovery-and-concurrent-writes).

**D029 — Accepted for internal development, 12 December 2026.** Bound synthetic case creation and page support reads with a case-ID cursor. Use an indexed pending queue updated with each case or reply and preserve the existing support history. Reserve an account-access slot for each participant. See [bounded support queue](STAGE_4_PILOT_READINESS.md#bounded-support-queue).

**D030 — Accepted for internal development, 12 December 2026.** Mitchel Ani approved PostgreSQL supply-chain remediation. The official 18.7 image still had base packages with published fixes. Keep the database version and volume layout, pin the multi-platform base and build a narrow patch layer from a signed, hash-pinned Debian security snapshot. This requires explicit [image refreshes](LOCAL_DATABASE_SECURITY.md#refreshing-the-database-image) and archive access for fresh builds. See the [assurance review](INTERNAL_ASSURANCE.md#postgresql-image-remediation).

**D031 — Accepted for internal development, 12 December 2026.** Mitchel Ani approved aligning Java and Node after the local launcher and Maven selected different JDKs and both Node environments lagged the security release. Check exact release versions in CI and the documented local workflow. Keep database administration independent of these checks. Review and refresh [runtime pins](CI.md#runtime-maintenance) explicitly as security releases arrive.

**D032 — Accepted for internal development, 12 December 2026.** Mitchel Ani approved GitHub Actions dependency remediation. The latest official releases matched the existing pins. Retain them, use a literal Node version with an independent consistency check, require signed Temurin downloads and disable cross-run JDK caching. This adds a version to maintain and may increase download time. Revisit when [upstream Actions](CI.md#action-maintenance) ship dependency fixes.

**D033 — Accepted for internal development, 12 December 2026.** Mitchel Ani approved reviewing Playwright, its Chromium runtime and the optional macOS watcher. Keep [browser updates](CI.md#browser-dependency-maintenance) tied to the stable Playwright release. Deny the optional watcher’s install script because its packaged native module worked without it. Recheck file watching and accessibility journeys on future upgrades.

**D034 — Accepted for internal development, 12 December 2026.** Mitchel Ani approved [operation-specific database credentials](LOCAL_DATABASE_SECURITY.md#operation-scopes) after the A03 retest identified broad environment inheritance. Replace arbitrary command forwarding with fixed operations and separate packaged migration and runtime JVMs. Keeping in-process Flyway for normal startup would retain schema-owner access. Developers must now run migrations explicitly. Trusted integration fixtures retain both application and migration access. Local file and Docker access remain privileged. See the [assurance register](INTERNAL_ASSURANCE.md) for remaining review.

**D035 — Accepted for internal development, 12 December 2026.** Mitchel Ani approved automated PostgreSQL image scanning and build provenance checks following the [archived image identity gap](POSTGRES_SUPPLY_CHAIN_REVIEW.md). Scan the tested AMD64 image in its existing job and build ARM64 separately on a native runner. A separate rebuild of AMD64 would lose the connection to the tested image. [CI policy](CI.md#postgresql-image-verification-requirements) adds native runner time, external database availability and manual review of priority changes. The 48-hour freshness limit and priority fingerprint are engineering defaults for review. Signed provenance, residual risk acceptance and pilot approval remain pending.

**D036 — Accepted for internal development, 12 December 2026.** Mitchel Ani approved browser runtime and dependency verification. Registry signatures do not cover the separate Headless Shell download. Use [reviewed platform archives](BROWSER_PROVENANCE.md), recheck cached bytes before each managed suite and explicitly select the extracted executable. This replaces automatic shell selection for managed browser tests, requires curl and unzip, adds a probe launch and limits support to reviewed platforms. Version updates require a separate digest review. Publisher signing and independent review remain open.

## ADR practice
For each material accepted decision, add a dated record with context, options, chosen approach, consequences, evidence, owner and status. Supersede earlier records explicitly and preserve history. Do not mark an item accepted merely because code was generated.

## Provenance and limitation
Planning context retrieved from ChatGPT conversation `6aef3412-576c-83eb-a2a9-27291d277e66`, “Polymart Business Model,” on 19 November 2026. It supplied scope and proposed stack; competitor, population and legal assertions were not independently verified. The current user task is authoritative for requested scope.
