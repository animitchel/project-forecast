# Market resolution and settlement

Status: proposed policy; counsel and product approval required before publishing contracts.

The [Stage 3 local implementation](STAGE_3_RESOLUTION.md) applies the approved virtual-credit subset. It uses immutable text evidence snapshots and distinct MFA-protected resolution roles. Its polling worker reconciles and redeems positions in bounded transactions. Legacy markets without the required published terms are excluded from automated settlement.

## Market creation
Before opening, publish an immutable rule version: precise binary question, category, territory, measurement period, UTC close time and human-readable local time, primary source and backup hierarchy, exact threshold and units, treatment of postponement/cancellation/ties/source revisions, evidence deadline, dispute window and void payout. Reject subjective or unverifiable questions. Do not silently amend an open contract; material defects require halt and the predefined correction/void policy.

Candidate evidence sources are official election authorities, competition organizers, award organizers and official statistical publishers. Verify exact source, authority, access rights and publication schedule for each market. Economic contracts must define initial release versus revised values and a precise greater-than/greater-than-or-equal comparison.

## Resolution workflow
At close cancel unfilled orders and freeze trading. A resolver submits proposed YES, NO or VOID with archived evidence and timestamp. A separate authorized reviewer approves publication. Proposed pilot dispute window: 48 hours, subject to legal/product approval before markets open. Timely challenges prevent finalization; track evidence, adjudicator, conflicts, response deadline and reasoned outcome. Resolver and reviewer cannot approve their own action or resolve a market in which they hold a position.

If sources are delayed, keep the market closed and apply the published waiting deadline; do not invent a result. After the published deadline follow the exact backup or void rule. Finalization requires no unresolved challenge, eligibility of decision makers and dual approval. Preserve previous proposals and evidence.

## Payouts and voiding
Normal settlement pays 100 minor units per winning share and 0 per losing share. Proposed VOID pays 50 to every YES share and 50 to every NO share. This refunds neither each trader's original trade price nor past trading losses; display this clearly before entry. This design uses an even face value to avoid fractional void payouts. Past trading fees are retained under the proposed policy, except an explicit approved compensation/refund decision. Confirm this contract policy before use.

Post each market settlement through idempotent journal batches keyed by market, final resolution version and position. Lock against concurrent merge or trading. Burn/redeem positions once; reconcile total payout to locked collateral before marking SETTLED. A restart resumes incomplete batches without duplicate credit. Failed reconciliation halts completion and alerts operators.

Appeals after final settlement follow a published exceptional-error procedure with legal review, dual approval and compensating journals. Never rewrite history or rerun payouts against already redeemed shares. Test YES/NO/VOID, source delay, disputes, position transfers, merges, batch interruption and replay.
