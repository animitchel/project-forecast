# Headless Shell provenance

**12 December 2026 · Internal synthetic tests only · A03 partial.** The npm dependency chain and the browser archive have separate verification steps. No runtime permission or pilot gate changes.

## Reviewed inputs

The [Playwright 1.66.0 manifest](https://github.com/microsoft/playwright/blob/v1.66.0/packages/playwright-core/browsers.json) checked on 12 December specifies Chromium Headless Shell revision 1259, version 160.0.8195.19. The three cached npm tarballs for Playwright Test, Playwright and Playwright Core matched their [lockfile](../web/package-lock.json) SHA-512 values. The core manifest matched the retained release manifest.

The [comparison run](https://github.com/animitchel/project-forecast/actions/runs/49001394778) on 12 December fetched each archive via the Playwright CDN and [Chrome for Testing](https://github.com/GoogleChromeLabs/chrome-for-testing). Each pair matched byte for byte and passed the ZIP integrity and executable name checks. These endpoints can share infrastructure. This comparison establishes a baseline for later changes, without independent proof of publisher identity or a signed build.

| Platform | Reviewed archive SHA-256 |
| --- | --- |
| Linux x64 | `0809928b7d89fff5fbb0f135afd93b950be8d4260631eda83f9ab7bda23e5e2b` |
| macOS ARM64 | `b3d3f679305164de15141ae6d47ee77684aeaf27df18385e0e511601e38ca3da` |

## Managed verification

1. Use the [project runtimes](../README.md#select-the-project-runtimes) and run `npm ci` from `web`. CI checks registry signatures and runs the lockfile audit at a High failure threshold. Audit errors also stop verification. Review individual findings privately. Registry checks do not cover the separate executable.
2. Run `node --test scripts/browser.test.mjs` and `npm run browser:install`. The [launcher](../web/scripts/browser.mjs) checks the installed chain, lock entries and manifest before downloading. Only an archive matching the reviewed platform digest is cached under ignored node_modules. Use the [CI reproduction steps](CI.md#local-reproduction) for the database and web build.
3. Run `../local/with-db.sh browser`. The launcher checks the archive again, writes those verified bytes to a private temporary directory, extracts them, probes the version without database credentials and passes that executable to the [test configuration](../web/playwright.config.ts). It removes its temporary directory on normal completion or a handled error. Standard Playwright browser caches are not used for this executable. Treat the workstation owner, test code, host libraries and runner as trusted.
4. Check the CI revision, signature and audit steps, browser digest, running version and all journeys. Linux CI does not demonstrate execution on macOS. A fresh macOS launch and file-watch check remain necessary when validating that workstation. No public release assurance follows from these checks.

## Refresh and failure handling

On a Playwright upgrade, browser advisory, platform change or digest mismatch, stop and investigate. Never replace a digest solely to clear a failed job. Confirm the release manifest and package lock together. Update the candidate version in the [manual comparison workflow](../.github/workflows/browser-digests.yml) and run it on the review branch once the workflow exists on the default branch. Compare the release sources and review any changed basenames, sizes and digests. If no independent publisher evidence is available, record that limitation. The comparison cannot edit the repository or approve its own output.

After review, update the package pins, manifest checks, test fixtures, archive digests and this evidence together. Repeat both platform checks and the [accessibility journeys](ACCESSIBILITY.md). Add a platform only with its own reviewed archive, executable path and launch evidence. Keep actual browser files, private package diagnostics and generated test data out of commits and CI artifacts.
