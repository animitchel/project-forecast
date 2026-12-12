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

## Next internal product task

**Proposed, 12 December 2026.** Resume synthetic product work with a mobile, keyboard-only journey from a proposed outcome to a settlement receipt. Participants have [48 hours after publication](STAGE_3_RESOLUTION.md) to challenge a proposal. The [pilot test](../web/tests/pilot.spec.ts) already exercises narrow screens and a constrained connection for trading and support. The [resolution test](../web/tests/zz-resolution.spec.ts) checks a challenge, reviewer decision and both receipts with default browser contexts and pointer clicks. That leaves a gap in [R6](PILOT_RELEASE_CHECKLIST.md#gates-and-sign-off). This is a coverage gap. No user-facing defect has been confirmed.

### Proposed acceptance criteria

1. Use the existing fictional accounts, clock and isolated database. Preserve the desktop checks and exercise the participant at 320 and 360 CSS pixels with the pilot test’s connection settings.
2. Reach the proposal, deadline and reason field using only the keyboard. Keep focus visible and stable through polling. Submit once, verify the pending state and confirm that the participant can read the reviewer’s decision and rationale.
3. Check that the receipt is readable without page-wide horizontal scrolling. Retain the open-challenge finalisation block, independent reviewer, both balance assertions and the existing automated accessibility checks.
4. Record the tested states and any fixes in the [accessibility review](ACCESSIBILITY.md). Run the complete browser suite. Independent assistive technology and usability evaluation remain pending.

This proposal requires no public accounts, real money or changes to resolution rules. Continue [assurance follow-up](A03_ASSURANCE_REVIEW.md#stage-4-handoff) in parallel. Reprioritise if a control fails or a material issue is confirmed.

## External pilot review

The next Stage 4 review uses the [draft counsel packet](PILOT_COUNSEL_PACKET.md) and [release checklist](PILOT_RELEASE_CHECKLIST.md). The operating entity and counsel appointment remain pending.

## Internal product sequence agreed 12 December 2026

Follow the [internal acceptance plan](INTERNAL_PRODUCT.md) beginning with the mobile challenge checks above and repeatable scenarios, then discovery, price information, guided orders and portfolio history. Reassess usability before any external decision.

### Participant usability follow-up

The internal branch adds [measured layout checks](ACCESSIBILITY.md), watchlists, account display preferences, optional onboarding and in-app trade and resolution updates. Run the [participant checks](INTERNAL_PRODUCT.md) before review. Manual evaluation on real devices and independent sign-off remain outstanding. No external recruitment or payments.
