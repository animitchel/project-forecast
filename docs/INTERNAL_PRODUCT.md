# Internal product acceptance plan

12 December 2026. Scope is the local synthetic exchange only. No public accounts, payments, rewards, external data or changes to settlement rules.

1. Offer optional, repeatable fictional scenarios across all four categories with complete terms, collateralised synthetic inventory and an empty book. Keep historical fixtures and pilot visibility unchanged. Exercise publication, challenge, decision and redemption by keyboard at 320 and 360 CSS pixels under throttling as well as desktop. Preserve independent approval, the 48-hour gate, both balances and ledger checks.
2. Let participants search, filter, navigate to an individual permitted market and return via browser history. Support narrow screens and keyboard use. Never present legacy markets as automatically settling.
3. Derive quotes, depth, spread, volume and recent price history from committed orders and fills. Show unavailable and stale states. Count each trade once and separate outcomes.
4. Explain pairs, reserves, matching and payouts. Require a deliberate price and review before order placement. Show the actual order state and preserve safe retries, cancellation, cutoff and pause behaviour.
5. Link positions and orders to markets, page personal activity, reconcile credit movements and distinguish payout from net change. Never infer profit from grants or assume a cost split for minted pairs. Leave any new allocation policy for explicit product approval.

Run backend and browser regressions, build the web client and record actual results. Independent checks and all eight external gates remain outstanding.

## Synthetic walkthrough

In a fresh local schema, sign in as market-author. Expand the scenario picker and select a category. Review the prefilled local cutoff, fallback and deadline. Submit each draft separately. Have market-reviewer check and open each market. Templates use the normal publication flow and never start the pilot.

Keep Politics empty. On the Economics scenario, Alice mints one pair for 100 credits and offers one YES at 60. Bob buys two YES at a limit of 70. One fills at 60 and the remaining bid reserves 70. Cancel the rest or let cutoff release it. All amounts and both participants are synthetic. Never report them as organic activity.

After cutoff the resolver can record a qualifying fictional bulletin and a separate reviewer can publish it. Have Bob challenge the timestamp, record an independent reasoned decision, then wait the full window. On final YES, Bob receives 100 and Alice receives zero for NO. With no other operations the two accounts finish at 1,040 and 960 respectively. Check the two receipts and zero remaining collateral. Repeat with a new draft for other outcomes. The automated resolution test uses a separate isolated market and test-only clock.

## Participant usability review, 12 December 2026

Measure the first market, the limit ticket, the cancellation control and a settlement receipt at 320, 360 and 1280 CSS pixels. Require no page-wide horizontal overflow. Record only geometry in CI, never screenshots, participant identifiers or page text. Check whether the key steps need multiple screens of scrolling or horizontal panning. Preserve the existing keyboard, accessibility, pricing, reserve release and final balance assertions. Use the findings to prioritise navigation, guidance, saved markets and participant activity. Real device and independent usability evaluation remain separate.

### Follow-up acceptance criteria

- Make discovery, order entry, open orders and settlement receipts reachable without hunting through intervening sections. Preserve route history and keyboard focus. Compare the same geometry on the updated branch.
- Allow an authenticated trader to save or remove visible markets and filter to saved markets after signing back in. Both operations are idempotent. A rehearsal participant cannot access ordinary fixtures or vice versa.
- Let each trader control the balance header, guide and trade and resolution updates. Retain settings in PostgreSQL by authenticated trader identity. Reject invalid settings and preserve CSRF, role checks and session recovery ordering.
- Offer a short, optional explanation of virtual credits, matching, reserves and settlement, with a route to reopen it. No onboarding step should place an order.
- Show recent personal executions, cancellations, published resolution milestones, challenge decisions and settlements in an in-app view with market links. Use committed data and filter by account, rehearsal scope and preferences. Never disclose another trader's details or unpublished decisions. No email, push delivery, tracking scripts or sensitive browser storage.
- Exercise persistence, isolation, denials, navigation and reflow in Playwright, retaining reconciliation and recovery checks in CI.

## Design and liquidity acceptance, 13 December 2026

Keep the existing local simulation and independent publication path. Prioritise price entry for an open event and the resolution timeline after cutoff. On the reference event the price input should start within the first 780 CSS pixels at widths 320 and 360, and within 900 at 1280. Retain keyboard control, visible rules, accessible labels, explicit confirmation, warnings and page reflow. Show real quotes on both sides, including unavailable states. Never suggest a guaranteed fill.

Use only the isolated Playwright schema and existing approved fictional Harbour Gauge fixture. Rehearse a fresh empty market, two-sided interest, two sell price levels, a partial fill with price improvement, duplicate replay, cancellation, reserve release, inventory recovery and a final merge. Assert the available plus reserved credit totals, collateral, individual positions and immutable postings. Exclude all synthetic results from organic participation metrics. No new web mutation endpoints, background traders, automatic account grants or live environment changes.

### Repeatable liquidity drill

Run the [browser suite](../README.md#run-the-local-browser-exchange) for the automated rehearsal. The test uses only the isolated database and never starts a trader process outside the test. For a manual walkthrough, use two separate profiles on a fresh local setup and open **Will the Harbour Gauge reach 120?** with Alice and Bob. This market already has terms. Check it is empty before beginning. Use whole virtual credits and review every limit.

| Step | Action | What to verify |
| --- | --- | --- |
| 1 | Bob enters BUY YES at 60 without submitting. | No offer and no immediate match. |
| 2 | Alice mints three pairs. She lists one YES at 59, two YES at 54 and one NO at 47. | 300 credits back three shares of each outcome. |
| 3 | Bob bids for one YES at 49 and one NO at 39. | 88 reserved. Best YES bid and ask are 49 and 54. |
| 4 | Bob selects YES ask, changes the limit to 60 and quantity to four, reviews and submits once. | The preview reserves up to 240. Two shares fill at 54 and one at 59. The remaining share rests at 60. Bob spent 167 and has 148 reserved including his earlier bids. |
| 5 | Bob cancels his three open orders in Portfolio. | Zero reserves. He still holds three YES. |
| 6 | Bob buys the NO at 47, then lists three YES at 55 and one NO at 49. | Four shares are offered back. |
| 7 | Alice buys all four at those prices and merges three pairs. | Both traders recover their starting credits. The book is empty, eight shares traded and collateral is zero. |

The balanced round trip is a deliberate test of conservation, not evidence of demand or profitability. The automated path also retries the exact same request keys and checks the journal. Use a fresh isolated schema to repeat from an empty history. Do not reset existing accounts or edit postings.

### Sell ticket shortcuts, 13 December 2026

- Show best asks for Buy and best bids for Sell, independently for YES and NO. Disable a missing quote and never infer a price from the other outcome.
- Selecting a shortcut preserves side and quantity, fills the outcome and price, returns focus to price and clears prior review. Require fresh review before submission.
- In the synthetic drill after step 3, preview Alice selling NO at 39 and YES at 49 without placing either order. After step 4, verify Bob still sees the self-trade warning at 60.

### Interrupted reviews, 13 December 2026

Based on the [participant session](PARTICIPANT_SESSION_2026-12-13.md), verify these cases before merging.

- Keep the reason and keyboard focus through a transient resolution read failure. Show an error and prevent submission until the same proposal is confirmed and still open. Remove the form if eligibility or the window ends. Discard drafts on sign-out, loss of access or leaving the market.
- When a new published version arrives, remove the previous form and announce the change. Require an explicit start and a blank reason for the replacement. Never send the old draft to the new version.
- If the reviewed estimate was positive and now shows no matching shares, announce the change alongside the unchanged limit, quantity and reserve. Preserve deliberate placement of resting orders. Clear the warning on editing or restored liquidity. Do not classify stale data or a self-trade warning as zero depth.

### Mobile portfolio, 13 December 2026

- Compare the [participant session](PARTICIPANT_SESSION_2026-12-13.md) and [run 101](https://github.com/animitchel/project-forecast/actions/runs/49056851003) with the same controls at 320, 360 and 1280 pixels. Bring the first cancellation into the initial 780-pixel mobile viewport and reduce the distance to the receipt timestamp. Neither should require horizontal panning.
- Provide keyboard shortcuts to open orders with a count, receipts, positions, market results, all orders and executions, and credit history. Move focus to each destination, including the expanded activity disclosure.
- Show side, outcome, limit, fill progress, remaining shares and the reserve cancellation would release at the displayed remainder. Distinguish buy credits from sell shares. The server determines the actual remainder.
- Keep receipt status, version, quantity, planned and received credits, and time readable. Preserve unknown versus zero payouts. Keep market performance separate. Recheck reserve release, journal movements, both settlement balances and keyboard navigation under throttling.
- Record geometry and manual checks in [accessibility notes](ACCESSIBILITY.md). Real-device and independent review remain pending.

### Device review acceptance, 13 December 2026

Use the built client and the ordinary local API with no pilot. The optional review command must refuse invalid ports, redirects, failed responses and an enabled or ambiguous pilot before opening a fixed loopback preview. It must never edit account data, clocks, network settings or balances. Use an operator-controlled private device connection. Record unavailable devices as untested.

Exercise participant touch controls for discovery, review, placement and cancellation on a constrained connection. Check a partial fill, one placement, one cancellation, reserve release and journal reconciliation. Preserve the separate keyboard, challenge, receipt and balance checks. Automation cannot count as human or physical-device evidence.

For each hands-on pass, capture device class, input mode, connection, elapsed time, errors, assistance, outcome and retest without identifiers. Set provisional targets before observation. Stop for unexpected writes or accounting discrepancies. Retain no account details or raw session captures.

### Market liquidity analytics, 13 December 2026

- Provide an on-demand, read-only snapshot for the MFA-authenticated pilot operator. Include published ordinary synthetic markets, even when empty or closed. Exclude draft, reviewed and pilot-only markets and all individual identities. Keep the rehearsal cohort dashboard unchanged.
- For each market report lifetime accepted and open orders, distinct ordering traders, fully and partially executed orders, cancellations, fill count and matched shares. Count an order with any execution once in the fill rate. Divide each rate by accepted orders and show unavailable for zero orders. Cancellations include partially executed orders with a cancelled remainder.
- Report mean and median time from order acceptance to its first execution, with sample count. Count both participating orders but each trade and its volume only once. Preserve a genuine zero wait.
- Show YES and NO separately with best bid, best ask, spread and total remaining shares by side. Suppress executable quotes after cutoff. Do not infer opposite prices, estimate historical depth or grade market health.
- Allow category filtering and deterministic sorting by activity, execution and name. Test role restrictions, market isolation, repeats, multi-fill orders, cancellation, empty and one-sided books, closed markets, narrow screens and keyboard use. Separate measurements from real demand.

### Incremental dashboard acceptance, 13 December 2026

- Preserve the operator role, MFA, response shape, ordering and exact full-report semantics. Only reuse per-market aggregate activity when sequence, visible metadata and effective closure still match. Recheck publication scope and live books on every read.
- Serialize refreshes per application instance before opening the database transaction. Publish only a committed complete replacement. On incremental data access failure, clear state and try one fresh full read. Propagate full-read failure. Never serve the previous report on error.
- Verify cold start, restart, concurrent refresh during trading, publication, retries, partial fills, cancellations, cutoff and recovery against the full query. Keep the trading transaction independent. Retain the benchmark comparisons.

### Historical liquidity acceptance, 13 December 2026

- In local web mode sample ordinary published virtual markets at startup and every five minutes. Persist only aggregate observations for YES and NO. Reuse the consistent dashboard read and keep sampling off the trading, cutoff and settlement paths.
- Use a bounded 288-slot UTC ring per market and outcome. Keep the first successful observation in each bucket. Reject duplicate or older writes, persist both sides atomically and preserve data across restart. Never backfill missed time.
- Provide operator-only reads with the existing MFA gate. Show last hour, six hours or 24 hours, executable spread and depth, changes in total matched shares, filled orders and cancellations. Compute changes only between adjacent observed buckets. Label market totals separately from outcome metrics. Distinguish empty, one-sided, closed and missing observations. Provide accessible values and a narrow-screen chart.
- Test access, scope, duplicate capture, time gaps, wraparound, fills, cancellation, absence of executable quotes, browser reflow and failure handling. No automated liquidity rating, alerts or changes to trading rules.

### Sampled liquidity health acceptance, 13 December 2026

- Test sampling cost in matched trading runs before interpreting operator signals. Exercise real captures, verify all expected sample rows, credit conservation and replay, and report the accelerated cadence. Compare the five-minute observation grid against short and sustained synthetic disruptions.
- Show provisional, outcome-specific indicators inside operator history only. Explain the evidence, timestamp and thresholds. A five-share reference order, a four-credit tight spread and a ten-credit wide spread are internal scenarios. Check exact boundaries and execution against controlled fixtures. Depth is across all prices and cannot promise a fill at the best price.
- Require three consecutive observations for healthy, low or persistent same-side classifications. Empty and closed take precedence. Missing, stale or interrupted observations must never manufacture persistence. Use accessible labels and keep market eligibility, order placement, staff permissions and trading rules unchanged.

### Price depth and execution quality acceptance, 13 December 2026

- Add an on-demand MFA operator view for one ordinary published synthetic market, outcome and incoming side. Accept integer limits 1–99 and sizes 1–1,000,000. Expose only aggregates, with no identifiers for participants or orders. No trading mutations, public access or pilot cohort.
- Walk executable opposing prices in best-first order. Show available size within the limit, expected immediate fill and remainder, weighted price, total credits, marginal price, best-price slippage and the projected next quote. Use exact integer totals and decimal display only. Suppress live quotes after cutoff.
- Independently reconstruct opposing depth from committed commands and fills. Compare the pre-acceptance book walk with actual immediate fills. Separate immediate and eventual completion. Measure adverse slippage against the best opposing quote at acceptance, not an unrecorded participant preview. Never substitute current prices for historical prices.
- Count drops below the selected reference size at that limit after sufficient depth was first present. Count recoveries under five minutes separately. Exclude initial absence, unrecovered intervals from completed durations, and post-cutoff changes.
- Verify both sides and outcomes, partial multi-price execution, later maker fills, cancellations, duplicate requests, order-size boundaries, gaps, cutoff, authorization, mobile reflow and data removal on errors.

## Liquidity alert rehearsal acceptance, 14 December 2026

- Compare candidate thresholds with independently labelled synthetic incidents and benign cases. Report false alarms and misses by rule. Include split withdrawals, replenishment, resting intent, stale evidence and thin books.
- Keep collection off by default. Only an MFA operator may inspect, acknowledge or resolve internal episodes for published ordinary fixtures. Show scan freshness, priority, rule settings and history. No delivery, intervention or change to the trading path.
- Deduplicate across retries and restarts. Require acknowledgement before manual resolution. Rearm only after observed recovery. Missing samples cannot demonstrate recovery. Preserve operator actions and distinguish closure from recovery.

## Alert accuracy acceptance, 14 December 2026

- Compare the previous and proposed rules on identical labelled examples. Report hits, misses, false alarms, precision and recall by rule. Track first detection delay and duplicate episodes separately in timed engine scenarios.
- Detect cumulative cancellations that materially reduce depth, suppress replenished and deep-book cases, and distinguish continuous missing bids or asks from changing sides. Ignore pre-activity samples. Gaps and stale evidence cannot prove recovery.
- Check aggregate sweep costs and distinguish competitive untouched orders from distant or partially filled orders without inferring intent. Preserve aggregate opening evidence through review, restart and closure.
- Exercise real synthetic commands, retry and rearming, concurrent writes and scan timing. Verify MFA access and browser rendering. Keep collection opt-in, cadence unchanged and trading independent.

## Investigation acceptance, 14 December 2026

- Give each visible ordinary alert one investigation, including cleared and legacy episodes. Restrict reads and writes to MFA operators and enforce CSRF on writes. Keep pilot pause, scanner recovery and manual review independent.
- Require acknowledgement, then a classified finding with evidence source and rationale before completion. Preserve actor, time, prior findings and subsequent corrections. Reject stale conflicting writes, handle retries once and verify restart and rollback.
- Show immutable opening evidence, bounded nearby commands, executions and sampled depth with missing intervals explicit. Exclude trader identifiers and request keys.
- Filter and page all cases by UTC opening dates, market, category, alert kind, priority, status and finding. Summarise the full selection including review times, evidence gaps and duplicate classifications.
- Score scripted incidents and benign cases including silent misses separately from operator judgements. Keep independent labels outside operator views. Measure concurrent read cost. Preserve default-off collection, five-minute cadence and trading controls.

## Blind rehearsal acceptance, 14 December 2026

- Run 40 reproducible synthetic books through the real local engine, five-minute observations and alert rules. Include both outcomes, benign intervals, simultaneous events, price deterioration, missed observations, restart and closure. Check collateral, journal and reserves.
- Use an isolated test schema, loopback, disposable accounts and existing MFA and CSRF checks. Keep the runner and rehearsal endpoints off the application classpath. Never expose scenario intent or labels in the operator session.
- Bind a session to a plan, externally held salted answer key and revision before execution. Freeze observations and decisions before revealing labels. Reject changed inputs, duplicate or overlapping labels, incomplete sessions and reuse. Record failed runs separately.
- Allow independent manual observations for silent incidents without manufacturing alerts. Score by market, outcome, incoming side, rule and inclusive eligible interval. Count extra episodes, unexpected alerts, missed windows, review coverage, disagreements, uncertainty and timing separately.
- Report automated results as a baseline. Human review and approval of targets remain pending. No detector tuning, intervention, pilot activation, trading changes or real funds.

## Sampling reliability acceptance, 16 December 2026

- Give only the MFA pilot operator a read-only [sampling health report](LIQUIDITY_SAMPLING_RELIABILITY.md#operator-diagnostics). Show freshness, expected and committed counts, failure categories and recovery. Identify the process lifetime and hide stale status on a failed read.
- Preserve the first successful sample per bucket, the five-minute schedule, atomic rollback and the 500 ms lock timeout. Keep retry evaluation opt-in. Never scan after a failed capture or clear episodes based on a missing observation.
- Reproduce lock contention with the real exchange database. Compare controls against bounded retries and immediate probes, including paired trading latency and replay. Verify delayed capture, cutoff, missing buckets, alert scan failure, keyboard access, mobile reflow and role restrictions.

## Hybrid interface implementation

First increment of the approved direction, for local synthetic use. Bring the editorial masthead, forest and ivory surfaces, dark theme, compact phone navigation and featured question to the participant journey. Share typography, controls and semantic colours across sign-in and staff views.

- Keep one question per permitted result, honour existing filters and history, show the first open result in sort order and leave closed markets clearly labelled. Show only returned asks, activity and UTC cutoffs. Provide an empty-book description and an image-free reading path.
- Keep the first question visible at 320px. Check 320, 375, 390, 768, 1024, 1440 and 1920px, both themes, keyboard access and automated contrast. Retain the first-screen ticket and cancellation checks.
- Let readers inspect actual fills in execution order by outcome. Keep text history accessible, avoid fabricated movement and clear invalid selections when the data changes.
- Preserve deliberate limit entry, snapshot estimates, review, cancellation, balance visibility, staff MFA and independent approval. Reconcile through the disposable browser suite. No new market data, authentication or trading commands.
- Keep the book and price history beside the desktop ticket and stack the ticket first on phones. Show neutral instructions for an empty limit, retain numeric errors and never enable an incomplete order.

### Visual assets

The local bundle uses generated category illustrations from the approved study, encoded as WebP for delivery. They are illustrative only. Evidence and rules come from the published market. Latin variable fonts are served from the application with the corresponding licences for [DM Sans](../web/public/fonts/dm-sans-LICENSE.txt), [Newsreader](../web/public/fonts/newsreader-LICENSE.txt) and [Manrope](../web/public/fonts/manrope-LICENSE.txt). System fonts cover missing glyphs. No remote font or image service is involved.

On long portfolios, bound the height of secondary tables and keep them keyboard scrollable. On phones keep market names on a full line with labelled values below. Keep open-order cancellation and receipt navigation outside these secondary scrollers.

## Mobile order sheet

- At 56rem and below, open a named native dialog from the ticket button or an order book price. Keep the existing inline desktop ticket. One form and the existing submission path serve both layouts.
- Focus Side on ordinary entry and Price when a quote was chosen. Support Escape, explicit close and return focus. Allow scrolling to all estimates, rules and review information without background navigation covering the submit button.
- Closing or crossing the layout breakpoint preserves input for the mounted market and clears confirmation. Edits always require another review. Never submit on dismissal. Pause, cutoff, stale data, self-trade warning and uncertain results retain the existing controls.
- Exercise keyboard and touch, both themes, seven viewport widths, a changing book, partial fill, cancellation and replay with disposable verification. Confirm no write before confirmation and no duplicate order on resize.

## Portfolio overview

- Show available, reserved and total virtual credits together when balances are visible. Total includes only available and reserved credits. Exclude positions, pair backing and any estimate of future payouts. Preserve the balance preference.
- Keep cancellation on the first phone screen for the existing partial-fill journey. Show exact fill progress and the potential release. Keep receipt navigation and history accessible.
- Filter positions by outcome and sort by market, available shares or reserved shares. Filter results by completion and compare signed net credit flows on a common zero-centred scale. Identify incomplete markets as open exposure. Preserve text values, empty states and keyboard access.
- Keep controls local to the current portfolio. Validate against synthetic states in both themes, mobile reflow, cancellation, settlement and the disposable browser suite.

## Participant entry and account

- Keep sign-in compact and keyboard accessible. Mask the password by default and again on submission. Keep password-manager support, generic failure messages, staff authentication and configured invitation and recovery paths.
- In the optional Explore and Account guide, let readers compare YES, NO and VOID for two fully filled YES shares at 40 under the example 100/50 terms. Show payout and net change in credits. No commands or persistence from the example.
- Separate display preferences from in-app updates. Mark pending edits, allow local discard and save explicitly through the existing authenticated endpoint. Retain edits on failure. Keep the guide accessible from Account when hidden on Explore.
- Verify both themes and phone reflow, keyboard operation, isolation, sign-in, recovery and preference persistence in browser checks.

## Staff workspaces

- Identify each staff role and its responsibilities without changing role routing. Keep independent review, publication, challenge, settlement and pilot controls intact.
- Search publication and resolution queues by question or market ID and filter by displayed stage. Show counts, clear filters and distinguish empty results from unavailable data. Preserve author and resolver input through filtering. Keep rule text, sources and the publication audit visible together.
- Give pilot operators keyboard shortcuts to the incident, reconciliation, performance, liquidity, alert and support sections. Focus the destination without activating an action or opening a report.
- Verify 320px reflow, both themes, keyboard filtering, audit history, MFA and permission denials through synthetic checks and the disposable suite. No new endpoints or persistence.

## Participant walkthrough acceptance criteria

- When portfolio refresh fails, hide the header amounts and explain the interruption. Distinguish initial loading, unavailable records and a last known snapshot. Hide records after access denial. Keep cancellation available on a transient outage for previously loaded orders. Recover by reading again without replaying commands.
- Block new orders and pair actions while balances are unavailable. Invalidate any open confirmation. Retain ticket inputs and require a fresh review after recovery.
- On desktop and mobile, move focus to the review summary before placement. Enter in an input or on the summary must never confirm a reviewed order. Tab from the summary to the placement button. Keep the result in view after submission and preserve the existing uncertain-result retry path.
- Test the production build with synthetic accounts, both themes, keyboard, touch emulation, a failed refresh and the full trading and settlement journeys. Keep physical device and screen reader sign-off separate.
- Clear completed action notices on navigation so a prior market's action does not appear to belong to a different screen. Keep uncertain outcomes and their retry controls available across navigation.
- At 375 × 780, keep Save preferences and Discard changes fully above the bottom navigation on initial Account entry in both themes. Preserve 44px controls, wrapping and access at narrower widths.

## Participant redesign acceptance criteria

- Give the first open question visual priority. Keep search, category, state, sort and watchlist filters reachable, including on empty results. Give saved markets a direct navigation destination.
- Compare only successful, consecutive catalogue reads in this signed-in session. Show the latest observed change per visible market, distinguish asks from executions and clear comparisons on failure. Use the returned cutoff for relative time and retain UTC. Never simulate demand.
- Let participants inspect ordered fills by pointer and keyboard. Keep order review, mobile sheet, cancellation and eligibility unchanged.
- Show credit allocation from the existing balance snapshot, preserve balance privacy and make recent updates easy to scan. Keep onboarding examples isolated from orders. Retain all sign-in, MFA and preference controls.
- Check both themes, reduced motion, keyboard access, contrast and reflow from 320 to 1920 pixels. Keep first-screen order actions accessible. Use local art, no new tracking, feeds or persistent browser state.

### Dark-first discovery refinement

- Paint the dark theme before React loads. Light remains selectable for the page lifetime. A reload returns to dark. Check the entry page and all participant screens in both themes.
- Lead with the first sorted open question until the reader chooses another. Allow previous, next and touch swipes among open filtered results without duplicate cards, automatic rotation or new book requests. Reset that choice on filter changes. Keep closed or unavailable stories out of the lead.
- Display absolute cutoffs, with a countdown only in the final seven days. Distinguish missing asks from prices and provide a clear path into empty markets.
- Save or remove a market from its card using the existing authenticated preference command. Show confirmed state only, keep keyboard focus usable after removal and never submit orders from discovery.

### Personal discovery acceptance criteria

- Use dedicated local artwork for the fictional island election, film award and football final. Retain category fallbacks, readable titles and decorative image semantics.
- Offer an explicit For you ordering based on watchlist membership and chosen topics. Explain matches, preserve filters and reset temporary choices on reload or identity change.
- Give Updates a filterable activity history of observed changes, with links back to accessible markets. Preserve account preferences, distinguish snapshot observations from executions and discard inaccessible history.
- Show separately sourced, dated football results with links to official reports. Never imply live coverage or use those scores to determine fictional outcomes.
- Check dark and light modes, keyboard operation, narrow phones and desktop. Preserve the default sort and all trading gates.

The [discovery view](../web/src/Discovery.tsx) maps fixture IDs to generated local WebP images. The film reel, ballot box and River Foxes cup are illustrations. For you ranks open matches by selected topic, exact watchlist membership, then topics represented on the watchlist. Ties use the default closing order. Clear filters restores the default sort. Topic picks remain available until reload or sign-out.

The [activity feed](../web/src/ActivityFeed.tsx) retains the last 50 market observations across the catalogue. Multiple changes to one market within a check form one entry. A failed read clears the baseline and history. A market removed from the catalogue loses its history. On quiet visits the feed shows up to three current snapshots with watched markets first. Account notices retain their separate settings.

Scores are a manually reviewed historical selection. To add a result, verify the teams, score, stage, date and any shootout against an official report and add its link to the selection. Sources are CAF’s [26 July 2025 final report](https://www.cafonline.com/caf-womens-africa-cup-of-nations/news/nigeria-produce-stunning-comeback-to-beat-morocco-and-win-10th-wafcon-title/) and [25 July 2025 third-place report](https://www.cafonline.com/caf-womens-africa-cup-of-nations/news/ghana-edge-south-africa-on-penalties-to-clinch-wafcon-bronze/). Live coverage would require an approved data source.

### Nigeria discovery acceptance criteria

- Provide a dedicated Nigeria view for signed-in local simulation traders only. Publish dated, sourced context across sports, politics, entertainment and economics with WAT cutoffs. Keep real events outside orders, wallet, settlement, rewards and pilot flows.
- Support one private, immutable practice prediction per trader and event before its server cutoff. Track a daily set of up to three questions in Lagos time with no prizes. Keep prior picks visible after closing.
- Rank trending by local participation in 24 hours, movers by absolute change in participation between successive 24-hour windows, new by publication and closing soon by cutoff. Show counts and quiet states without inventing momentum.
- Allow following only consenting participants. Explain what is shared before opt-in and stop including their activity on withdrawal. Never publish individual prediction sides.
- Check links, filters, time boundaries, duplicate submissions, access restrictions, keyboard, reduced motion, dark and light themes and phone reflow. Preserve existing fictional-market journeys.

### Nigeria discovery operations

Open Nigeria from Explore as an eligible local trader. The [discovery API](../src/main/java/com/projectforecast/web/DiscoveryApi.java) uses the [separate practice tables](../src/main/resources/db/migration/V18__nigeria_discovery.sql). Database time controls the cutoff and the client advances the displayed countdown between four-second reads. A retry of the same answer returns success without adding another row. A conflicting answer, an unknown event or a new pick after cutoff is rejected. Existing credit, trading and resolution paths have no dependency on these tables.

The [Nigeria view](../web/src/Nigeria.tsx) measures activity from saved local picks. Trending uses the last 24 hours, movers rank the absolute difference between the last two 24-hour counts and following counts people you follow who picked each question. Zero activity produces an empty state. New covers seven days from publication. Closing soon puts the nearest open cutoff first. Daily progress counts new picks since midnight in Lagos up to three, bounded by remaining questions. Previously answered questions cannot be replayed for progress. Once the catalogue is exhausted, more editorial questions are required.

Joining the circle makes a local username discoverable and lets followers infer participation in particular questions, including prior picks. Only the author receives their answer and timestamp through the API. Leaving removes followers. Aggregate participation is visible regardless of membership.

### Editorial sources checked 27 December 2026

The [story catalogue](../web/src/NigeriaStories.ts) is maintained by hand. Sources provide context, not outcome certification. All thresholds, questions and pick deadlines are editorial choices. Recheck schedules, eligibility and links before adding or extending coverage. Add a fresh event ID by migration and a matching story with local illustrative artwork. Never repurpose an answered ID or rely on a browser countdown to enforce the cutoff.

- [CAF draw and tournament dates, 19 May 2026](https://www.cafonline.com/afcon/news/the-road-to-east-africa-mapped-out-the-qualifier-draw-for-the-totalenergies-caf-africa-cup-of-nations-pamoja-2027-concluded/) and [CAF Brazil 2027 draw correction source, 11 December 2026](https://www.cafonline.com/womens-football/news/african-teams-learn-their-fate-in-draw-for-fifa-women-s-world-cup-brazil-2027/).
- [NGX weekly report, 24 December 2026](https://doclib.ngxgroup.com/market_data-site/other-market-information-site/Week%20Market%20Report/Weekly%20Market%20Report%20for%20the%20Week%20Ended%2024-12-2026.pdf#page=2) and [CBN meeting calendar for 2027](https://www.cbn.gov.ng/MonetaryPolicy/calendar.html).
- [Recording Academy nominee profiles, 22 December 2026](https://www.grammy.com/news/2027-grammys-nominations-best-african-music-performance-nominees/).
- [INEC election calendar for 2027](https://www.inecnigeria.org/elections/calendar/).

### Live experience acceptance criteria

- A committed exchange order or cancellation prompts connected traders in the same simulation to refresh authorized snapshots without reloading or losing a draft. Keep polling through interruptions, show connection state and resync after reconnect.
- On new practice picks, refresh local Nigeria counts after commit. Keep answers private and omit all practice signals from the pilot.
- Show recent anonymous executions with time, side of the binary outcome, quantity and price. Animate changes to recorded price history, respect reduced motion and leave quiet markets honest.
- Let participants select watchlist price sensitivity and closing reminders. Keep a bounded, readable session inbox with unread indication, links and dismissal. Suppress duplicate alerts and remove inaccessible or unwatched items.
- Verify real socket delivery, recovery, alert behavior and phone and desktop usability. Preserve separate practice and pilot boundaries.

### Phase 3 performance acceptance criteria

- In Nigeria, show all-time personal picks, pending results, correct answers and accuracy. Show each saved pick with its result in My picks. Only score closed questions with a reviewed result. Keep accuracy blank until scored. In Portfolio, total realised virtual credits over completed markets only.
- Count distinct Lagos pick dates from database time. Show current and best consecutive days. Yesterday keeps a streak active through today. A missed calendar day breaks it even if questions run out.
- Offer separate local accuracy and current streak rankings. Require explicit leaderboard opt-in independent of Following. Include eligible local traders only. Hide zero streaks and require three scored picks for accuracy. Equal scores share rank, then sort by username. Explain sample size and inference risk before joining. Leaving removes both listings on refresh.
- Verify day boundaries, gaps, ties, result gating, privacy, withdrawal, narrow screens and unchanged balances. Keep all features internal with no prizes, pilot exposure or exchange side effects.

### Reviewing practice results

The [practice performance migration](../src/main/resources/db/migration/V19__practice_performance.sql) starts with no results. After cutoff, verify the exact question against dated primary evidence and record the review in a new migration with the event ID, boolean outcome, HTTPS source URL and review timestamp. Leave ambiguous or cancelled questions pending. A review before cutoff or dated in the future is excluded. The runtime can read results but cannot publish them.

Participants can review sources under **Nigeria → My picks**. The [scoring code](../src/main/java/com/projectforecast/web/PracticePerformance.java) compares fractions before display rounding. The rankings share only username, rank and the qualifying score for each list. In small groups these counts can reveal answers by inference. Joining or leaving has no effect on the circle, stored picks or private history.

### Phase 3.2 achievement acceptance criteria

- Show a private badge collection in Nigeria → Performance. Count saved practice picks (1 and 5), best consecutive Lagos days (2 and 3) and correct reviewed picks (1 and 3). Pending or incorrect picks never count as correct. Show each goal and capped progress in text.
- Automatically award the highest cosmetic title at 1 (Rookie), 3 (Scout), 5 (Analyst) and 6 (All-star) badges. Show the next milestone or collection completion. Announce new badges once per change while Nigeria stays open. Restore earned badges from account history without replaying announcements on first load.
- Keep achievements independent of circle and ranking consent, trading, credits and prizes. Check empty, partial and complete collections, repeated reads, mobile reflow, accessibility and unchanged balances.

### Phase 3.3 social acceptance criteria

- In Nigeria, let a participant preview and download a PNG of a saved practice prediction. Include the question, topic, Yes or No and a simulation label. Exclude account data, balances, timestamps and links. Warn before export. Never send or upload the card automatically.
- Provide a Profiles directory with an editable symbol and favourite topic from fixed choices. Only eligible local traders can opt in to displaying their username and these fields. Hide on withdrawal. Keep profiles independent of following, badges, leaderboard consent and discussions.
- Attach a plain-text thread to each published practice question. Limit each trader to three distinct comments of up to 400 characters per question. Show their own pending and declined states. Only approved comments from eligible local traders may appear for others, without author names. Explain that staff see authors.
- Give only MFA market reviewers a queue for approving, declining and removing comments. Preserve an append-only record of reviewer, action and time. Reject invalid transitions and duplicate publication. Verify privacy, permissions, retries, mobile accessibility, export and moderation in the isolated browser suite. Keep pilot, trading and credit flows separate.

### Practice discussion review

Run the local migration before starting the browser exchange. Use fictional accounts and text only. In **Nigeria**, open **Discuss** on a question. Once submitted, the text is final. An identical trimmed submission reuses the previous comment, including after rejection or removal. The three-comment allowance includes all states. Participants should avoid identifying information because wording can reveal identity even without an author label.

Sign in as the MFA market reviewer. In **Staff markets → Discussion review**, read the question and comment. Approve civil, relevant contributions. Decline personal information, abusive content, links, promotions or unrelated messages. Remove previously approved comments if a concern emerges. Decisions are final. The [review endpoint](../src/main/java/com/projectforecast/web/DiscussionReview.java) appends actions to the [local moderation history](../src/main/resources/db/migration/V20__practice_social.sql). The app retains submitted text for review. Removal hides it from other traders on refresh. The author can still see the text and status.

The [profile and sharing controls](../web/src/PracticeSocial.tsx) never publish a pick to the discussion. A PNG contains the chosen answer, so keep test downloads within the team. Hiding a profile cannot recall a downloaded image or change separate leaderboard and circle choices.

### Phase 4 intelligence acceptance criteria

- Add a searchable, topic-filtered News view in Nigeria. Group related practice questions under reviewed reports, show dated publisher links and distinguish reported facts from editorial interpretation. Open the associated question without placing a pick. Keep links user-initiated and never infer a result from a report.
- Correct the Super Falcons context and close new picks for the disputed premise while keeping history and leaving the question ungraded.
- Offer on-demand 7 and 30 UTC calendar day exchange trends by outcome. Read all matching persisted fills independently of the 100-print chart. Show daily volume, fill count, range, volume-weighted mean price and movement between observed days. Leave gaps visible. Include current resting bid and ask depth separately. Keep calculations exact until display.
- Limit the read to eligible local participants and published non-pilot markets. Test dated source links, question navigation, withdrawal, access controls, empty and sparse data, weighted prices, mobile reflow and accessibility. No balances, order commands or settlement rules change.

### Market intelligence operations

The [News view](../web/src/PracticeNews.tsx) loads a [curated JSON feed](../web/public/practice-news.json) from the local site on entry. It uses public editorial text only. Review the publisher, HTTPS link, dates and question IDs before adding a report and rebuilding the site. Use a unique source URL per entry and set `checked` for calendar access dates. Published reports sort newest first, then calendars. Unavailable or invalid feeds offer a retry. New publishers require an explicit hostname mapping. No live syndication provider is connected.

Alongside the discovery sources above, the feed references the [CAF qualifier preview of 15 November 2026](https://www.cafonline.com/afcon/news/nine-nations-eye-early-qualification-as-decisive-totalenergies-caf-afcon-pamoja-2027-matchday-4-approaches/) and [CBN meeting 308 communiqué of 24 November 2026](https://www.cbn.gov.ng/Out/2026/CCD/MPC%20Communique%20No%20165%20of%20November%202026.pdf#page=1). The [cutoff migration](../src/main/resources/db/migration/V21__close_disputed_practice_question.sql) closes the Super Falcons question. Existing picks count as participation, excluded from pending and scored totals.

The [history read](../src/main/java/com/projectforecast/web/ExchangeReadModel.java) groups fills by taker acceptance date and outcome, with no actor data. The [analytics panel](../web/src/MarketTrends.tsx) uses the response timestamp to select calendar days including the current partial day. Daily bars scale to the period peak. Select Daily breakdown for values. Price movement compares the first and last active daily weighted means before rounding. A single active day has no comparison. Depth sums outstanding shares at every displayed price on each side of the current book, including the participant’s orders. It does not predict executable quantity at a particular price.

### Phase 4.1 editorial acceptance criteria

- In local web mode automatically ingest a bounded JSON inbox on startup and every minute. Use a bundled example when no local inbox exists. Validate publisher and HTTPS host, date, question and text. Reject malformed batches without partial imports, deduplicate retries and expose ingestion health without raw errors. No unapproved network provider.
- Give MFA market reviewers a queue with source links, linked questions, required editorial context, approve now, schedule, decline and withdraw. Record immutable decisions. Only approved, due, unwithdrawn updates for published practice questions can appear on the question and in News. Use database time and survive restarts without repeated delivery.
- Give eligible local traders opt-in alerts per practice question. Store follows and individual read receipts per account. Show unread updates published after subscribing across sessions, with no backlog on resubscription. Keep all delivery in-app. Keep existing curated reports available.
- Test invalid input, automatic ingestion, duplicates, reviewer separation, publication timing, alerts, withdrawal and pilot isolation. Keep trading, cutoffs, settlement, balances and public release unchanged.

### News inbox and publication

Run the local migration before starting the updated web server. The [importer](../src/main/java/com/projectforecast/web/NewsImport.java) reads `incoming-news.json` beside the configured accounts file (normally `.forecast-local/incoming-news.json`). If absent, it scans the [bundled example](../src/main/resources/news-inbox.json) based on the [CBN calendar checked 27 December 2026](https://www.cbn.gov.ng/MonetaryPolicy/calendar.html). Use an empty JSON array for an idle inbox. External feeds default to off. Emails, browser notifications and social posting are disabled.

An approved local producer can replace the file atomically. Use the example's array format with up to 100 items and 256 KiB per batch. Each item needs a publisher, unique HTTPS URL, UTC source or verification date, headline (180 characters) and summary (800 characters). Supply an existing practice event ID or omit eventId for automatic matching. Use the exact publisher and host pairs in the importer. One invalid entry rolls back the batch. Existing URLs retain their first accepted contents. Rescanning never reinstates a rejected or withdrawn item. Do not put personal data or credentials in the file.

The [review dashboard](../web/src/Editorial.tsx) shows the last scan and candidate states. Select **Scan inbox** for immediate retry. Verify the source and related question and supply a short explanation. Leave the time blank to approve now or enter a future local time. The browser sends an absolute timestamp. The [database view](../src/main/resources/db/migration/V22__practice_editorial.sql) makes approved items visible when due, including after a restart. Staff can withdraw scheduled and live items. The runtime cannot rewrite the review history. Previously downloaded or copied information cannot be recalled.

Breaking updates take priority in News and on the related question. Otherwise new reports appear first. Existing static reports remain separately maintained. A live update with the same URL takes precedence while published. Follow questions privately to receive unread indicators for subsequent publications. Mark individual reports read, or stop following to clear the corresponding alerts. The four-second read refreshes open sessions. Publication does not create orders or resolve questions.

### Phase 4.2 provider acceptance criteria

- Integrate NewsAPI on the server behind a default-off setting and private key. Fetch only a fixed HTTPS endpoint, use header authentication, cap response size and time, refuse redirects and validate each publisher host. Keep failures isolated from the local inbox and trading scheduler. Show scan status without credentials or raw errors.
- Suggest one Nigeria practice question from headline and summary terms when the best match is unambiguous. Preserve explicit local mappings. Show the reason and allow MFA reviewers to assign or correct the question on approval. Unmatched articles require a selection. Never automatically publish or change an exchange market.
- Let reviewers flag timely reports as breaking. Show the label only while live, for up to one hour from publication and within 24 hours of the source time. For date-only inputs use UTC midnight. Hide it on withdrawal. Keep news alert preferences intact.
- Show review volume, approval rate, turnaround, pending age, source distribution and match coverage without participant data. Test provider parsing and failures offline, matching, overrides, scheduled visibility, expiry, privacy and analytics.

### NewsAPI operations

The [connector](../src/main/java/com/projectforecast/web/NewsProvider.java) implements the [NewsAPI Everything endpoint](https://newsapi.org/docs/endpoints/everything) and [header authentication](https://newsapi.org/docs/authentication), reviewed 28 December 2026. This is a proposed provider, with no agreement or live access verified. Before enabling, record approval of the provider, publisher coverage, allowed retention, display rights, freshness and request budget for this internal use. Review the [provider plan](https://newsapi.org/pricing) separately. A successful scan cannot establish complete or real-time coverage.

After approval, put the authorised API key alone in a private regular file named `newsapi.key` beside the accounts file (normally `.forecast-local/newsapi.key`, mode 0600). Keep it out of source control, browser variables and logs. Set `FORECAST_NEWSAPI_ENABLED=true` only for the local web process and restart. To stop polling, unset the flag and restart. The separate **Scan inbox** control only reads the local file. To exercise matching offline, omit the event ID from a local inbox item.

The worker requests up to 50 recent English-language items at startup and every 15 minutes. Queries are fixed and include no trader data. The domain filter covers Punch, Premium Times, Channels TV, BusinessDay and The Guardian. Coverage depends on the feed. Only HTTPS article URLs on the configured domains or their www variants are admitted. No article pages or images are fetched. Redirects, oversized payloads and failed responses do not publish anything. Check **Source health** for the last result, received, imported and invalid counts. A valid URL already in the inbox is skipped. There is no backfill beyond the current page. Failed requests wait for the next cycle.

The [matcher](../src/main/java/com/projectforecast/web/NewsMatch.java) compares distinct terms against the headline (two points each) and summary (one point if absent in the headline). A unique highest score suggests a practice question. Broad matches can be wrong. Verify the question and source before approving. No match or a tie leaves the selection blank. The [review history](../src/main/resources/db/migration/V23__editorial_matching.sql) keeps the suggested and final question separate. Breaking status requires explicit reviewer selection and expires at the earlier of one hour after publication or 24 hours after the source timestamp. Local date-only inputs use midnight UTC. Participants see the change on refresh.

**Editorial analytics** uses the whole queue, independent of the status filter. Review time runs from intake to the first decision. Approval rate includes later withdrawals in the original approvals. Automatic coverage counts unique suggestions among articles without supplied IDs, including suggestions subsequently corrected. Publisher counts include all states. Metrics do not measure readership, accuracy or trading demand.

### Phase 4.3 briefing acceptance criteria

- Provide a daily in-app briefing in Nigeria, dated by the existing Lagos practice clock. Use followed questions and session interests to explain the ranking. Separate today's updates from dated background, group related coverage, show closing times and preserve reviewed source links and full context. Recompute on refresh and hide withdrawn live reports.
- Generate concise extractive summaries locally by selecting intact sentences from reviewed summaries. Never summarize unreviewed provider material, send reading history externally, imply a recommendation or invent missing news.
- Show exchange market sentiment as a limited measure of executed order flow per outcome in the existing 7 and 30 day windows. Compare buyer-initiated and seller-initiated shares with integer arithmetic. Show sample size and both sides. Withhold direction below five fills. Above that threshold, label a side only when it exceeds 60% of shares. Exclude resting orders and practice answers.
- Recommend distinct accessible open questions and exchange markets, keeping the two catalogues separate. Explain topic links, honour the current account's watchlist and exclude self, expired or unavailable items. Never submit a pick or order through a recommendation.
- Check summary selection, quiet periods, Lagos rollover, personal ranking, sparse flow, direction thresholds, navigation, narrow screens, accessibility and pilot isolation.

### Daily brief and market sentiment

**Nigeria → Daily brief** builds an in-app edition on demand. The [briefing](../web/src/DailyBrief.tsx) uses the server-based Nigeria clock and changes day at midnight in Lagos. It shows remaining cutoffs today, then up to four topics with an option to expand. Breaking reports lead, then privately followed questions, chosen Explore categories, same-day updates and recent coverage. Choose categories in either screen for this session. Follow individual questions in News to retain preferences across sessions. Reading the briefing does not mark an alert as read. No email or push delivery is enabled.

The [local selection rules](../web/src/intelligence.ts) group coverage by practice topic and collapse repeated source URLs. Each topic shows up to two highlights. For each report the app favours complete sentences with terms shared with its headline and topic, numerical details and the opening sentence. Adjacent qualifications starting with “but”, “however”, “instead” or “yet” stay attached. Summaries can omit nuance. **Report and context** retains the complete reviewed summary and editorial interpretation alongside a link to the publisher. Calendar verification alone never counts as a fresh report.

Exchange detail recommends at most three other open markets in the same category from the current authorised catalogue. Watched markets rank first, then earlier cutoffs. Practice links stay in the separate Nigeria experience.

**Historical trends and depth** reports buyer- and seller-initiated shares per selected outcome and UTC window. The [read model](../src/main/java/com/projectforecast/web/ExchangeReadModel.java) uses the incoming order’s side for every matched fill. The [sentiment panel](../web/src/MarketTrends.tsx) labels a direction only at five or more fills and strictly over 60% share volume. A fill can be one of several from a single order. The measure cannot establish how many people hold an opinion, their intentions or an event probability. No direction is inferred for a quiet market.

### Phase 4.4 notification acceptance criteria

- Let non-pilot traders organise saved exchange markets into private named lists, filter the Watchlist by list and remove memberships without losing the original bookmark. Persist each market's memberships and rules across sign-ins. Removing a bookmark clears its rules and memberships.
- Support market overrides for the minimum ask movement in virtual credits, YES or NO or both, rises or falls or either, closing reminder and mute. Preserve tab defaults and the Account trade preference. Compare consecutive successful snapshots only. Missing asks are never zero. No inferred moves after failed reads or duplicate reminders.
- Make Updates the notification centre with unread count, individual read status, mark all read, filters, dismissal, market links and access to private news alerts. Phase 4.4 kept 30 exchange notifications per signed-in tab. Phase 4.5 replaces this limit with account history for ordinary traders.
- Verify access boundaries, input limits, persistence, movement thresholds, stale data, mobile accessibility and existing pilot behaviour. Keep trading, settlement and staff alerts unchanged.

### Custom watchlists and notification centre

Apply [migration V24](../src/main/resources/db/migration/V24__market_alert_preferences.sql) before starting the updated local server. Open a saved market and expand **Lists and alerts for this market**. Enter up to six comma-separated names per market or select existing names. Each case-sensitive name can have up to 32 letters, digits, spaces, underscores or hyphens and must begin with a letter or digit. Save to apply. Select a list in **Watchlist** alongside the existing catalogue filters. Removing a bookmark forgets its memberships and rules. Reload other signed-in tabs to pick up saved changes.

[Market settings](../web/src/WatchRules.tsx) override the account defaults. A minimum of 1–99 virtual credits applies to each change in YES or NO ask independently. At one credit with either direction selected, the arrival or disappearance of an offer is shown with a dash. Directional alerts require two numeric asks. Muting suppresses new live notifications for that market. A closing reminder runs once per observed cutoff, while the server is running. Sampling delays can hide intermediate moves.

**Updates → Notification centre** shows the latest 30 [watchlist notifications](../web/src/Live.tsx) on the account. One update can appear in more than one filter. Opening an alert marks it read. Dismissing the catalogue banner marks that entry read, while dismissing a row removes it. Clear removes all live entries, including filtered ones. Only pilot alerts reset on reload or sign-out. News alerts retain their own read controls. Account activity and trade receipts remain separate.

### Phase 4.5 notification acceptance criteria

- Keep the latest 30 watchlist notifications per eligible ordinary trader in PostgreSQL. Retain read, unread, dismissal and clear actions across sign-ins. Scope reads, writes and delivery to the authenticated owner or eligible background recipient. Forget notifications and sampling state on unwatch. Preserve the pilot's session-only experience and separate news receipts.
- Sample published non-pilot markets on the local server while browsers are closed. Respect saved market overrides, mutes, trade preferences and account defaults. Compare successful samples only, avoid replaying a closing reminder and give a new watch a fresh baseline. Prevent duplicate sampling across workers.
- Offer persistent notification preferences for movement, closing and trade activity, plus independent opt-in email and browser push. Show availability, retry failures within a bound and stop pending sends after opt-out. Keep the inbox usable without delivery services or browser permissions.
- Disable delivery by default. Restrict email to synthetic mailboxes on a loopback SMTP receiver. Use explicit device permission, a private local signing key and approved push service origins. Keep pushes generic and omit credentials and destinations from logs. No real participant outreach.
- Verify persistence, account isolation, pilot denial, sampling and retry behaviour, opt-out, local transport handling, mobile controls and regression coverage with disposable data.

### Notification delivery

Run the documented migration step through [V27](../src/main/resources/db/migration/V27__notification_management.sql), including [V25](../src/main/resources/db/migration/V25__persistent_notifications.sql) and [V26](../src/main/resources/db/migration/V26__notification_schedule.sql). No delivery credentials or provider are needed to use the inbox. Open **Updates → Notification preferences**. Select a movement threshold and reminder time, then save. Use **Account → Trade updates** to control fill alerts. Each [saved market](../web/src/WatchRules.tsx) can override the first two settings or mute all future alerts. Unwatching deletes that market's history.

The [sampler](../src/main/java/com/projectforecast/web/NotificationSampler.java) compares published markets about every four seconds on the server, including when browsers are closed. It skips price comparisons after a gap of more than 15 seconds. The first quote establishes a baseline. Trade counts can span a restart. One alert may combine prices, closing and fills. This is sampled history and can omit intermediate changes. [Inbox actions](../src/main/java/com/projectforecast/web/NotificationApi.java) address only entries already listed for the signed-in trader. Changes from another tab appear on refresh. No historical alerts are backfilled on upgrade.

Optional channels apply to new watchlist alerts only. The [delivery worker](../src/main/java/com/projectforecast/web/NotificationDelivery.java) claims each pending entry before network I/O. Each channel gets up to three attempts spaced at least a minute apart. Queued work expires after 48 hours while the worker is running. A crash after acceptance can cause a repeat. Opting out cancels queued attempts. An in-flight message cannot be recalled. Clearing, dismissing or ageing out of the 30-entry inbox also removes pending work. News read receipts, account receipts and staff alerts are independent.

- **Local email.** Start a non-forwarding SMTP test receiver on loopback. For a receiver on port 1025 start the local server with `FORECAST_NOTIFICATION_SMTP_PORT=1025 ./local/with-db.sh web`. Check **Email watchlist alerts** and save. Messages go to the simulation username at `forecast.test` through 127.0.0.1 only. Port 0 disables email. No personal addresses, public SMTP routing or production opt-ins are configured.
- **Browser push.** Default off. Enabling this mode can contact an external browser push service. Leave it off for offline simulations. The local flag `FORECAST_NOTIFICATION_PUSH=true` enables signing and registration. The [signer](../src/main/java/com/projectforecast/web/WebPush.java) creates a mode-0600 key file named `notification.key` beside the private accounts file. Keep it private and stable. Use **Enable push on this browser** on a personal device and grant permission. One device per account is supported. Disable push before switching. This removes the server destination. Browser permission is controlled separately in the browser. Sign-out retains the opt-in. Expired endpoints returning 404 or 410 are disconnected.
- **Privacy.** A push subscription URL is sensitive. Keep it out of logs, screenshots and support tickets. Only selected HTTPS paths on Google, Mozilla and Apple push services are accepted. Requests carry no market content. The [service worker](../web/public/notification-worker.js) displays a generic reminder that opens Updates. The protocol references are [RFC 8030, December 2016](https://www.rfc-editor.org/rfc/rfc8030) and [RFC 8292, November 2017](https://www.rfc-editor.org/rfc/rfc8292). External delivery trials, provider terms, production contact details and real-user retention remain open.

### Phase 4.6 scheduling acceptance criteria

- Persist optional smart grouping, quiet hours and a daily email digest per eligible ordinary trader. Default to the existing immediate behaviour. Use Lagos time, reject malformed times or equal quiet boundaries and support overnight windows.
- Keep the in-app inbox immediate. Defer both delivery channels during quiet hours. Group routine updates at five-minute boundaries in smart mode and prioritise closing alerts outside quiet hours. Never override quiet hours. Reflect changed schedules on queued items.
- Combine due watchlist alerts in one personalised email per daily window, including market, time and change. Skip empty digests and honour channel opt-out, unwatch, mute and dismissal. Maintain independent retries for email and push. Keep synthetic local email and external delivery defaults unchanged.
- Show private notification analytics for the retained inbox, including alert types, read state, pending work and accepted email and push batches. Never infer opens or device receipt from provider acceptance. Include no third-party tracking.
- Test timing boundaries, delayed digest delivery, grouping, account isolation, retry limits, analytics and accessibility. Preserve pilot, news, trading and settlement boundaries.

### Scheduling and analytics

Under **Updates → Notification preferences**, save a delivery schedule for this account. Times follow **Africa/Lagos (WAT)**, independent of the browser clock. Leave all scheduling options off to keep immediate watchlist alerts. Enabling a schedule does not subscribe an account to either channel. The inbox stays current during quiet hours.

- **Smart scheduling** groups routine email and push at the next five-minute boundary. Closing events are first in the queue and skip this delay. A daily email digest takes precedence over smart email timing.
- **Quiet hours** hold both channels from the selected start, inclusive, until the end, exclusive. Start and end must differ. For example, 22:00 to 07:00 crosses midnight. A 06:00 digest waits until 07:00 and includes eligible changes up to that release. A closing reminder due at 23:00 also waits until 07:00. The market may already be closed when the reminder arrives.
- **Daily digest** combines pending email alerts from saved markets into one time-stamped summary. The account's selected thresholds, outcomes, muted markets and trade settings determine which alerts are generated. No changes means no email. The digest setting has no effect on push. Save an email opt-in separately when local delivery is configured.
- **Notification analytics** describes the current account's retained inbox across all filters. Read percentage is rounded to the nearest whole percent. An alert may count in several categories. Pending counts alerts with remaining delivery attempts, including deferred items. Each accepted batch counts once per channel, even when it contains multiple alerts. Dismissing the last entry for a batch removes it from these counts. Counts begin with V26. No tracking pixels, external telemetry, device delivery receipts or email open tracking are used.

The [schedule](../src/main/java/com/projectforecast/web/NotificationSchedule.java) uses the original alert time and each channel's retry deadline. The [queue](../src/main/java/com/projectforecast/web/NotificationQueue.java) re-evaluates saved preferences on every poll, reserves attempts transactionally and releases database locks before sending. Only due alerts for one account and channel share a batch. An outage or changed schedule can consolidate overdue work. Dispatch is best effort, subject to server availability and inbox retention. A missed acknowledgement can cause a repeat. An external production rollout remains out of scope.

### Phase 4.7 alert management acceptance criteria

- Rank unread alerts ahead of read history. Prioritise closing alerts, then unusually large qualifying price moves, then combined trade and price updates. Show why an alert ranks highly and allow a chronological view. Never use inferred probabilities or bypass channel preferences, quiet hours or digests.
- Group retained alerts by market, with an expandable history, unread counts and group read controls that respect filters. Keep individual links, read status and dismissal.
- Let eligible traders snooze a watched market for 15 minutes, one hour or one day, see its return time and resume early. Save the deadline on the server, covering existing and new alerts across sessions. Pause banners, active unread counts and outbound delivery while keeping history accessible. Unwatch clears the pause.
- Provide private delivery monitoring for email and push with attempt counts, timing, queue state, acceptance, retries, failure, expiry and cancellation. Keep channels independent and hide destination identifiers, response bodies and credentials.
- Test priority boundaries, grouping, accessibility, snooze expiry and isolation, delivery outcomes and regression behaviour in a disposable simulation. Preserve the pilot experience and existing channel opt-ins.

### Alert priority, snooze and delivery monitor

After [migration V27](../src/main/resources/db/migration/V27__notification_management.sql), ordinary traders can open **Updates → Notification centre**. The [grouped inbox](../web/src/AlertGroups.tsx) starts in **Priority by market**. It puts active markets first, then snoozed markets. Within each section the highest ranked matching alert leads each group. Unread alerts lead read history, with newer entries breaking ties within a priority. **More alerts** expands the rest. **Mark group read** affects the matching alerts in that group. **Newest first** switches to individual entries in time order.

The [sampler](../src/main/java/com/projectforecast/web/NotificationSampler.java) classifies only changes that pass the participant's saved rules. A closing reminder or closure takes precedence. Next come numeric ask changes of at least five virtual credits and at least twice the effective minimum. For example, with a three-credit minimum a six-credit move qualifies. Missing quotes never count as large moves. Combined price and trade alerts follow, then routine activity. **High priority** selects the first two levels. Priority also orders eligible delivery work and digest contents. A high rank cannot override consent, quiet hours, a daily digest, a snooze or a market mute.

**Snooze market** pauses banners, active unread counts, email and push for 15 minutes, one hour or one day. The server stores the return time. A snooze applies to the entire market, including alerts created while paused. Use **Snoozed** to review them, or **Resume now** to end the pause even after clearing the inbox. Snoozed items remain in analytics. Due work resumes on the next eligible poll, subject to quiet hours, retention and retry limits. In-flight messages cannot be recalled. Unwatching clears the pause and alert history.

**Delivery monitor** shows the email and push state for each retained alert. Expand an event for recorded attempt counts, changes and the next eligible time when known, in WAT. Off means the channel was not queued. Unknown indicates missing historical information before V27. Accepted records a transport acknowledgement only. A retry waits at least a minute. After three attempts the worker stops. Unconfirmed indicates a final attempt without a recorded outcome. Expired work and invalidated push devices are flagged. Counts refer to alerts, so a single digest can account for multiple entries. The monitor omits destinations, credentials and transport error text. No separate delivery history survives dismissal or inbox eviction.

### Phase 4.8 price target acceptance criteria

- Ordinary local traders can set, edit or clear one private YES or NO ask target per saved market. Accept whole virtual credits from 1 to 99. Show a preview with the latest available ask, crossing direction and any mute before saving. Removing a bookmark clears the target.
- Compare consecutive open-market numeric samples up to 15 seconds apart. A rise requires a previous ask below the target and a new ask at or above it. A fall reverses those comparisons. Initial, stale, missing and first post-edit observations establish a baseline. Staying beyond a target never repeats the alert. Returning across it allows a later crossing.
- Targets work independently of movement filters. Combine coincident events in one inbox entry. Rank targets alongside large moves, below closing alerts. Support the Targets filter and analytics and preserve existing mute, snooze, delivery and retention rules. No order or execution follows from an alert.

### Phase 4.9 notification search and catch-up acceptance criteria

- Ordinary local traders can search the last 30 retained watchlist alerts by question, message and event type. Ignore case and extra whitespace. All words must match within a single alert. Keep search and filters in memory. Leave the pilot, tab-only alerts and news inbox unchanged.
- Combine search and event type with market, read or snooze status, priority, rolling time window and delivery status. Show counts and a reset even with no results. Filter before grouping or sorting. Hide global dismissal while filtering and limit bulk reads to visible active unread matches.
- Summarise the participant's whole active unread inbox independently of filters. Count distinct markets, high priority alerts, targets and closing events. Preview the leading alert for up to three markets in server priority order with shortcuts to their unread items. Exclude snoozed and read entries. Opening the summary or filtering never marks alerts read.
- Verify combined filters, empty states, catch-up ordering, privacy, keyboard accessibility and 320px reflow. Preserve notification preferences, delivery and retention.

### Phase 4.10 personalised dashboard acceptance criteria

- Give ordinary local traders a dashboard in Watchlist. Apply the current custom list, search, status and category before calculating totals or ranking entries. Exclude closed and elapsed markets and hide the dashboard during a failed catalogue read. Preserve existing empty states and pilot views.
- Show the open count, number closing within 24 hours and shares traded since observation began for those markets. Start volume at zero on the first successful observation. Use the existing catalogue refresh with no extra requests or permanent tracking.
- Highlight up to three markets by largest absolute net YES or NO ask change. Show both outcomes in virtual credits with accessible text and miniature trend lines. Retain up to 12 successive distinct quotes per outcome in this tab. A missing ask breaks that side's series. Reset on failed reads, unwatch, disappearance or close.
- List the next three cutoffs in ascending order with Lagos date and time and links to market details. Verify expiry, filtering, baseline recovery, keyboard access and 320px reflow. The dashboard is informational and cannot initiate a trade.

### Phase 4.11 watchlist history acceptance criteria

- For eligible ordinary local traders retain the newest 120 observations per saved market in PostgreSQL across reloads and sign-ins. Capture the first open sample, changes in asks or traded volume, refreshes after sampling gaps and a checkpoint after 15 minutes without changes. Show existing history after close. Removing a bookmark deletes its history. Never backfill missing prices or cross a sampling outage with a continuous chart line.
- Offer historical YES and NO ask charts in virtual credits for one or two different markets in the filtered watchlist. Use a shared time and price scale, range selection, pointer and keyboard inspection, exact timestamps in Lagos time and an accessible text alternative. Compare latest sampled asks and observed share volume changes. Report missing or sparse data explicitly.
- Let each trader order and hide dashboard panels, preview edits, save across sign-ins and restore defaults. Require at least one visible panel. Keep the session summary separate from durable samples. No order, notification preference, delivery or pilot behaviour changes.
- Test ownership, role restrictions, CSRF, invalid layouts, retention, unwatch cleanup, chart gaps, comparison alignment, persistence, mobile reflow and keyboard access.

### Phase 4.12 analytics and watchlist report acceptance criteria

- Show each selected market's quote count, sampled low, median and high, net ask change, largest consecutive move and observed traded shares. Use whole virtual credits for prices and exact integer volume differences. Use the midpoint of the two central quotes for even-sized medians. Never infer a price from a missing ask or compute a move across a gap.
- For 1 hour, 24 hours and 7 days, compare the selected outcome against the immediately preceding equal window using the same boundaries for both markets. Assign boundary samples once, show actual sample coverage and make unavailable values explicit. All retained uses the available history without an invented prior period. These statistics describe market activity only.
- Suggest up to three open, unexpired and unsaved markets from the ordinary trader's authorised catalogue. Explain each match using chosen topics and categories represented in the filtered watchlist. Exclude unrelated results. Do not record clicks or create orders.
- Download a CSV on request for the current filtered watchlist. Recheck saved ownership on the server. Include both outcomes, coverage, timestamps and period metrics. Exclude identifiers for participants, private settings and list names. Handle spreadsheet formulas, quotes and line breaks safely. Do not download partial data after a failed request.
- Check ownership, pilot denial, comparison boundaries, sparse data, ranking, CSV contents, keyboard navigation and mobile layout.

### Phase 4.13 portfolio exposure and correlation acceptance criteria

- In the ordinary local Watchlist comparison, calculate Pearson correlation of changes in the selected YES or NO ask between shared observation times in the current chart window. Reject intervals across missing asks or sampler restarts. Show the number of valid pairs and require five paired changes with variation on both sides. Describe the relationship as historical only.
- In Portfolio, combine available and sell-reserved holdings by market. Offset YES and NO shares only within a market. Show matched pairs, directional shares, category and market concentration and pending orders separately. Flag a market or category accounting for at least half the directional shares. Explain denominators and never interpret these counts as loss probabilities.
- Simulate YES, NO or VOID independently for holdings with published terms and no final decision. Show gross virtual payouts, an independent low/high range, reset and per-market contributions. Assume no future fills. Exclude missing terms and final decisions explicitly. Never assume a cost allocation for minted pairs. Include a separate editable fictional example.
- Use exact integer arithmetic for share quantities and payouts. Hide personal analysis on a failed portfolio refresh, keep scenarios in memory, and provide no execution or persistence path. Preserve balance privacy, role boundaries, keyboard access and narrow-screen reflow.
- Verify correlation boundaries and gaps, paired shares, concentration thresholds, reservations, published terms, scenarios, refresh failures and unchanged account state.

### Phase 4.14 diversification and saved scenario acceptance criteria

- Show the number of markets and categories with directional shares and the equivalent number of equally weighted exposures (total squared divided by the sum of squared counts). Offset pairs within each market. Show a distinct empty state when fully paired. Exclude unfilled buys and count sell-reserved holdings once.
- Ordinary eligible local traders can save independent warning thresholds for any market or category as a percentage of directional shares (1–100), and the total directional share count (1–1,000,000,000). Zero disables a threshold. Compare exact counts inclusively. Keep the Phase 4.13 concentration marker separate.
- Recompute active alerts from fresh portfolio data, explain each trigger in Portfolio and link to it from other exchange views. Clear resolved warnings automatically and suppress stale analysis. No trading blocks, delivery jobs or changes to alert subscriptions.
- Explicitly save up to ten uniquely named scenarios privately across sign-ins. Store outcomes for the full set of current eligible holdings. Recalculate payouts from current quantities on load. Disable incompatible scenarios after holdings change and allow confirmed deletion even when no holdings remain. Never save example inputs or silently overwrite a name.
- Verify role and owner isolation, CSRF, invalid and duplicate requests, exact thresholds, changes to the eligible set, stale reads, mobile access and unchanged order and ledger state.

### Phase 4.15 stress tests and risk history acceptance criteria

- Ordinary eligible local traders can compare the current simulation, compatible named scenarios and five independent stress cases. Apply lowest or highest gross payouts or uniform YES, NO or VOID to the whole eligible portfolio or a single category. Outside that category retain the draft outcomes. Show both totals, signed difference and per-market contributions. Changing comparison controls cannot alter saved choices, orders or balances.
- Reconstruct up to 30 Lagos calendar days of directional holdings from the trader's filled orders and redeemed shares. Offer 7 and 30 day views with daily share totals, largest market and category weights, peak exposure and change. Start at the first fill, label today partial and avoid recording synthetic changes for pair creation, merges or reservations.
- Generate a downloadable CSV on request from a fresh, consistent account-scoped snapshot. Include directional holdings, current limits, active alerts, daily metrics, eligible stress results and saved scenario comparisons. Distinguish excluded markets and incompatible scenarios. Omit user identifiers and credentials. Escape spreadsheet formulas and refuse partial exports on error.
- Test access boundaries, day cutoffs, offsetting and redeemed positions, exact payout arithmetic, category scope, stale scenarios, CSV contents, keyboard controls, mobile reflow and unchanged trading state.

### Phase 4.16 exposure change attribution acceptance criteria

- In Historical risk trends let an eligible trader compare two ordered dates within the selected 7 or 30 Lagos days. Default to first and last. Mark the latest day partial and explain when fewer than two days exist.
- Show directional share totals, increases, decreases and net change. Group by market or category. Include new and closed exposures, direction reversals and unchanged quantities. The sum of signed changes in either view must equal the portfolio change. Use exact integer arithmetic.
- Download both breakdowns from the displayed snapshot as a spreadsheet-safe private CSV. Include dates, units and partial status. Keep current account restrictions, suppress stale analysis after errors and leave trading state untouched.
- Verify carry-forward, settlement, grouping, direction changes, date selection, exports, access and narrow-screen keyboard use.

### Phase 4.17 pre-trade risk preview acceptance criteria

- During ordinary local order review compare current directional shares, selected market and category exposure, paired shares and effective market and category counts with a hypothetical full fill. When visible depth suggests a partial fill, also show that separate projection. Never imply execution or assume other pending orders fill.
- Project buys and sells of either outcome with exact integer share arithmetic. Count existing reservations once, sell only available shares and allow pairing, unpairing and directional reversals. With no fill the exposure is unchanged.
- Reuse inclusive personal thresholds for the whole projected portfolio, distinguishing new, continuing and cleared warnings even when another market's weight changes. Indicate missing or disabled limits. Warnings are advisory and make no requests, persist no changes and confer no trading permission.
- Hide projections during stale or invalid reviews and for pilot accounts. Verify edit and refresh behaviour, mobile reflow, keyboard review, partial fills, limit transitions and unchanged order submission controls.

### Phase 4.18 exposure breach history acceptance criteria

- Check enabled personal limits on save and every four seconds for eligible ordinary traders. Measure actual unpaired shares including reserved sells. Use inclusive exact thresholds and separate market, category and total episodes. Simulations, previews and resting orders cannot generate breaches.
- Keep one durable open episode per trader and scope, with the observed amount, denominator, threshold and detection time. Repeat checks and identical saves must not duplicate alerts. Record below-threshold recovery once, preserve old episodes on recurrence and end changed or disabled limits without announcing recovery.
- Show private in-app alerts and history in Updates and Portfolio, including active episodes, unread recoveries and the latest 50 closed episodes. Allow independent, idempotent acknowledgement of active breaches and recoveries. Keep active exposure warnings visible after acknowledgement. Hide data on lost access or failed reads.
- Test actual fills, equality, duplicate checks, acknowledgement races, reactivation, recovery, disabled limits, isolation, CSRF, reload and narrow screens. Keep trading and external delivery unchanged.

### Phase 4.19 risk alert analytics acceptance criteria

- In Portfolio and Updates, eligible traders can request a private 7 or 30 Lagos calendar day snapshot. Count all episodes first detected in the window, including records beyond the history display limit. Show the observation time and mark today partial.
- Show daily detection frequency, active and recovered counts, closures due to changed or disabled limits, and average and longest observed recovery times. Include only actual recoveries in durations. Rank repeat breaches by scope and subject, keeping similarly named markets separate.
- Export the same snapshot as a spreadsheet-safe CSV with period, summary, daily counts and per-subject metrics. Hide results on failure and provide retry. Verify date boundaries, ownership, repeated breaches, no recoveries, empty results, mobile access and downloads.

### Phase 4.20 individual exposure limits acceptance criteria

- Eligible ordinary traders can create, edit and remove private overrides for individual published non-pilot markets and supported categories. Use whole percentages of portfolio directional shares, inclusive 1–100, zero to disable that subject and blank to follow the corresponding portfolio default. Keep the existing total share threshold.
- Support separate in-app breach and recovery notification switches per individual rule and per default scope. With no rule inherit both default scope preferences, initially on. Individual rules can follow the default threshold while choosing their own switches. Apply preferences at detection or recovery, preserving previous notices, history, analysis and advisory warnings.
- Use the same effective thresholds for monitored holdings, portfolio warnings, pre-trade projections and private risk reports. Recheck changes under the trader's settings lock. Changing only notification preferences cannot reopen a breach. Removing an override restores the default immediately.
- Verify validation, privacy, CSRF, pilot exclusions, duplicate saves, muted events, reversion, zero defaults, order previews, export and keyboard-accessible narrow-screen editing. Keep trading and external delivery unchanged.

### Phase 4.21 risk profiles and bulk limit acceptance criteria

- Eligible ordinary traders can name and privately save up to ten snapshots of current defaults, individual rules and notification preferences. Preview a saved profile, restore it explicitly or delete it without changing live settings.
- Offer three illustrative concentration templates. Keep total shares, explicit overrides and notification preferences unchanged when applying a template. Suggest optional thresholds based on the trader's current largest directional weights and total. Explain rounding, caps and empty portfolios.
- Select multiple published markets and categories to set a common threshold or return to default thresholds, preserving notification choices. Show the affected rules, defaults and projected warnings before confirmation. Cancelling a preview has no effect.
- Reject stale previews, duplicate or invalid rules, inaccessible markets and cross-account operations. Apply one atomic update with a single monitor evaluation. Verify rollback, access, persistence, exact arithmetic, mobile keyboard use and unchanged trading state.

### Phase 4.22 historical risk profile comparison acceptance criteria

- Let eligible ordinary traders compare two saved profiles, current limits or example templates against the same private 7 or 30 Lagos calendar days of directional holdings. Read all settings and holdings together, label the snapshot and partial day, and support no saved profiles or no history.
- Apply inclusive market, category and total thresholds, inherited and disabled rules with exact share arithmetic. Compare days meeting any limit, distinct limits, individual limit counts by day and later crossings. A limit met on the first observation is already active. Count a later crossing only after a below-limit observation.
- Identify affected limits, shares and thresholds on each date. Provide a spreadsheet-safe CSV with the selected settings, daily counts and limit details. Keep the comparison read-only. Notification preferences do not alter threshold evaluation.
- Check privacy and pilot restrictions, recurrence, zero exposure, large counts, window boundaries, refresh failures, mobile keyboard access, unchanged account state and exported values.

### Phase 4.23 risk version history acceptance criteria

- Track live default, individual threshold, notification and bulk changes alongside named profile creation, update, deletion and restoration. Record actor-private before and after snapshots in the same transaction, once per effective change. Failed and unchanged writes leave no entry.
- Let eligible traders update a saved profile from their current limits after review. Present paginated newest-first history with time, action, target, version number, changed defaults and per-rule differences. Retain prior settings from the first edit after migration. Do not invent earlier dates.
- Preview either available side of a change before explicitly confirming a rollback. Restore a saved profile independently of live settings, including a deleted profile if quota and name allow. Live rollback revalidates all rules and evaluates exposure once. Reject stale, foreign and invalid requests. Record the source version and preserve all later history.
- Verify isolation, CSRF, duplicate requests, rollback atomicity, stale previews, profile recovery, paging, mobile keyboard use and unchanged trading state.

### Phase 4.24 risk history search and comparison acceptance criteria

- Search the trader's entire private history by exact version number, profile name or rule label in either snapshot. Accept literal case-insensitive text and optional live/profile, action and inclusive Lagos date filters. Filter before paging and reset pagination on a new search.
- Keep two distinct version selections across filters and pages. Compare resulting settings, explicitly using the last saved state for deletion entries. Show target, version, date, changed defaults and added, removed or modified rules including notification settings. Explain identical results. Support reversing or clearing the selection.
- Download the displayed differences as a spreadsheet-safe private CSV with the same version order and snapshot labels. Hide results on access or query failure. Searching, comparing and downloading must not change settings, history or alerts.
- Verify owner isolation, pilot and staff restrictions, CSRF, validation, literal search, date boundaries, pagination, accessible mobile interaction, deletion snapshots and CSV escaping.

### Phase 4.25 historical version replay acceptance criteria

- From a selected version pair, replay both sets of thresholds over the same 7 or 30 Lagos calendar days of private holdings. Use the resulting settings or the last settings before deletion. Preserve A/B order and identify each version, target and snapshot.
- Show days at a limit, crossings, limits met only by A or B on each day and shared limits. Let the trader inspect daily details and export the comparison with exact share counts, version labels and the partial-day marker.
- Clearly label the exercise as hypothetical, including days before the settings existed. Do not change settings, recorded breaches or notifications. Hide exports on unavailable or empty holdings.
- Verify swaps, deletion snapshots, identical results, refresh failures, keyboard access, narrow layouts, CSV escaping and no writes.

### Phase 4.26 private risk version organisation acceptance criteria

- Bookmark or unbookmark any owned version independently of its note and tags. Edit or clear a private plain-text note (1,000 characters) and up to eight comma-separated tags (32 characters each). Trim, lowercase and deduplicate tags.
- Combine bookmark status, note presence, exact any/all tag matching and literal text search across notes, tags and existing history fields with action, target and Lagos date filters before pagination. Clear filters without losing comparison picks.
- Persist annotations separately from the immutable timeline. Reject stale edits, invalid input, missing CSRF and foreign access. Never include notes or tags in CSV exports, alerts or rollback payloads. Editing annotations must not change settings or the history head.
- Verify persistence, clearing, concurrent edits, owner isolation, combined filters beyond page one, keyboard use, narrow screens and existing comparison and restore behaviour.

### Phase 4.27 risk history library and report acceptance criteria

- Save named private searches without a page cursor. Reapply against current data, combine with one collection and remove saved searches. Support up to 20 filters and 20 collections per trader with distinct names within each type.
- Create named private collections. Add or remove selected versions across pages, filter history by collection and show membership counts. Confirm deletion and preserve versions and annotations. Require removal of dependent saved searches first.
- Select up to 50 distinct versions across pages. Add or remove normalised tags atomically. Preserve bookmarks and notes. Reject stale revisions, foreign selections and tag overflow without partial changes.
- Download the applied search across pages as a spreadsheet-safe CSV with version, UTC time, target, action, rollback source and setting changes. Exclude notes, tags, search text, collection names and trader IDs. Refuse empty or oversized reports with guidance to refine searches above 1,000 versions.
- Verify access control, persistence, duplicate handling, membership isolation, stale batches, filtered reports, keyboard and mobile layouts. Changes must not append versions or alter trading, alerts or settings.

### Phase 4.28 filtered risk history analytics acceptance criteria

- On demand, analyse all versions matching the applied history search, including collection and annotation filters, independently of page and bulk selection. Respect the existing 1,000-version limit and show empty, loading, error and retry states.
- Show counts for live and saved changes, active Lagos days and rollbacks. Show daily activity with a selectable day and drill down to versions, action, target and rollback source. Include active dates only.
- Rank threshold edits by stable default or rule key, at most once per version. Exclude profile creation, deletion, missing snapshots, label changes and notification-only changes from threshold rankings. Include changes to zero and returns to inherited thresholds.
- Use a read-only snapshot. Hide stale results on filter change or failed refresh. Verify cross-page counts, Lagos midnight, ranking, rollback attribution, privacy, keyboard access and mobile layout.

### Phase 4.29 risk library management acceptance criteria

- Rename an owned saved filter or collection without changing its ID, criteria, members or references. Reject stale names, blank names and case-insensitive conflicts within each type.
- Duplicate under a distinct name within the existing limits. Copy filter criteria including collection links. Copy collection membership at save time into an independent collection. Do not copy annotations or settings.
- Preview saved filter matches and collection members before applying or editing. Page through newest-first version numbers, actions, timestamps and targets. Identify already selected versions. Handle empty results and failures without leaking notes, tags or stale rows.
- Verify ownership, CSRF, atomic duplication, name conflicts, independent membership, paging, keyboard and narrow layouts. Preserve the applied search, comparison picks, settings and version history.

### Phase 4.30 bulk change review and undo acceptance criteria

- Preview adding or removing tags or collection membership for up to 50 owned versions. Show the target and operation, individual before and after values, unchanged rows and tag overflows. Preview and cancellation leave library data unchanged.
- Require explicit confirmation. Recompute the preview server-side and reject stale or altered plans, duplicate selections, foreign IDs and over-limit batches atomically. Skip unchanged rows and preserve annotations unrelated to the requested edit.
- Keep one private undo for the latest effective bulk action across reloads. Show the reverse differences and require confirmation. Restore only rows actually changed, preserving tag order, bookmarks, notes and other memberships. Reject stale or repeated undo. Deleting the target collection invalidates its undo.
- Verify access checks, CSRF, all-or-nothing writes, preview cancellation, mixed membership, stale edits, replay protection, keyboard navigation and mobile layout. Do not change risk settings, alerts, trading state or the version timeline.

### Phase 4.31 private bulk activity acceptance criteria

- Record effective tag and collection changes and completed undo operations atomically from migration V39 onward. Include the operation, recording time, affected version numbers and original activity number for undo when available. Exclude previews, cancelled, unchanged and failed operations.
- Show private newest-first activity in pages of ten with filters for original operation, application or undo and affected version. Identify renamed or deleted collections using the current name when available. Keep the one-step undo policy.
- Export all matching activity up to 1,000 events from one read snapshot. Exclude trader IDs, private notes, tags and collection names. Handle empty, oversized and failed requests without stale results.
- Check isolation, replay rejection, mixed batches, pagination, filters, CSV contents, keyboard interaction and mobile layouts. Never backfill or rewrite older settings.

### Phase 4.32 collection comparison acceptance criteria

- Choose two distinct owned collections independently of the applied history filters and bulk selection. Read both memberships in one private snapshot. Support empty, identical, disjoint and overlapping collections.
- Show collection totals, shared versions, A only and B only. Inspect all, shared, unique to either side or all differences, newest first with pagination. Swap A and B without losing the snapshot. Show version numbers, recording dates, actions and targets.
- Download the complete comparison or just the differences as a spreadsheet-safe CSV with totals and membership per version. Exclude notes, tags and account identifiers. Omit collection names by default and allow explicit inclusion. Use a 1,000 distinct version limit and never present a partial comparison as complete.
- Verify ownership, stale responses, failure recovery, keyboard and mobile use, report direction and privacy. Comparison, swapping and export must leave settings, selections, membership and undo unchanged.

### Phase 4.33 collection merge and synchronisation acceptance criteria

- From Compare collections, preview a one-time merge from A into B (union) or synchronise B to match A exactly. Swapping reverses direction. Always preserve A, both collections, saved links and underlying risk versions. Use all members across pages, up to 1,000 distinct versions.
- Show source and destination names, totals, individual additions and removals and the number retained. Require explicit confirmation and separate acknowledgement for removals, including an empty source. Cancel and identical results leave activity and undo unchanged.
- Reject stale, altered, repeated, foreign and same-collection plans. Recheck names, membership and undo generation under the library lock. Apply and record only actual changes atomically. Let the trader review and undo the latest effective operation, including mixed additions and removals.
- Verify direction, no-ops, stale previews, membership restoration, privacy, activity filtering, CSRF, keyboard use and mobile layouts. Keep ordinary bulk selection capped at 50 versions.

### Phase 4.34 collection activity analytics acceptance criteria

- Show a trader's selected collection over 7 or 30 Lagos calendar days, starting no earlier than tracking or creation. Present opening and current membership, additions, removals, net change and operations. Include quiet days, a partial latest day and an inspectable daily trend.
- Record membership additions and removals for completed edits, merges, syncs and undo in the same transaction as the change. Count actual direction on undo. Exclude tags, previews, failures and unchanged rows. Treat existing or copied members as opening membership. Do not infer directions from older activity.
- Use one owner-scoped read snapshot for the chart and daily CSV. Omit names, IDs, tags and notes from the export. Hide stale results on selection, refresh or access failure. Never change library data or undo.
- Verify isolation, mixed sync, undo, duplicates, date boundaries, empty collections, CSV, keyboard and mobile use.

### Phase 4.35 saved comparisons and collection alerts acceptance criteria

- Save up to 20 ordered collection pairs per trader. Reopen a live comparison in one action with the saved orientation, follow renames, remove shortcuts independently, and retire them when either collection is deleted.
- Show additions and removals per side since the saved snapshot or explicit review, including undo and mixed sync even if the size stays constant. Opening a shortcut does not clear changes. A stale review must leave newer activity visible.
- Offer private in-app alerts for each collection independently of shortcuts. Default to off. Selecting additions, removals or both starts a fresh alert window. Show grouped outstanding changes in Updates and Risk version history. Read only through the displayed event on acknowledgement.
- Enforce ownership, CSRF and library locking. Preserve undo, search, comparison limits and export privacy. Verify cross-owner rejection, duplicate saves, stale actions, deletion, keyboard access and mobile layout.

### Phase 4.36 collection alert history and digests acceptance criteria

- Keep a private history of matching membership alerts, including reversals. Preserve the directions enabled at the time, follow renames and remove history with the collection. Carry pending alerts into V43. Exclude tags, disabled events and unverified older activity.
- Filter newest-first pages by collection, direction, unread or cleared status, edit or undo and inclusive Lagos dates. Reject invalid ranges and foreign collections. Reading leaves alerts, shortcuts and undo intact.
- Snooze a collection for one hour, one day or one week. Hide grouped alerts and digests until expiry or early resume. Keep collecting matching events, preserve outstanding counts and allow history inspection.
- Offer opt-in daily or weekly in-app digests per collection in Updates and Risk version history. Summarise today or this week from Monday in Lagos time, including cleared alerts. Refresh automatically. Verify boundaries, ownership, persistence, filters, acknowledgement, keyboard use and reflow.

### Phase 4.37 filtered collection alert reports acceptance criteria

- Apply all six alert history filters to totals across all pages. Show matching alerts, unread and cleared counts, edits and undo, additions and removals, and active Lagos days. Count a mixed change once and include both notified directions.
- Offer individual alert and daily totals CSVs for a fresh matching snapshot. Use Lagos time, omit identifiers, collection names and private metadata. Reject more than 1,000 matching alerts without truncation and keep summary and paging available.
- Never acknowledge or change settings during reporting. Cancel outdated downloads, handle empty results and access failures, and verify owner isolation, date boundaries, pagination, report limits, keyboard use and mobile layout.
