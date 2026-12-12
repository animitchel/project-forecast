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
