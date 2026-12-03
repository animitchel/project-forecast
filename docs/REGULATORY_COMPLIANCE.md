# Regulatory compliance and launch gates

Status: requirements and legal-research questions. This file is not legal advice or a finding that this product is lawful. No licence or exemption has been verified. Prior conversation claims about Nigerian, Lagos, Ghanaian or UK frameworks remain unverified here.

See the [preliminary Nigerian source review and counsel brief](NIGERIA_PILOT_REVIEW.md) and the [Stage 4 pilot proposal](STAGE_4_PILOT_READINESS.md). Mitchel Ani coordinates legal/compliance. Qualified counsel and written review remain pending.

## Hard gate
No real-money deposits, withdrawals, orders, settlement, prizes or cash-equivalent incentives until all required licences and approvals have actually been obtained and checked for the exact operating entity, territories, categories, contract design, custody arrangement and payment flows. A legal opinion or pending application alone does not satisfy a licensing requirement. Do not assume one Nigerian approval covers every state or all of Nigeria. Ghana needs a separate assessment and authorization path.

## Legal workstream
Qualified local counsel must identify competent authorities and applicable national/subnational rules, determine gambling/exchange/financial-event classification, and establish permitted event categories. Specifically review political contracts, financial/economic events, sports/data rights, event integrity, marketing, inducements, affiliate arrangements and cross-border access. Obtain regulator clarification where classification or scope is uncertain.

Confirm minimum age, identity verification, AML/CFT obligations, sanctions screening, suspicious activity reporting, financial/custody permissions, client money protection, insolvency treatment, payment partner acceptance, taxes/withholding, data protection, retention, complaints and responsible gambling obligations. These are investigation areas, not assertions that any particular local law or threshold applies.

Virtual credits must be non-purchasable, non-transferable and non-redeemable, with no valuable prizes. Counsel must still approve public pilot design, promotions, age/location policy and data practices.

## Required release evidence
Maintain a restricted evidence register containing: operator identity; licence numbers, issuers, effective/expiry dates, conditions and verified geographic/category scope; counsel opinion; regulator correspondence; approved terms and market rules; payment/custody contracts; privacy and AML policies; tested identity/location controls; safeguarding and reconciliation evidence; complaints and responsible participation procedures; security review; recovery drill; and named compliance, finance and operations sign-offs. Put sensitive documents outside public Git and link access-controlled references.

Proposed runtime gate: fail-closed eligibility matrix by operator, jurisdiction, category, product, currency and licence validity; separate virtual and money environments; money disabled by default. Recheck on order submission and payment actions, with authoritative server-side time. Licence expiry or revocation blocks new activity and triggers a counsel-approved orderly handling of existing positions and customer funds, not arbitrary confiscation or deletion.

## Responsibilities
Mitchel Ani is named for legal/compliance coordination, finance, and pilot support. Qualified counsel and required independent sign-offs remain distinct from those appointments. Engineering implements controls but cannot determine authorization. Record source dates and legal-review refresh deadlines. Launch is blocked while any required approval or critical owner is missing.
