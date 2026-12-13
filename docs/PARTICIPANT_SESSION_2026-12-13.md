# Internal participant session · 13 December 2026

**Recommendation** — Fix challenge drafting before the next infrastructure task. The interface can carry a reason written for one proposal into a challenge against a different outcome. A failed refresh can also erase the draft.

## Evidence and limits

[Main at ef52461](https://github.com/animitchel/project-forecast/commit/ef52461cede0b6c8ca00e11c3842cbc60c8b5b78) has the same tracked tree as [a786bc4](https://github.com/animitchel/project-forecast/commit/a786bc453c74c67ce41ee252f4d3b624728071f8). The following checks used that implementation.

- **Local exercise.** Built the production client with Node 24.24.0 and ran the bundle in jsdom 30.1.2 with scripted interactions, controlled polling and synthetic HTTP responses. Repeated the ordinary journey twice and ran a separate version replacement scenario. Docker access and local server binding were denied. No live backend, actual browser rendering or independent participant was involved in this exercise.
- **Existing CI evidence.** [Verification job on a786bc4](https://github.com/animitchel/project-forecast/actions/runs/49053022280/job/150886298688) reported 41 backend and nine browser tests passing. This covers two traders, financial reconciliation, enrolment and recovery, staff review, challenge decisions, receipts and synthetic liquidity. These results predate the interruption checks below.
- No release gate changed. Real-device usability, assistive technology evaluation and the [independent pilot reviews](PILOT_RELEASE_CHECKLIST.md) remain open.

## Journey observed locally

| Step | Result |
| --- | --- |
| Sign in, open guide, search and save | Empty search recovered when the query changed. The watchlist control changed to Remove. |
| Select YES ask and review four shares at 60 | Price received focus. Two at 54 and one at 59 gave an indicative 167 spent against a maximum reservation of 240. |
| Place once and cancel the remaining share | The client showed a partial fill and then cancellation. The fixture moved from 1,000 available to 773 available plus 60 reserved, then 833 available. |
| Read evidence, challenge, read decision | Normal polling retained text. After the failure described below, retyping and submitting produced a pending state followed by a rejection with rationale. |
| Read final outcome and receipt, visit Updates and Account, sign out | The fixture displayed 300 redeemed for three YES shares and 1,133 available. Sign-out returned to the login form. |

The figures above test display and request handling. The separate [database-backed resolution test](../web/tests/zz-resolution.spec.ts) checked a one-share trade, net changes of +40 and −40, receipts of 100 and zero, and zero remaining collateral.

## Findings and proposed acceptance checks

### 1. High priority — A draft can move to a replacement proposal

In [TraderResolution](../web/src/ResolutionViews.tsx), type a 25-character reason on v1 YES. Simulate a refresh returning v2 NO as the newest published proposal with v1 in history and challenges still allowed. This represents a participant who missed the intermediate state. The heading changed, the 25 characters remained and clicking Submit sent them to the v2 challenge path. No automatic submission occurred. The simulated endpoint recorded the request. Server acceptance was not tested.

Bind each draft to the signed-in participant, market and published version. On replacement, announce the change and require the participant to read the new evidence and deliberately start a new challenge. Verify the old text cannot be sent against v2. Retain the existing deadline and eligibility checks in [Resolutions.java](../src/main/java/com/projectforecast/web/Resolutions.java).

### 2. High priority — A transient refresh failure loses work

Focus the reason field, type a reason, and let a successful poll complete. Return HTTP 503 for one resolution read, then restore the same proposal. The form disappeared during the error. After recovery the field held zero characters and focus was lost. Reproduced twice on the full journey.

Keep the draft in memory for the same proposal. Show a refresh error, block submission while the state is uncertain, and preserve focus through recovery. Clear private drafts on sign-out. Check recovery after the deadline and after a version change. Add keyboard tests at 320 and 360 pixels to the existing resolution suite.

### 3. Review opportunity — An immediate fill estimate can become a resting order

During review, remove both offers in the next poll. The preview correctly changed from three potential fills to no match. Place limit order stayed enabled. The limit was unchanged and no order was sent until a click. Restored the book before submitting. This is consistent with a resting limit order and does not establish a matching fault.

Test a visible and accessible notice when estimated execution falls to zero during review. Keep the original limit, quantity and reserve visible. Assess comprehension before introducing another confirmation step.

## Narrow-screen follow-up

The existing CI job recorded these document positions in CSS pixels. The mobile viewports were 780 pixels tall. No measured target extended horizontally beyond its table.

| Target | 320 px | 360 px | 1280 px |
| --- | ---: | ---: | ---: |
| First market top | 702 | 646 | 478 |
| Price input bottom | 754 | 698 | 619 |
| Cancel top | 848 | 792 | 432 |
| Receipt timestamp top | 1,113 | 1,006 | 584 |

The price fits on both narrow screens. Cancellation and the receipt timestamp start below the first viewport in these fixtures. During real-device testing, ask a participant to cancel the remaining share and find the payout without prompting. Record whether they discover the shortcuts. Geometry alone cannot establish that a participant struggled.
