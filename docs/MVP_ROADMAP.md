# MVP roadmap

Status: proposed sequence. Dates, staffing and budget are not committed.

| Stage | Deliverable | Exit evidence |
| --- | --- | --- |
| 0 — Repository and decisions | Establish project documentation, assign owners and approve the contract model | Existing files preserved, build approach documented, open decisions assigned |
| 1 — Domain prototype | Local virtual ledger, mint/merge, limit books, cancellation | Conservation and concurrency tests; deterministic replay |
| 2 — Virtual experience | Discovery, portfolio and staff tools; sample markets across all four categories | End-to-end virtual trading; clear rules/fees; no cash routes |
| 3 — Resolution and operations | Evidence, challenges, dual approval, settlement and monitoring | YES/NO/VOID replay tests; interrupted-batch recovery; restore drill |
| 4 — Controlled public pilot | Approved virtual-only pilot and support process | Counsel approval of pilot; security review; accessibility/usability findings; engagement/liquidity data |
| 5 — Nigeria real-money readiness | Applicable licences/approvals, custody/payment agreements and operational controls | All compliance release evidence independently signed off for each permitted territory/category |
| 6 — Limited authorized operation | Restricted eligible cohort and permitted categories with limits | Reconciliation, support, safety and liquidity thresholds met; incident response staffed |
| 7 — Ghana assessment and expansion | Separate legal, payment, currency and customer workstreams | Ghana-specific permissions and launch gates met; no cross-currency matching |

Legal research runs from stage 0 and may alter or block later stages. Engineering completion does not authorize stage 5 or 6. Set measurable pilot success thresholds and stop criteria before recruitment; do not invent them after observing results.

Stages 0–1 have an [approved local scope and implementation](LOCAL_PROTOTYPE.md). [Stage 2](STAGE_2_VIRTUAL_EXPERIENCE.md) implements the local browser experience. [Stage 3](STAGE_3_RESOLUTION.md) adds resolution and settlement. [Stage 4 readiness](STAGE_4_PILOT_READINESS.md) delivers the synthetic rehearsal and a counsel handoff. External recruitment remains pending counsel review, security and accessibility review, support coverage and the other release gates.

The [A03 review](A03_ASSURANCE_REVIEW.md) supports continuing internal engineering. The [A01 control mapping](A01_CONTROL_EVIDENCE.md) is ready for review. A registered source assessment tied to the candidate remains outstanding while the technical owner tracks A03 evidence gaps. The [assurance register](INTERNAL_ASSURANCE.md#prioritized-follow-up-register) records the separate CI and independent review work.

## Internal product progress, 13 December 2026

The [internal acceptance plan](INTERNAL_PRODUCT.md) covers synthetic scenarios, discovery, depth, guided orders, portfolio history, watchlists, preferences and updates. The [resolution journey](../web/tests/zz-resolution.spec.ts) now tests the keyboard challenge flow on a throttled connection, recovery and both receipts. The [liquidity drill](../web/tests/zzz-liquidity.spec.ts) exercises partial fills, cancellation and collateral recovery. The [participant session](PARTICIPANT_SESSION_2026-12-13.md) led to draft protection and warnings when reviewed liquidity disappears.

The [mobile portfolio](INTERNAL_PRODUCT.md#mobile-portfolio-13-december-2026) adds direct access to six sections, shows what cancellation can release and keeps settlement payouts separate from market performance. Compare the [layout evidence](ACCESSIBILITY.md) with hands-on findings before drawing conclusions.

## Internal liquidity progress, 14 December 2026

Review [synthetic benchmark results](LIQUIDITY_BENCHMARKS.md) before tuning the engine. The [operator history](SYSTEM_ARCHITECTURE.md#historical-liquidity) shows sampled activity and depth over 24 hours. The [sampling comparison](LIQUIDITY_BENCHMARKS.md#sampling-overhead-13-december-2026) measures accelerated contention. [Provisional indicators](SYSTEM_ARCHITECTURE.md#provisional-book-health) describe repeated observations. The [execution view](SYSTEM_ARCHITECTURE.md#price-depth-and-execution) compares fillable depth at a selected limit and identifies command-level interruptions. The [execution benchmark and alert rehearsal](LIQUIDITY_BENCHMARKS.md#execution-replay-and-alert-preparation-13-december-2026) compare longer histories and command events against five-minute samples. The [operator alert centre](SYSTEM_ARCHITECTURE.md#operator-alerts) now records evidence for internal review when explicitly enabled. [Paired calibration](LIQUIDITY_BENCHMARKS.md#alert-calibration-14-december-2026) covers split cancellations, replenishment, mixed shortages, sweeps and waiting orders.

The [investigation workspace and reports](SYSTEM_ARCHITECTURE.md#liquidity-investigations) support historical review, evidence timelines, classifications, corrections and filtered timing summaries. The [scripted challenge](LIQUIDITY_BENCHMARKS.md#investigation-challenge-14-december-2026) exposes two missed incidents and an ambiguous wait. Human validation remains open.

The [blind rehearsal tools](BLIND_REHEARSAL.md) now support a reproducible 40-book simulation, separate operator observations and offline scoring. The automated run missed eight of 36 material windows. Four involved deliberately missing samples, two involved price deterioration and two involved distributed execution costs.

The [600-market automated stress test](LIQUIDITY_STRESS.md) recorded 95.5% precision and 75.1% recall across 640 scripted windows. Distributed costs accounted for 54 misses, missing samples for 40 and worse-price replacements for 40. All 19 false alarms depended on scripted assumptions about waiting bids. Independent human validation remains pending.

The [1,200-market offline evaluation](LIQUIDITY_SHADOW_EVALUATION.md) compared eight alternatives against the scanner. On the fresh holdout the combined approach found 135 additional material windows. Filtering waiting bids also lost 47 labelled hits. Neither combined method met both exploratory targets. No operating rule changed.

The [sampling reliability study](LIQUIDITY_SAMPLING_RELIABILITY.md) reproduced the lock timeout and verified atomic recovery. MFA operators can inspect capture health and gaps. Keep bounded retries opt-in while paired trading latency varies. The follow-up measured the upper tail under sustained contention.

The [ten-session sustained study](LIQUIDITY_SUSTAINED_VALIDATION.md) ran 90,000 synthetic orders. Both sampling modes exceeded latency objectives under accelerated load. Repeated fixture locks produced downstream order waits even on the first attempt. Keep retries opt-in. The [writer comparison](LIQUIDITY_LOCK_DIAGNOSTICS.md) separated pool checkout from market-query time. Both alternatives improved median p95 relative to the current writer but retained the half-second order tail during repeated fixture holds. Keep the original writer. Investigate fixture position and worker concurrency independently before changing locking or pool settings.

## Next internal product task

Run the [blind operator rehearsal](BLIND_REHEARSAL.md#reviewer-preparation) with a separate reviewer, an MFA operator and independently labelled new books. Measure gaps at specific price limits, distributed execution costs, parked orders, duplicate episodes and investigation times. Compare the operator findings with the sealed labels, including scenarios that generated no alerts. Use the results to decide whether to revise detection or propose a separate surveillance study. Keep collection off by default, the five-minute cadence unchanged and escalation deferred.

### Deferred physical-device review

Conduct the [internal device review](DEVICE_REVIEW.md) with fictional accounts and virtual credits. Use the [blank worksheet](DEVICE_OBSERVATIONS.md) for each condition. The setup and automated touch rehearsal are available. Physical-device findings and independent sign-off are pending. Ask testers to place a partially filled order, find and cancel the remainder, explain the reserve release, challenge a proposal and find the final payout and net result. Do not point out shortcuts. Check a constrained connection, keyboard and assistive technology. Record completion, mistakes and assistance needed without personal data. Reproduce and prioritise failures, then retest affected journeys.

Continue the [assurance follow-up](A03_ASSURANCE_REVIEW.md#stage-4-handoff) in parallel. Review synthetic liquidity separately from organic participation. Independent accessibility and security reviews are outstanding.

## External pilot review

The next Stage 4 decision requires the [counsel packet](PILOT_COUNSEL_PACKET.md) and [release checklist](PILOT_RELEASE_CHECKLIST.md). The operating entity, counsel appointment and independent sign-offs remain pending. No external recruitment, public participation, payments or prizes.
