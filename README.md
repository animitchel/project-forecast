# Project Forecast

Project Forecast is the internal MVP name. The team will choose the public brand together.

**Status as of 12 December 2026.** The local virtual-credit exchange includes resolution, settlement and a default-disabled synthetic pilot rehearsal. The [A03 review](docs/A03_ASSURANCE_REVIEW.md) supports continued internal testing. External recruitment remains on hold. Licences, provider contracts and production deployment are pending.

The agreed direction is a centralized naira-first peer-to-peer prediction market: Nigeria first, Ghana second, with politics, sports, entertainment and economic events supported by one binary trading model. Initial development uses virtual credits only. Real-money operation requires all applicable licences and approvals before activation.

For automated database tests run `python3 local/test_db.py run` from the root. See [full verification](docs/CI.md#local-reproduction) and [disposable database cleanup](docs/LOCAL_DATABASE_SECURITY.md#disposable-database-tests). The development commands below preserve data.

## Select the project runtimes

Use JDK **25.0.5.1** (CI uses Temurin 25.0.5.1+2), Maven 3.6.3 or newer and Docker Compose. The frontend uses Node.js **24.24.0**. Set `JAVA_HOME` to the selected JDK and put `$JAVA_HOME/bin` first on `PATH` in each terminal. Version managers can read [.java-version](.java-version) and [.nvmrc](.nvmrc). With nvm, run `nvm install` from the repository root.

Run `./local/check-runtimes.sh` at the root to check Java, Maven's JVM and Node. For the Java-only prototype use `./local/check-runtimes.sh mvn`. If Maven reports a different version, check its launcher and `JAVA_HOME`. See [runtime maintenance](docs/CI.md#runtime-maintenance).

## Run the local prototype

From the repository root:

```sh
./local/with-db.sh up
./local/with-db.sh verify
./local/with-db.sh migrate
./local/with-db.sh demo
```

The demo runs in the terminal using fictional fixtures. On a fresh database, it prints 960 available credits for Alice, 940 for Bob, zero reserves and 100 credits held as collateral. Re-running the demo reuses the same request keys. Use `./local/with-db.sh close-expired` to close markets past their UTC cutoff.

Run `migrate` after building a new version and before starting the app. It runs Flyway in a separate JVM. The wrapper accepts only the documented operations and no longer forwards arbitrary commands.

The database listens on host loopback only and uses SCRAM passwords. The wrapper generates three independent credentials in the ignored, owner-only `.forecast-local/database.env` file (requires OpenSSL); reuse this file for the lifetime of the volume. Flyway uses the schema-owning migration role and application SQL uses a separate restricted runtime role. Set `FORECAST_DB_PORT` for Compose and Java if port 55432 is taken. Tests create and clean up isolated schemas. Use `./local/with-db.sh stop` to stop and preserve data. See [local database security and legacy-volume transition](docs/LOCAL_DATABASE_SECURITY.md).

## Run the local browser exchange

Select the project runtimes in both terminals. From the repository root:

```sh
./local/with-db.sh up
./local/with-db.sh verify
./local/with-db.sh migrate
./local/with-db.sh web
```

In a second terminal:

```sh
cd web
npm ci
npm run dev
```

Open [the local exchange](http://127.0.0.1:5173/). Local setup generates separate passwords for `alice` and `bob` in the private, ignored `.forecast-local/secure-accounts.properties` file. Use separate browser profiles for the two traders. The server and browser tooling bind to loopback. Use `FORECAST_API_PORT` in both terminals if port 8080 is occupied. A fresh database or schema gives both traders 1,000 virtual credits.

Open **Nigeria → Performance** to track practice picks and streaks or join the [local leaderboards](docs/INTERNAL_PRODUCT.md#phase-3-performance-acceptance-criteria). The [achievement collection](docs/INTERNAL_PRODUCT.md#phase-32-achievement-acceptance-criteria) awards private badges and titles. Accuracy needs reviewed results. Portfolio reports realised virtual credits separately.

In Nigeria, open **Profiles** to list or hide a profile. Select **Share card** on a saved pick for a local PNG, or **Discuss** to submit a comment. The market reviewer handles [discussion review](docs/INTERNAL_PRODUCT.md#practice-discussion-review).

Open **Nigeria → News** for curated reports and related questions. In a local exchange market, expand **Historical trends and depth** for 7 or 30 days of [trading analytics](docs/INTERNAL_PRODUCT.md#market-intelligence-operations).

Open **Nigeria → Daily brief** for [personalised highlights](docs/INTERNAL_PRODUCT.md#daily-brief-and-market-sentiment). In the exchange, market detail links to related open markets. Expand **Historical trends and depth** to see buyer- and seller-initiated share volume.

Open **Watchlist** for [your market dashboard](docs/INTERNAL_PRODUCT.md#phase-410-personalised-dashboard-acceptance-criteria). Select a custom list to see its leading ask changes, observed trading volume and upcoming cutoffs in Lagos time. Session trends start fresh on reload.

Use [Saved price history](docs/INTERNAL_PRODUCT.md#phase-411-watchlist-history-acceptance-criteria) to inspect sampled asks or compare two saved markets over the same period. Tap a point or use the observation slider with the arrow keys. History starts at the first open sample and keeps up to 120 observations per bookmark across sign-ins. Unwatching deletes them. Expand [Market analytics](docs/INTERNAL_PRODUCT.md#phase-412-analytics-and-watchlist-report-acceptance-criteria) for price ranges, medians, net movements and observed shares. Choose a fixed chart period to compare the preceding window. **More markets for you** suggests open markets based on your watchlist and chosen topics. **Download watchlist report** exports both outcomes for the filtered list as CSV. Downloaded files remain on your device after unwatching.

Compare two saved markets to see [ask correlation](docs/INTERNAL_PRODUCT.md#phase-413-portfolio-exposure-and-correlation-acceptance-criteria) when at least five changes align and vary. Under **Portfolio → Exposure**, review directional holdings, category concentration and reserved shares. Try independent settlement outcomes for eligible positions or adjust the separate fictional example. Simulations use virtual credits and never submit orders.

Choose **Review order** to see [portfolio impact](docs/INTERNAL_PRODUCT.md#phase-417-pre-trade-risk-preview-acceptance-criteria) before placing a limit order. Compare the current portfolio with a full fill and, when estimated, a partial fill. Personal exposure warnings are advisory.

In **Portfolio → Exposure**, choose [Individual limits and notifications](docs/INTERNAL_PRODUCT.md#phase-420-individual-exposure-limits-acceptance-criteria) to set a market or category percentage. Blank follows the default and zero turns off that specific limit. Choose breach and recovery notifications independently. Removing a rule restores both defaults. Muting future in-app notifications preserves history and advisory warnings.

Use [Risk profiles and bulk limits](docs/INTERNAL_PRODUCT.md#phase-421-risk-profiles-and-bulk-limit-acceptance-criteria) to save current settings, restore a snapshot or change several thresholds together. Templates change the default market and category percentages. Suggestions use current directional holdings and your chosen margin. Review the projected warnings and confirm to apply changes.

In **Portfolio → Exposure**, open [Risk version history](docs/INTERNAL_PRODUCT.md#phase-423-risk-version-history-acceptance-criteria) to inspect changes to live limits and saved profiles. Review the previous or resulting settings and confirm to restore them as a new version. Updating or restoring a saved profile leaves live limits unchanged. Deleted profiles remain in private history. Tracking begins with the first edit after migration V34.

Open **Collection alert history** to see [filtered totals and CSV reports](docs/INTERNAL_PRODUCT.md#phase-437-filtered-collection-alert-reports-acceptance-criteria) across every page. Download individual alerts or daily totals for up to 1,000 matches. Both reports use Lagos time and exclude names and identifiers.

In **Updates** or **Risk version history**, open **Collection alerts** to [filter alert history](docs/INTERNAL_PRODUCT.md#phase-436-collection-alert-history-and-digests-acceptance-criteria), snooze a collection or choose a daily or weekly in-app digest. Digests show the current Lagos day or week, including cleared alerts. Snooze keeps recording changes and pauses reminders until you resume or the timer expires.

In **Risk version history → Compare collections**, [save a comparison](docs/INTERNAL_PRODUCT.md#phase-435-saved-comparisons-and-collection-alerts-acceptance-criteria) to reopen the same A/B order. Each shortcut shows additions (+) and removals (−) since your last review. **Mark snapshot reviewed** clears changes through that snapshot. In **Collection alerts**, choose which edits to follow per collection. Acknowledge them here or in **Updates** without clearing shortcut indicators.

In **Risk version history**, open [Collection activity analytics](docs/INTERNAL_PRODUCT.md#phase-434-collection-activity-analytics-acceptance-criteria) to inspect daily membership changes over 7 or 30 Lagos calendar days. The CSV includes daily totals and omits collection names and version details.

In **Risk version history**, open [Compare collections](docs/INTERNAL_PRODUCT.md#phase-432-collection-comparison-acceptance-criteria) to see shared and unique versions across two collections (up to 1,000 distinct versions). Swap sides, inspect membership differences or download the complete comparison or differences only. Collection names are optional in these CSV reports. [Preview a merge or one-time sync](docs/INTERNAL_PRODUCT.md#phase-433-collection-merge-and-synchronisation-acceptance-criteria) before updating B from A. Merge keeps existing members of B. Sync removes those missing from A and requires acknowledgement for removals. Undo the latest update from the comparison or the library.

In **Risk version history**, open [Bulk activity history](docs/INTERNAL_PRODUCT.md#phase-431-private-bulk-activity-acceptance-criteria) to review completed tag and membership changes since V39. Filter by operation, applied or undone action and affected version. Download up to 1,000 matching events without names, tag values or notes.

In **Risk version history**, open [Risk history analytics](docs/INTERNAL_PRODUCT.md#phase-428-filtered-risk-history-analytics-acceptance-criteria) to inspect daily activity, the ten most edited limits and rollback sources across the applied search. Select a Lagos date for individual versions. Refresh to include later changes.

In **Risk version history**, open [Saved filters and collections](docs/INTERNAL_PRODUCT.md#phase-427-risk-history-library-and-report-acceptance-criteria) to save an applied search or organise selected versions. Select across pages to [preview bulk tag or membership changes](docs/INTERNAL_PRODUCT.md#phase-430-bulk-change-review-and-undo-acceptance-criteria). Confirm the per-version differences or cancel. **Undo last bulk change** survives reloads until another bulk change, a manual edit to an affected tag annotation or deletion of the affected collection. Choose a filter or collection to [preview, rename or duplicate it](docs/INTERNAL_PRODUCT.md#phase-429-risk-library-management-acceptance-criteria). A copied filter keeps its collection link. A copied collection has independent membership. **Download risk history CSV** exports the full applied search (up to 1,000 versions), regardless of selection.

In **Risk version history**, [bookmark versions and add private notes and tags](docs/INTERNAL_PRODUCT.md#phase-426-private-risk-version-organisation-acceptance-criteria). Filter by bookmark status, note presence and any or all listed tags. Notes and tags are excluded from exports.

[Search risk versions](docs/INTERNAL_PRODUCT.md#phase-424-risk-history-search-and-comparison-acceptance-criteria) by version number, profile name or rule label. Filter by target, action or Lagos dates. Select one version as **A** and another as **B** across pages to compare settings and download the differences. A deletion uses the last saved profile settings. Open [Replay versions against past holdings](docs/INTERNAL_PRODUCT.md#phase-425-historical-version-replay-acceptance-criteria) to inspect 7 or 30 days of hypothetical limit crossings and download the impact CSV.

In **Portfolio → Exposure**, open [Compare risk profiles](docs/INTERNAL_PRODUCT.md#phase-422-historical-risk-profile-comparison-acceptance-criteria) to compare saved profiles, templates and current settings on up to 30 Lagos days of holdings. Inspect a day or download the same comparison as a private CSV. Refresh to include later profile changes.

Open **Exposure breach history** in Portfolio or Updates to review [personal exposure alerts](docs/INTERNAL_PRODUCT.md#phase-418-exposure-breach-history-acceptance-criteria). Acknowledge each breach and recovery separately. Checks run about every four seconds while the local service runs. Changing or disabling a limit closes its previous episode without a recovery notification.

Alongside **Exposure breach history**, open [Risk alert analytics](docs/INTERNAL_PRODUCT.md#phase-419-risk-alert-analytics-acceptance-criteria) to compare daily breach counts, identify recurring limits, review observed recovery times and download a private snapshot for 7 or 30 Lagos days.

Under **Portfolio → Exposure**, [diversification analytics](docs/INTERNAL_PRODUCT.md#phase-414-diversification-and-saved-scenario-acceptance-criteria) show how evenly directional shares are distributed. **Custom exposure limits** sets optional in-app warnings. Zero disables a limit. **Saved scenarios** stores named outcomes privately and recalculates payouts using current holdings. Loading requires the same set of eligible markets.

Under **Portfolio → Exposure**, [historical risk trends](docs/INTERNAL_PRODUCT.md#phase-415-stress-tests-and-risk-history-acceptance-criteria) show up to 30 Lagos days. Use [What changed?](docs/INTERNAL_PRODUCT.md#phase-416-exposure-change-attribution-acceptance-criteria) to compare two dates by market or category and download both breakdowns. Select **Stress test and compare scenarios** to compare two outcomes across eligible holdings or one category. **Portfolio risk report** downloads a private CSV including saved scenario names. Keep downloaded files private.

In **Customise dashboard**, preview panel order and visibility, then choose **Save layout**.

Save an exchange market, then open **Lists and alerts for this market** to set price and cutoff alerts. Choose a [price target](docs/INTERNAL_PRODUCT.md#phase-48-price-target-acceptance-criteria) to preview a YES or NO ask crossing, then save. Find crossings under **Updates → Targets**. Select **Off** and save to clear a target. Filter saved markets in **Watchlist** and review live notifications under **Updates → [Notification centre](docs/INTERNAL_PRODUCT.md#custom-watchlists-and-notification-centre)**. Lists, rules and the last 30 watchlist alerts persist across sign-ins for ordinary traders. Expand **Notification preferences** to change account defaults and manage [optional delivery](docs/INTERNAL_PRODUCT.md#notification-delivery). Choose [smart scheduling, quiet hours or a daily digest](docs/INTERNAL_PRODUCT.md#scheduling-and-analytics) in Lagos time. Open **Notification analytics** for private read and delivery counts. Use [Your catch-up](docs/INTERNAL_PRODUCT.md#phase-49-notification-search-and-catch-up-acceptance-criteria) to review active unread alerts across markets. Search the last 30 alerts and combine **Advanced filters** to narrow the results. **Reset filters** restores the full inbox.

In **Updates**, use [priority groups, snooze and delivery monitoring](docs/INTERNAL_PRODUCT.md#alert-priority-snooze-and-delivery-monitor) to review related alerts, pause a market or check email and push attempts. Synthetic email and browser push are disabled by default. Pilot alerts stay in the current tab.

The [editorial inbox](docs/INTERNAL_PRODUCT.md#news-inbox-and-publication) scans local JSON every minute. The MFA market reviewer can schedule updates in **Staff markets → News review**. Follow questions under **Nigeria → News → Manage followed questions** for private in-app alerts.

**News review** also shows automatic question suggestions, breaking labels and editorial analytics. The [NewsAPI connector](docs/INTERNAL_PRODUCT.md#newsapi-operations) is disabled by default. No provider key is needed for the local inbox.

For an internal phone or keyboard review, follow the [device setup and moderated tasks](docs/DEVICE_REVIEW.md). The optional `npm run review:device` command in `web` uses a separate loopback preview and requires the ordinary application with the pilot disabled.

For a two-trader order book exercise, follow the [repeatable liquidity drill](docs/INTERNAL_PRODUCT.md#repeatable-liquidity-drill). The automated version runs only in the isolated browser suite.

For the staff workflow, use `market-author` and `market-reviewer`. In your authenticator app, manually add each account as time-based with its own `.otp` setup key from the same private file (six digits, 30-second period, SHA-1). Use its generated code with the account password at sign-in. Wait for the next code before signing into the same staff account again. The author drafts a market and the reviewer reviews and opens it. Use separate browser profiles to keep the staff sessions independent.

Use `resolver` and `resolution-reviewer` for outcome decisions, with their own generated passwords and authenticator setup keys. To exercise the workflow, create a fictional market with a near-term cutoff, a distinct fallback source, and a later evidence deadline. Open it with the market reviewer, trade with the test accounts, then record and review evidence after cutoff. The real local app enforces the 48-hour challenge window. The automated browser test advances a clock available only on the test classpath.

The account file is created with owner-only permissions. Keep it with its disposable database or schema and keep it out of Git, screenshots and logs. To demo with a fresh schema, give each schema its own ignored credential file using `FORECAST_ACCOUNTS_FILE`.

To inspect ordinary synthetic markets, sign in as `pilot-operator` with the local password and authenticator code. Open **Market liquidity · synthetic fixtures**. Filter by category, sort the cards and expand **Order breakdown** for execution times. Select **Refresh snapshot** after trading. No pilot activation is required. See [how the metrics are calculated](docs/SYSTEM_ARCHITECTURE.md#synthetic-market-liquidity).

For the local synthetic rehearsal only, use `FORECAST_PILOT_REHEARSAL=true ./local/with-db.sh web` for the web launch step after migration. Sign in as `pilot-operator` with its generated password and authenticator key, then start the rehearsal and issue a synthetic invitation. Use a separate browser profile for the trader. The operator screen can inspect timestamped credit integrity and performance checks, pause new trading with a reason, review support cases and issue synthetic recovery codes. To resume after a pause, submit an investigation rationale and sign in separately as `pilot-resume-reviewer` using its generated password and authenticator key. Approval rechecks credit integrity and resumes atomically. Existing paused rehearsals need a recorded incident first. The dashboard never repairs balances or automatically pauses trading; synthetic performance and resumption are not release approval. See the [Stage 4 rehearsal runbook](docs/STAGE_4_PILOT_READINESS.md).

With the database running and the jar built, run the browser checks from `web`:

```sh
npm run browser:install
npm run build
../local/with-db.sh browser
```

The verified browser suite supports Linux x64 and macOS ARM64. It requires curl and unzip. Run `npm run browser:install` again after `npm ci` clears the cache. On Linux, install system libraries with `./node_modules/.bin/playwright install-deps chromium` from `web`. See [browser verification](docs/BROWSER_PROVENANCE.md) for the archive pins and refresh procedure.

The browser suite starts its own servers on ports 8087 and 5187 and creates an isolated PostgreSQL schema. See the [Stage 2 acceptance criteria](docs/STAGE_2_VIRTUAL_EXPERIENCE.md).

Run `FORECAST_RESTORE_DRILL=1 python3 local/test_db.py run` from the repository root to include a backup/restore check of an interrupted VOID payout and a synthetic pilot grant. This optional drill uses the local Compose database tools and restores into a disposable database. See [Stage 3 testing and recovery](docs/STAGE_3_RESOLUTION.md).

GitHub Actions runs the backend, recovery, frontend build and Chromium checks on review branch pushes, pull requests to `main` and `main` updates. See the [CI requirements and local reproduction](docs/CI.md). CI also [checks PostgreSQL image provenance and advisory changes](docs/CI.md#postgresql-image-verification-requirements) on AMD64 and ARM64. CI verifies the synthetic demo only; it does not deploy or grant release approval.

The browser suite includes automated accessibility scans and keyboard/narrow-viewport checks of synthetic journeys. See the [accessibility scope and limitations](docs/ACCESSIBILITY.md); passing automated scans is not full accessibility or release sign-off.

## Investigate synthetic liquidity

After migration, sign in as the MFA pilot operator. Open the liquidity alert centre, choose **Investigate** on an active or historical alert, then acknowledge it, record a finding and complete the review. Use **Open investigation report** to search older cases. Only enter fictional facts. Collection defaults off. For a local simulation, start the ordinary server with `JAVA_TOOL_OPTIONS=-Dforecast.liquidity-alerts.enabled=true ./local/with-db.sh web`. Keep sampling enabled. See [investigation behaviour](docs/SYSTEM_ARCHITECTURE.md#liquidity-investigations) and the [blind rehearsal](docs/LIQUIDITY_BENCHMARKS.md#blind-operator-rehearsal).

The [blind rehearsal guide](docs/BLIND_REHEARSAL.md) covers the 40-book automated regression exercise and a separate, moderator-led operator session. Run the latter only with a private external answer key and an isolated local database.

## Reading order
- [Product requirements](docs/PRODUCT_REQUIREMENTS.md)
- [Business model](docs/BUSINESS_MODEL.md) and [market research](docs/MARKET_RESEARCH.md)
- [Compliance and release gates](docs/REGULATORY_COMPLIANCE.md) and [pilot readiness](docs/STAGE_4_PILOT_READINESS.md)
- [Draft pilot counsel packet](docs/PILOT_COUNSEL_PACKET.md) and [pilot release checklist](docs/PILOT_RELEASE_CHECKLIST.md)
- [Local prototype requirements and decisions](docs/LOCAL_PROTOTYPE.md) and [Nigeria pilot counsel brief](docs/NIGERIA_PILOT_REVIEW.md)
- [Architecture](docs/SYSTEM_ARCHITECTURE.md), [trading](docs/TRADING_ENGINE.md), [settlement](docs/MARKET_RESOLUTION.md), and [Stage 3 acceptance criteria](docs/STAGE_3_RESOLUTION.md)
- [Security](docs/SECURITY_REQUIREMENTS.md), [roadmap](docs/MVP_ROADMAP.md), [decisions](docs/DECISIONS.md)
- [Partial internal assurance evidence](docs/INTERNAL_ASSURANCE.md) and open review follow-ups

## Evidence labels
**Confirmed scope** means requested in this task or supported by the retrieved planning conversation, not externally validated. **Observed** means inspected locally. **Proposed** is an engineering or business recommendation awaiting review. **Hypothesis** requires research. **Verified external fact** requires a primary source, access date, jurisdiction and applicability notes. No current legal or market-size claims are presented as verified external facts in this pack.

See the roadmap for the next milestone and the decisions log for open appointments and launch questions.

Open **Market liquidity → Sampling health** as the MFA pilot operator to check the last observation, capture failures and confirmed rows written. **Refresh snapshot** updates the report. [Sampling diagnostics and local recovery trials](docs/LIQUIDITY_SAMPLING_RELIABILITY.md) use a single attempt by default.
