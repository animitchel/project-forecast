# Internal demo accessibility and usability

Approved scope: targeted frontend and test improvements for the synthetic exchange. Use WCAG 2.2 Level AA as the engineering target without claiming full conformance or clearing release gate R6. Preserve existing account, trading, ledger, settlement, rehearsal isolation and authorization behavior.

## Requirements and acceptance criteria

- Run axe scans of representative rendered states (sign-in, enrollment, recovery, market/order preview, portfolio, support, settlement and staff workspaces) through the existing isolated Playwright suite. Check automated WCAG A/AA rules supported by axe. Fail CI for detected violations in covered states; do not suppress rules to pass tests. Report rule IDs and element targets without dumping credentials, code values or DOM contents.
- Ensure forms have accessible names and programmatic instructions/errors; associate order validation messages with inputs, indicate invalid values and announce meaningful changes without announcing every polling refresh. Keep disabled-action reasons visible. Preserve native HTML form semantics and server validation.
- Provide a skip-to-content link and logical keyboard focus after explicit navigation, sign-in and enrollment/recovery transitions. Preserve focus while polling data. Make scrollable tables keyboard navigable and identify them with accessible names.
- Verify the trading, cancellation and support journey on a narrow viewport and using keyboard controls. Check 320 and 360 CSS-pixel viewport widths; horizontal scrolling is limited to necessary tables, not the entire page. Preserve visible focus and text contrast.
- Run the existing backend and browser regressions and the GitHub CI workflow. Record observed results and remaining manual evaluation; automated scans and keyboard checks are not a comprehensive screen-reader evaluation or a declaration of WCAG conformance.

References checked 11 December 2026: [WCAG 2.2 Recommendation, 12 December 2024](https://www.w3.org/TR/WCAG22/); [Playwright accessibility testing](https://playwright.dev/docs/accessibility-testing).

## Baseline and follow-up

The initial automated scan of existing sign-in, trader, pilot and staff states found no axe violations in the selected rules. Source inspection identified gaps not captured by these scans: the sign-in landmark and skip navigation, view/form transition focus, order input error associations, a non-focusable payout table, narrow-layout grid constraints and the mobile visual/tab order mismatch. Retest these interactions explicitly; continue manual screen-reader and user evaluation before R6 sign-off.

## Internal lifecycle coverage, 12 December 2026

The resolution test includes keyboard traversal of evidence, deadline, challenge input and receipts at 360 and 320 CSS pixels under the pilot connection profile. Check focus after a poll, reviewer rationale, pending challenge block and desktop receipts. Automated coverage does not establish assistive technology acceptance.

## Measured participant review, 12 December 2026

[Baseline CI run 88](https://github.com/animitchel/project-forecast/actions/runs/49027274062) exercised synthetic Chromium journeys. Values are CSS pixels from the document top, followed in parentheses by any pixels beyond the right edge of a scrollable table. Fixture history affects page height.

| Target | 320 × 780 | 360 × 780 | 1280 × 900 |
| --- | ---: | ---: | ---: |
| First market | 724 | 724 | 376 |
| Limit price | 1959 | 1864 | 1204 |
| Cancel | 1463 (+219) | 1406 (+179) | 782 |
| Receipt timestamp | 7628 (+429) | 7552 (+389) | 3116 |

Require initial discovery within the narrow viewport, direct ticket and receipt navigation with stable focus, and zero horizontal panning for cancellation and receipt details. Preserve readable headers, explicit review and accessible tables. This is automated geometry and interaction evidence. Manual visual and assistive technology evaluation remains open.

### Open-market ticket, 13 December 2026

Extend the geometry checks to the price field on an open market. The entire input must be within the initial viewport at 320, 360 and 1280 CSS pixels in the reference scenario. Retain the ticket shortcut, keyboard order, review step and independent proposal checks. The synthetic liquidity test exercises the new best-offer control, input focus, multi-level review, accessibility scan and narrow-screen reflow. Manual evaluation remains pending.

### Mobile portfolio, 13 December 2026

[Run 101](https://github.com/animitchel/project-forecast/actions/runs/49056851003) is the pre-change baseline. Compare the same first cancel button and receipt timestamp from the document top. The [layout checks](../web/tests/accessibility.ts) require the whole cancel button within 780 pixels on mobile, earlier receipt timestamps on mobile and no horizontal panning for either target at all three widths. These criteria apply to the reference fixtures. Longer questions and additional orders change the positions.

Test all six shortcuts with the keyboard, the first cancellation and its journal release, and receipt access after throttled challenge review. On a real device, check whether testers can find cancellation and distinguish the amount paid from the market result without coaching. Check focus and table labels with a screen reader. Independent findings and sign-off are pending.

### Physical-device review plan, 13 December 2026

Use the [moderated device review](DEVICE_REVIEW.md) and [observation worksheet](DEVICE_OBSERVATIONS.md). The [liquidity journey](../web/tests/zzz-liquidity.spec.ts) exercises Chromium touch emulation at 320 pixels with 150 ms latency and 48,000/16,000 bytes per second download/upload. It checks one placement and cancellation from the page, replay with the same request keys, 60 credits released, 88 remaining reserved and final reconciliation. The separate [resolution test](../web/tests/zz-resolution.spec.ts) retains narrow keyboard and settlement coverage. These checks do not establish physical Safari, Android, VoiceOver or TalkBack usability. Human observations, retests and independent review remain outstanding.

## Navigation and first load

- Give sign-in, rehearsal entry, account, discovery, detail, support, portfolio, updates and staff screens distinct document titles. Keep names, questions and balances out of tab titles.
- Restore keyboard focus to the market used to enter detail when returning directly to the catalogue. Preserve active filters. If the market is absent, focus the page heading. A later refresh must not take focus.
- Offer one action to clear search, category, status, sort and watchlist-only filtering. Return focus to search without changing saved markets. Verify keyboard navigation and browser history at phone and desktop widths.
- Defer staff workspaces until a staff session needs them. Keep a named loading state, recoverable failure and sign-out access. Measure the production entry script before and after. Verify the trader journey requests no staff bundle and staff workflows still run with MFA.

Local Vite production builds measured 341.95 kB of initial JavaScript (102.23 kB gzip) on the merged staff branch and 289.92 kB (89.40 kB gzip) after splitting staff routes. Staff sessions additionally load 55.10 kB (15.13 kB gzip). Synthetic Chromium checks observed the trader entry script alone and recovered the staff workspace after an intercepted module failure. These are bundle sizes, not device timing measurements. Physical device and assistive technology review remains open.

## Final regression pass

- Check the built client at widths 320, 375, 390, 768, 1024, 1440 and 1920 in both themes. Cover sign-in, discovery, market detail, ticket, portfolio, updates and account. Verify font and illustration loading, legible controls, focus, hover, reflow and layout after switching themes.
- Keep synthetic screenshots local. Compare the rendered catalogue within the same browser run so operating-system rasterisation differences do not require a loose pixel threshold. Keep credentials, personal information and DOM dumps out of CI.
- Separate initial loading, initial failure, a stale snapshot, no available markets, empty watchlist and filtered-out results. Preserve active filters during recovery. Keep orders disabled while market reads are stale. Never retry a command to recover a read.
- Run the disposable suite and hosted verification, including independent staff actions, replay, reconciliation and settlement. Retain the [device worksheet](DEVICE_OBSERVATIONS.md) for physical devices and assistive technology. Automated checks alone do not close release gates.

### Participant walkthrough, 20 December 2026

In a synthetic Chromium session on `34dc4a3`, a second Enter in Price attempted to place the order. The walkthrough intercepted the request locally. A failed portfolio refresh left the previous balance visible on market detail without a warning. A past acceptance notice followed the trader into Portfolio. At 375 × 780, the bottom navigation covered part of Save preferences at initial Account entry.

The [walkthrough criteria](INTERNAL_PRODUCT.md#participant-walkthrough-acceptance-criteria) cover the corrections. Exercise Enter, Tab and explicit placement in the [pilot keyboard journey](../web/tests/pilot.spec.ts). Check order feedback in the [trading journey](../web/tests/trading.spec.ts). Check mobile action geometry, interrupted reads, access denial, recovery and an intercepted retry in the [visual suite](../web/tests/visual.spec.ts). Physical devices and assistive technology still require the [separate review](DEVICE_REVIEW.md).

### Participant redesign checks

On narrow screens, activate Filters to reach category, state, sorting and the saved-only checkbox. Check its expanded state, active count and the clear action with a keyboard. The Watchlist navigation button opens the saved-only catalogue directly. Compare the announced cutoff with its UTC text. The relative clock uses device time and does not govern order acceptance.

Inspect a fill by tapping the chart or moving the pointer. Use the range input with arrows, Home and End to verify the same ordered fills. Trade history remains available as text. Under reduced motion, check that zoom, path drawing, balance movement and sheet entry stop while data still refreshes. Confirm movement labels disappear on a failed read and that recovery starts a new comparison. Use the [participant redesign criteria](INTERNAL_PRODUCT.md#participant-redesign-acceptance-criteria) and retain the physical-device review.

### Dark-first discovery

Verify dark mode on initial load and reload, then switch to light using the sun button. Use the previous and next buttons or a horizontal swipe to browse open results. Check that long questions leave the controls in place, and that swiping never opens the order ticket. Use a card’s bookmark without opening the market. Check the pressed state after confirmation and verify that removing the last saved result returns keyboard focus to search. See the [discovery requirements](INTERNAL_PRODUCT.md#dark-first-discovery-refinement).

### Personal discovery checks

Use Enter to toggle For you and verify pressed states for topics, a visible ranking reason and a return to default ordering after reload. At 320px check the three shortcuts, selected control contrast on hover, both team names and the penalty result. In Activity, tab into a long stream and scroll it with the keyboard. Check the empty session, observed changes, watchlist filtering and recovery after a failed read. Confirm reduced motion suppresses topic and scorecard transitions. See the [visual tests](../web/tests/visual.spec.ts).

### Nigeria practice questions

Test [Nigeria discovery](INTERNAL_PRODUCT.md#nigeria-discovery-acceptance-criteria) at 320px, tablet and desktop widths. Tab across the horizontally scrollable view selector, check selected controls in both themes and verify the question, context, linked source and absolute WAT cutoff remain readable. Confirm that a choice requires a separate confirmation and Cancel permits a new choice. The countdown is outside live regions. Verify the daily progress message, private picks, empty activity and opt-in controls. Check reduced motion and manual screen-reader navigation independently on physical devices.

### Live experience checks

Check [watchlist alerts](INTERNAL_PRODUCT.md#live-experience-acceptance-criteria) with and without a saved market. At 320px, dismiss a reminder, then open Updates and expand Alert settings with the keyboard. Verify both lists scroll independently, their links are reachable and a quote change leaves focus in an open ticket. Check the connection text with the socket interrupted. Reconnect without repeating a reminder. Inspect executions with the arrow keys and verify reduced motion disables the status pulse and chart animation. Check announcements manually with a screen reader on physical devices.
