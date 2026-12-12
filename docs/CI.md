# Continuous integration (internal demo)

Approved scope: verify the existing internal demo on clean GitHub-hosted Linux runners; do not deploy, publish artifacts, access production systems, or merge anything.

## Requirements and acceptance criteria

- Keep Playwright and its matching headless shell together. Check the resolved shell version, audit the locked packages, verify macOS file watching without granting install scripts, and run the unchanged browser and accessibility checks locally and on hosted Linux.
- Keep official Action commit pins unless a reviewed release improves them. Avoid passing repository files to the Node version parser, use explicit project manifests for the main dependency cache keys, disable the Action's JDK cache and require signature verification for Temurin downloads. Confirm the selected versions, read-only permissions and full regression run.
- Use the reviewed Java patch for both the Java launcher and Maven, and the reviewed Node patch for the frontend. Check the active versions before CI starts PostgreSQL. Reject mismatches locally before a wrapped build or browser test, and reject incompatible Node versions during frontend installation. Database teardown must remain possible without either runtime. Verify mismatch handling and run the full isolated suite on the selected versions.
- Run on pushes to `main` and `aniM/**`, and pull requests targeting `main`. Check the ordinary pull-request merge candidate, not a privileged `pull_request_target` event. Cancel superseded runs of the same ref; keep the branch and PR checks independent.
- Set up Java 25 and Node.js 24, start an isolated disposable PostgreSQL 18 Compose project, wait for its health check, run the existing Maven build and integration suite including the restore drill, then perform a locked frontend dependency install, build and Chromium end-to-end suite. Fail if any check fails. Always attempt to tear down the run's Compose project and volume after database startup was attempted. Use a finite job timeout.
- Use read-only repository permission, no persisted checkout credential, and official setup actions pinned to verified commit SHAs. Cache dependencies only, not generated credentials, compiled output, browser recordings or database data. No repository secrets, deployment credentials, real-money features or external enrollment are introduced. Do not upload test artifacts (which may include synthetic account or one-time code material).
- Show results in the GitHub Actions job and step logs. A successful run is engineering verification, not launch or legal sign-off. Branch protection is a separate repository decision; the workflow must not modify it.
- Validate the workflow structure and run its underlying commands against a fresh disposable local database; confirm the matching GitHub Actions commit/run if accessible. Distinguish provider results from local runs.

## Runtime maintenance

Verified 12 December 2026 against the [Temurin release](https://github.com/adoptium/temurin25-binaries/releases/tag/jdk-25.0.5.1%2B2) and [Node security release](https://nodejs.org/en/blog/vulnerability/december-2026-security-releases). Update the Java release in `.java-version` and the exact build in the workflow together. The pinned [Temurin installer](https://github.com/actions/setup-java/blob/d1374f8ac74474200d16ef8ecee22c7ae7a51880/src/distributions/temurin/installer.ts) represents 25.0.5.1+2 as `25.0.5+1.2`. Local checks compare the Java release, allowing different vendors and builds. The compiler target remains Java 25.

Update the workflow’s literal `node-version`, `.nvmrc`, the frontend engine constraint and its lockfile together. The literal skips the [multi-format version parser](https://github.com/actions/setup-node/blob/8fccf151e3ba8038c300f83b40c8fd1e94f9c5ce/src/main.ts#L111-L144). The following runtime check compares the installed version with `.nvmrc` before database startup. The frontend uses strict engine checking. Node used internally by GitHub Actions is managed separately. After any update, check that mismatched runtimes are rejected, rerun the suite and verify the selected versions in the hosted log.

## Local reproduction

Follow the [runtime setup](../README.md#select-the-project-runtimes). From the root of a fresh local test checkout, choose an unused port and unique Compose project name (do not reuse a project that holds data you want to preserve):

```sh
./local/check-runtimes.sh
./local/test-with-db.sh
export COMPOSE_PROJECT_NAME=forecast-ci-local
export FORECAST_DB_PORT=55433
./local/with-db.sh up
FORECAST_RESTORE_DRILL=1 ./local/with-db.sh verify
./local/with-db.sh migrate
./local/with-db.sh migrate
./local/with-db.sh demo
cd web
npm ci
npx playwright install chromium --only-shell
npm run build
../local/with-db.sh browser
cd ..
./local/with-db.sh stop
```

Plain build logs show the upstream PostgreSQL index digest. CI also records the running container's derived image identity and platform. Never print the full container configuration. See [database image maintenance](LOCAL_DATABASE_SECURITY.md#refreshing-the-database-image).

CI uses `ci-down` only for the matching disposable GitHub run. Local `stop` preserves data. Only remove volumes for that expressly disposable test project. On Linux CI, Playwright also installs its browser system dependencies. The wrapper creates ignored per-checkout database credentials; set FORECAST_DB_ENV_FILE to a unique absolute owner-only path for each concurrent database project, and use the same path through teardown. No credentials need to be added to the repository. If a run fails, inspect the failing step and reproduce it in a clean test checkout; do not weaken a test or an eligibility gate to obtain a passing result.

## Browser dependency maintenance

Update the exact Playwright test dependency and its lockfile together. Use the [matching browser](https://playwright.dev/docs/browsers) installed by the locked CLI with `chromium --only-shell`. Compare the downloaded build with the release manifest, run the browser and confirm its version. Keep the synthetic browser and axe checks enabled. Review desktop release notes separately from the headless binary.

Vite optionally uses `fsevents` on macOS. The frontend [npm install-script policy](https://docs.npmjs.com/cli/v11/commands/npm-install-scripts/) denies its install script. After a refresh, run `npm ci`, `npm install-scripts ls`, `npm audit --package-lock-only` and `npm audit signatures` from `web` with the project toolchain. Review any new script requests before granting permissions. Check that the macOS watcher still receives file events.

## Action maintenance

The [Java setup step](https://github.com/actions/setup-java/blob/d1374f8ac74474200d16ef8ecee22c7ae7a51880/action.yml) requires signature verification on Temurin downloads. If verification fails, review the release and signing key before changing the workflow. Disable cross-run JDK caching while retaining Maven and npm dependency caches keyed from `pom.xml` and `web/package-lock.json`. The hosted runner may still supply preinstalled tools. A cache hit does not establish a new signature verification.

Latest stable releases verified 12 December 2026: [checkout v7.0.1](https://github.com/actions/checkout/releases/tag/v7.0.1), [setup-java v6.3.0](https://github.com/actions/setup-java/releases/tag/v6.3.0), [setup-node v7.2.0](https://github.com/actions/setup-node/releases/tag/v7.2.0). Review new releases and update their immutable commit pins explicitly; do not replace them with moving tags.
