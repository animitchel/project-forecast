# Stage 4 Pilot Release Checklist

**Current decision: HOLD external recruitment.** The operating entity and qualified counsel remain pending. The completed synthetic rehearsal provides a baseline for checks in the intended pilot environment.

Mitchel Ani coordinates technical work, product and operations, legal and compliance, finance, and pilot support. Qualified counsel and additional reviewers or responders are listed by role until appointed. The [draft counsel packet](PILOT_COUNSEL_PACKET.md) describes the Lagos entertainment proposal.

## Gates and sign-off

Record the evidence reference, version or build, reviewer, date, decision, conditions and next review date for each gate in a restricted evidence register. Store personal data, credentials, operator documents and counsel or regulator correspondence outside Git. Pending means no sign-off has been recorded. If a gate is deemed inapplicable, record who accepted that decision and why.

| Gate | Accountable owner | Required evidence | Sign-off |
| --- | --- | --- | --- |
| R1. Operator and permitted scope | Mitchel Ani, compliance coordination | Legal entity, named counsel, dated written review covering the exact territory, category, credit model, eligibility and recruitment, and any required approvals and review dates. [Release gates](REGULATORY_COMPLIANCE.md) | Qualified counsel and coordinator. Pending. |
| R2. Eligibility and participant data | Mitchel Ani, technical and compliance | Reviewed policy, notices, data inventory, processors, storage, retention and proofing. Demonstrate denied enrollment and trading when evidence is missing or invalid. | Technical owner with counsel review of policy. Pending. |
| R3. Security and separation | Mitchel Ani, technical | Threat model, role and ownership checks, MFA, session and recovery verification, dependency and secret checks, and isolated pilot accounts, data and secrets. Resolve findings under the [security requirements](SECURITY_REQUIREMENTS.md). | Security reviewer to be named. Pending. |
| R4. Credits and recovery | Mitchel Ani, technical and finance | One-grant and ledger reconciliation checks, agreed recovery targets, backup restore to an isolated copy of the intended environment, and a pause drill that preserves positions, cancellations and settlement. | Technical and finance review. Pending. |
| R5. Markets and resolution | Mitchel Ani, product and operations | Reviewed market rules and sources, named resolver and independent reviewer, and a drill for challenges, outcomes, VOID and settlement. | Product owner and independent resolution reviewer. Pending. |
| R6. Accessibility and usability | Mitchel Ani, product and operations | Test enrollment, trading, cancellation, challenges and support on mobile, by keyboard, with assistive technology and on a constrained connection. Record findings and retests. | Accessibility reviewer to be named. Pending. |
| R7. Support and measurement | Mitchel Ani, pilot support | Named primary and backup responders, coverage hours, contact and escalation routes, and recovery and dispute rehearsals. Agree cohort dates, invitation procedure and [success and stop criteria](STAGE_4_PILOT_READINESS.md#proposed-pilot-measures) before recruitment. | Mitchel Ani and a backup responder still to be named. Sign-off pending. |
| R8. Launch and pause authority | Mitchel Ani, product and operations | All applicable gates recorded against the release candidate. Name a pause operator and backup, an independent resumption reviewer, and the people authorized to release invitations. | Coordinator and applicable release reviewers. Pending. |

## Acceptance criteria for the follow-on build

Apply these criteria once the written conditions have been translated into an approved pilot policy.

| Control | Acceptance evidence |
| --- | --- |
| Isolate the pilot | Separate pilot credentials, accounts, data and secrets. Demonstrate that a rehearsal account or synthetic verification decision cannot enroll or trade in the pilot. |
| Default to closed | Check the approved operator, territory, category, cohort window and eligibility decision on the server at enrollment and order submission. Deny enrollment or new orders if policy is inactive, evidence is absent or expired, the verification process is unavailable, or the market is out of scope. |
| Issue starter credits once | Expiring, single-use invite redemption, versioned acknowledgements, account creation and the grant commit in one PostgreSQL transaction. Parallel redemption, retry and rollback tests show one balanced grant or no grant. |
| Preserve exits during a pause | An authorized pause blocks new orders and other new exposure while preserving portfolio access, permitted cancellations, challenges and authorized settlement. Test an order racing the pause, reserve release and ledger reconciliation. |
| Secure recovery and audit | Use the reviewed proofing method. Recovery is rate-limited, single-use and time-limited, and revokes old sessions. Audit privileged changes with actor, reason and timestamp. Exclude tokens, passwords and raw verification documents from routine logs. |
| Keep credit boundaries | Verify the release candidate has no enabled cash trading, deposits, withdrawals, prizes or credit redemption. Real-money operation follows its separate licensing and independent sign-off gates. |

## Go, hold and resume

- **Go:** Record acceptance of each applicable gate for the exact operator, territory, category, cohort and release candidate. Record the decision date, any restrictions and who may send invitations. Return material changes to the affected gates for review.
- **Hold:** Keep invitations and enrollment closed while a required gate or critical condition is open. Continue synthetic rehearsals to reproduce gaps and collect evidence.
- **Pause and resume:** The named MFA-authenticated operator or backup pauses new trading on a credible ledger, eligibility, account security or resolution integrity failure. Preserve affected positions and audit evidence, notify support and compliance, reconcile and verify the fix. Resume after the designated independent reviewer records approval and any applicable counsel condition is cleared.
