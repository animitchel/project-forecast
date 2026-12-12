# GitHub Actions dependency and build provenance review

**12 December 2026 · A03 · Partial, pilot on hold.** Review of [main after PR #28](https://github.com/animitchel/project-forecast/commit/340918e9da8158d174f4463f1b0f9c8fbf145c57). Retain the three reviewed pins and read-only workflow permissions. No newer stable release was identified for these Actions. Open advisory matches still require review. No signing permission, deployment or release approval is requested by this assessment.

## Scope and acceptance criteria

Inventory every Action reference in [CI](../.github/workflows/ci.yml) and [ARM64 verification](../.github/workflows/container.yml). Resolve official release tags to commits, check published bundles and build inputs, reconcile production audit evidence and inspect upstream distribution checks separately from general validation. Explain gaps and assign follow-up before relying on signed provenance. Keep raw bundles, manifests, logs and individual advisory dispositions outside Git.

## Evidence

The two workflows contain four external references to three distinct Actions and one local reusable workflow. Checkout appears twice. Both callers disable credential persistence. The local workflow comes from the same repository revision. The following release and run links were checked on 12 December 2026. Each official release tag resolved to the full commit used in CI.

| Action and reviewed commit | Files in dist | Production lock entries | Flagged packages | Distinct advisory IDs | Upstream distribution check |
| --- | ---: | ---: | ---: | ---: | --- |
| [checkout v7.0.1](https://github.com/actions/checkout/releases/tag/v7.0.1) · [3d3c42e](https://github.com/actions/checkout/commit/3d3c42e5aac5ba805825da76410c181273ba90b1) | 3 | 24 | 1 | 11 | [Passed](https://github.com/actions/checkout/actions/runs/29604990556) |
| [setup-java v6.3.0](https://github.com/actions/setup-java/releases/tag/v6.3.0) · [d1374f8](https://github.com/actions/setup-java/commit/d1374f8ac74474200d16ef8ecee22c7ae7a51880) | 42 | 45 | 4 | 3 | [Passed](https://github.com/actions/setup-java/actions/runs/43558364556) |
| [setup-node v7.2.0](https://github.com/actions/setup-node/releases/tag/v7.2.0) · [8fccf15](https://github.com/actions/setup-node/commit/8fccf151e3ba8038c300f83b40c8fd1e94f9c5ce) | 4 | 59 | 5 | 5 | [Passed](https://github.com/actions/setup-node/actions/runs/46797280521) |

Rechecked the SHA-256 manifest for the relevant files under restricted reference `PF-ACTIONS-2026-12-12-13ecaf2`. Compared every retained distribution file, Action manifest, package manifest, lockfile and retained source file to its commit archive. All 49 distribution files matched. This establishes consistency within the retained evidence. It does not independently authenticate the original download or prove what a hosted runner executed.

Count production lock entries by excluding the root and entries marked development-only. All 128 entries across the three locks had SHA-512 integrity metadata. These are declarations, not a fresh verification of downloaded dependency bytes. A Java build-only compiler entry uses older SHA-1 metadata. Verify that input independently before attempting a trusted rebuild.

Compared the three lockfiles and advisory ID sets to the 12 December consolidated retest. Lockfiles were byte-identical and production advisory sets agreed. Count distinct advisory URLs from direct audit records and count transitive package flags separately. There were **16 unique advisory IDs** after removing overlap across Actions. These are retained npm results. No fresh npm audit or independent upstream build ran here.

## What the checks establish

- **Distribution checks.** The [checkout workflow](https://github.com/actions/checkout/blob/3d3c42e5aac5ba805825da76410c181273ba90b1/.github/workflows/check-dist.yml) builds and compares tracked distribution files. The [Java](https://github.com/actions/setup-java/blob/d1374f8ac74474200d16ef8ecee22c7ae7a51880/.github/workflows/check-dist.yml) and [Node](https://github.com/actions/setup-node/blob/8fccf151e3ba8038c300f83b40c8fd1e94f9c5ce/.github/workflows/check-dist.yml) checks reference a moving upstream workflow. Both run logs recorded [the same resolved revision](https://github.com/actions/reusable-workflows/blob/e9d8b5a26aba5d8c9e1d44aa475ac98d0256ae29/.github/workflows/check-dist.yml). These comparisons ignore end-of-line whitespace. They are useful upstream evidence but provide no independent signed build claim.
- **Separate validation failure.** The [Node validation run](https://github.com/actions/setup-node/actions/runs/46797280317) failed at the package audit on Linux, macOS and Windows. The Linux log shows a full audit with a High threshold. Its Critical entry is marked development-only in the pinned lock. No matching package marker was found in the reviewed bundles. Marker absence cannot rule out transformed code. Keep this as an upstream build-input concern and check the replacement release before upgrading.
- **Workflow exposure.** Checkout retains bundled HTTP client matches even with credential persistence disabled. Java processes toolchain settings and uses cache helpers. Node's literal version bypasses its version-file parser, while the cache distribution still includes XML handling. Fixed cache dependency paths limit configurable inputs. These observations do not establish that all affected paths are unreachable. Retain the current controls and reopen review on cache, input, endpoint or runner changes.

## Provenance decision and next checks

The repository is private. [GitHub's attestation documentation](https://docs.github.com/en/actions/how-tos/secure-your-work/use-artifact-attestations/use-artifact-attestations), checked 12 December 2026, requires Enterprise Cloud for private repository attestations and additional token permissions for generation. Entitlement was not established. Preserve current visibility and read-only permissions. The existing container checks record image consistency. They do not sign a build, and signing a local output would not authenticate an upstream JavaScript bundle.

| Owner | Trigger | Required evidence |
| --- | --- | --- |
| Technical owner | Next Action release or advisory change | Refresh production and build audits separately. Verify new tag commits, all main and post bundles, changed chunks, upstream audit and distribution runs. Recheck the retained input controls before changing pins. |
| Technical owner | Before relying on upstream build provenance | Obtain verifiable publisher evidence or independently rebuild in an isolated environment with reviewed compiler, bundler, patch scripts and locked dependencies. Compare the complete output inventory and investigate differences. |
| Repository owner | Before proposing a signing workflow | Verify private repository entitlement and select a durable artifact and digest. Specify the trusted branch, builder identity, verifier and rejection tests. Review any permissions in a separate change restricted to trusted builds. Keep PR jobs read-only. |
| Independent reviewer | Before pilot reliance | Validate residual dispositions and the exact target environment, including preinstalled tools and caches. Check [A03 and release gates](INTERNAL_ASSURANCE.md#prioritized-follow-up-register). |
