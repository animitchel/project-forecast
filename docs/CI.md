# Continuous integration (internal demo)

Approved scope: verify the existing internal demo on clean GitHub-hosted Linux runners; do not deploy, publish artifacts, access production systems, or merge anything.

## Requirements and acceptance criteria

- Compare the complete schema 1 Maven inventory digest from hosted clean verification with a reviewed SHA-256 value. Fail on a missing or malformed value, additions, removals, version changes or changed bytes. Keep detailed comparisons private and never update the reference during CI. Leave local inventory generation available for investigation.

- Inventory JARs from an empty, per-build Maven repository after the existing clean verification. Include resolved plugins and their libraries. Reject unreadable archives, links, missing representative application and test inputs, and missing required plugin descriptors. Produce a deterministic versioned inventory and a SHA-256 summary. Keep the detailed inventory private. Test omissions and changed bytes.

- Tie the packaged backend JAR to the checked-out workflow revision after Maven verification. Reject missing, empty, linked or changed files and revision mismatches. Check before and after the migration/demo group and browser suite. Retain only the revision and SHA-256 in job logs. Keep checkout permissions and cleanup unchanged.

- Keep Playwright and its matching headless shell together. Check the resolved shell version, audit the locked packages, verify macOS file watching without granting install scripts, and run the unchanged browser and accessibility checks locally and on hosted Linux.
- Keep official Action commit pins unless a reviewed release improves them. Avoid passing repository files to the Node version parser, key the npm cache from the frontend lockfile, disable the Action's JDK cache and require signature verification for Temurin downloads. Confirm the selected versions, read-only permissions and full regression run.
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

Follow the [runtime setup](../README.md#select-the-project-runtimes). From the root of a fresh local test checkout run the following commands.

```sh
./local/check-runtimes.sh
./local/test-with-db.sh
cd web
npm ci
node --test scripts/browser.test.mjs
npm run browser:install
npm run build
cd ..
FORECAST_RESTORE_DRILL=1 python3 local/test_db.py run --full
```

The [disposable runner](LOCAL_DATABASE_SECURITY.md#disposable-database-tests) selects a project, credentials and port, verifies the backend, migrates twice, runs the demo and tests Chromium. Success removes the environment. Failures are stopped for debugging and collected on the next invocation of run or prune after 24 hours.

Plain build logs show the upstream PostgreSQL index digest. CI also records the running container's derived image identity and platform. Never print the full container configuration. See [database image maintenance](LOCAL_DATABASE_SECURITY.md#refreshing-the-database-image).

CI uses `ci-down` only for the matching disposable GitHub run. Local `stop` preserves data. Only remove volumes for that expressly disposable test project. On Linux CI, Playwright also installs its browser system dependencies. The wrapper creates ignored per-checkout database credentials; set FORECAST_DB_ENV_FILE to a unique absolute owner-only path for each concurrent database project, and use the same path through teardown. No credentials need to be added to the repository. If a run fails, inspect the failing step and reproduce it in a clean test checkout; do not weaken a test or an eligibility gate to obtain a passing result.

## Browser dependency maintenance

Update the exact Playwright test dependency and its lockfile together. Follow the [browser provenance procedure](BROWSER_PROVENANCE.md) for the [matching browser](https://playwright.dev/docs/browsers). Compare both archives and review their digests before changing the pinned versions. The locked CLI installs Linux system dependencies only. Keep the synthetic browser and axe checks enabled. Review desktop release notes separately from the headless binary.

Vite optionally uses `fsevents` on macOS. The frontend [npm install-script policy](https://docs.npmjs.com/cli/v11/commands/npm-install-scripts/) denies its install script. After a refresh, run `npm ci`, `npm install-scripts ls`, `npm audit --package-lock-only` and `npm audit signatures` from `web` with the project toolchain. Review any new script requests before granting permissions. Check that the macOS watcher still receives file events.

## Action maintenance

Use the [Action provenance review](ACTIONS_PROVENANCE.md) for the pinned bundle inventory, separate development and production audit results, and checks required before signing or changing permissions.

The [Java setup step](https://github.com/actions/setup-java/blob/d1374f8ac74474200d16ef8ecee22c7ae7a51880/action.yml) requires signature verification on Temurin downloads. If verification fails, review the release and signing key before changing the workflow. Disable cross-run JDK and Maven caching. Retain the npm cache keyed from `web/package-lock.json`. The hosted runner may still supply preinstalled tools. A cache hit does not establish a new signature verification.

Latest stable releases verified 12 December 2026: [checkout v7.0.1](https://github.com/actions/checkout/releases/tag/v7.0.1), [setup-java v6.3.0](https://github.com/actions/setup-java/releases/tag/v6.3.0), [setup-node v7.2.0](https://github.com/actions/setup-node/releases/tag/v7.2.0). Review new releases and update their immutable commit pins explicitly; do not replace them with moving tags.

## PostgreSQL image verification requirements

12 December 2026. Scan the exact running AMD64 image and a native ARM64 build on each review push, PR and main update. Compare each to its pinned platform base. Require a checksum-pinned scanner, fresh valid advisory data shared across both comparisons, matching architecture, verified base layers and a patch command matching the checked-out Dockerfile. Record commit, recipe and image identities with aggregate counts only. Fail on incomplete evidence, new package/advisory pairs introduced by the patch, priority inventory drift or a priority match with a reported fix. Test negative cases using synthetic data. Keep reports ephemeral, require read-only repository access and preserve the existing application tests and teardown.

### How to review a run

The [main workflow](../.github/workflows/ci.yml) records the AMD64 container's immutable image ID after startup and checks it again before scanning, even after a test failure. The [ARM64 workflow](../.github/workflows/container.yml) runs concurrently on a native hosted runner and can also be dispatched for an ARM-only recheck. It builds without database credentials. It does not run the application suite. Both jobs need network access to pull their pinned base, fetch Grype and refresh its advisory data. The comparison job requires matching database archive checksums. If a database release lands between downloads, rerun the entire candidate.

The [scanner launcher](../local/image-review/scan.sh) checks the Git revision and recipe, verifies the Linux archive before extraction and uses a private temporary directory with no cross-run cache. The SHA-256 pins were checked on 12 December 2026 against the retained [Grype 0.122.1 release checksums](https://github.com/anchore/grype/releases/download/v0.122.1/grype_0.122.1_checksums.txt). Grype updates its [database](https://oss.anchore.com/docs/guides/vulnerability/database/) once per runner. It then scans both local image IDs with automatic updates disabled. No container environment, raw report or package list is uploaded. The database archive identifier comes from Grype's import metadata. It is not an independent signature.

The [verifier](../local/image-review/review.py) recomputes the config digest, checks the platform and Debian major version, requires the reviewed base config and one extra filesystem layer, and compares the build history to the checked-out recipe. These are consistency checks. They do not authenticate the builder, provide a signed attestation or prove a production image matches CI.

### Failure and maintenance

- Missing, invalid, future-dated or older-than-48-hour advisory data, empty scans, exclusions and identity mismatches fail verification. Investigate scanner output in a restricted environment. Never print it to CI logs.
- Compare binary package name and advisory ID within each platform. A pair introduced by the patch fails the run. The priority fingerprint is SHA-256 of sorted unique High and Critical rows, each formed from binary package name, installed version, advisory ID and severity separated by one space. Join rows with LF and no trailing LF. A changed fingerprint, including a reduction, or a reported priority fix requires review. The initial reference comes from both corrected reports in the [residual review](POSTGRES_SUPPLY_CHAIN_REVIEW.md). Known open matches remain open even on success.
- On a change, privately compare fresh reports to the restricted inventory, check Debian applicability, document the disposition and review any baseline update in a separate diff. Do not regenerate pins automatically to turn a failed run green. Lower-severity changes shared by base and child require periodic review.
- For a scanner upgrade, verify both Linux checksums and the report and database schemas. For a [base refresh](LOCAL_DATABASE_SECURITY.md#refreshing-the-database-image), independently check the platform configs against the new index before updating pins. Run `python3 -B -m unittest discover -s local/image-review`, validate both workflows with actionlint and verify the exact candidate on both runners. Maintain read-only permissions and the existing release hold.

## Browser provenance requirements

12 December 2026. Verify the Playwright package chain, manifest revision and Headless Shell version against reviewed inputs. Compare the Linux x64 and macOS ARM64 archives obtained via Playwright and Chrome for Testing before recording SHA-256 pins. Keep that discovery separate from approval. Require a reviewed digest before extraction or execution. Fail on mismatched bytes, unsupported platforms, missing files or version drift. Explicitly launch the verified binary for all browser tests. Preserve credential isolation, the existing six journeys and accessibility checks. Keep downloaded files and individual audit findings out of Git and CI artifacts. Document provenance limitations and the refresh procedure.

## Backend build identity

In the verification job, find the **Record backend JAR identity** step and compare its commit with the checkout in that run. On a pull request this can be the test merge commit. Match the digest only within the same build. The [identity check](../local/check-jar.sh) reads the executable JAR used by the database launcher and Playwright. When renaming it, update both launchers and this check together.

Run `sh local/test-check-jar.sh` from the repository root with Git and `shasum`. It uses disposable fixtures. On a mismatch, discard the run as evidence and investigate before rebuilding.

The checks compare bytes at step boundaries. They do not cover test classes, frontend assets or changes between checks. A runner can influence both the build and the log. This unsigned record provides no independent proof of origin, reproducibility or release approval. See [A03 closure criteria](A03_ASSURANCE_REVIEW.md#open-work-and-closure-criteria).

## Maven JAR inventory

The [verification job](../.github/workflows/ci.yml) starts with an empty Maven repository. After the same clean verification that produces the demo JAR, the [inventory script](../local/maven-review/inventory.py) checks archive integrity and records each downloaded JAR’s repository coordinates, filename, plugin descriptor presence and SHA-256. The job prints counts and a digest of the sorted JSON, then deletes the temporary directory. Maven itself can still log dependency names.

The check requires the expected versions of Clean, Resources, Compiler, Surefire, JAR and Spring Boot plugins, plus representative compile, runtime and test libraries. An extra version of a required plugin also fails. Other libraries and plugin descriptors contribute to the digest. CI compares the digest of the entire inventory with `MAVEN_INVENTORY_SHA256` in the workflow. The reference covers the hosted Linux clean verification profile. Any difference fails the build after Maven runs. Only counts and the observed digest appear in the inventory summary. See [baseline evidence](A03_ASSURANCE_REVIEW.md#maven-inventory-follow-up).

For a private comparison, select the [project runtimes](../README.md#select-the-project-runtimes) and run from the root with Maven repository access.

```sh
python3 -B -m unittest discover -s local/maven-review
(
  set -eu
  umask 077
  work=$(mktemp -d)
  trap 'rm -rf "$work"' EXIT
  MAVEN_OPTS="-Dmaven.repo.local=$work/repository" python3 local/test_db.py run
  python3 -B local/maven-review/inventory.py "$work/repository" "$work/inventory.json" --inventory-only
  # Review or retain inventory.json in restricted storage before leaving this subshell.
)
```

For drift, reproduce the reference and proposed revisions separately with matching Maven and Java versions, platforms and profiles. Compare the private JSON rows by coordinate and filename, then check descriptor flags and SHA-256 values. To verify a reproduction, replace `--inventory-only` with `--expect-sha256` followed by the reference digest. A digest alone cannot identify the changed dependency.

Leave unexplained changes blocked. For an intentional change, document the cause, evidence and reviewer in the restricted register. Review the workflow digest change explicitly and confirm a second isolated build agrees. Never derive the expected value from the current job. This reference is part of the reviewed branch and can change in a PR. For intentional plugin updates, review the effective POM and resolved plugin versions, update the expected set and fixtures together and repeat clean verification.

The inventory includes downloaded support libraries without assigning them to a particular plugin. It excludes Maven core, POMs, JDK libraries and embedded components. A descriptor indicates a packaged plugin and cannot establish execution. These post-build checks do not authenticate publishers or prevent build-time execution. Advisory matching and independent review remain separate [A03 work](A03_ASSURANCE_REVIEW.md#open-work-and-closure-criteria).

## Liquidity benchmark selection

Backend verification runs the [standard scenarios](LIQUIDITY_BENCHMARKS.md). A manual CI dispatch or a push to `aniM/**` with `[benchmark]` in the tip commit message also runs the extended scenarios. Only the selected mode enters the test environment. Pull requests and pushes to main retain standard coverage.

A push to `aniM/**` with `[execution]` in its tip message selects the [single-market execution benchmark](LIQUIDITY_BENCHMARKS.md#execution-replay-and-alert-preparation-13-december-2026) alongside standard tests. Use one marker per push. The existing extended benchmark takes precedence if both markers appear.

## Two-trader browser verification

Both PR #65 checks reached discovery and timed out before measuring cancellation. The logs did not identify the stalled action. Wait for catalogue fonts before measuring responsive geometry. Centre phone trading targets in the usable viewport before ordinary Playwright clicks so the fixed navigation cannot cover them. Keep the 75-second scenario limit and bound individual interactions after sign-in for diagnostics. Require the original partial fill, reserve, cancellation, accessibility and journal assertions to pass on the hosted merge candidate.

## PR #71 regression verification

Keep the full single-worker suite within the eight logins per trader per minute allowed by CredentialLimits, even when all scenarios share a minute. Use one real Alice login for the visual scenarios. Intercept simulated order failures in the browser so no order reaches the server in those scenarios. Keep cookies in memory, isolate browser contexts, and retain the signed-out, no-write, recovery and authenticated checks. Require the complete browser suite to pass without retries or changes to authentication limits.
