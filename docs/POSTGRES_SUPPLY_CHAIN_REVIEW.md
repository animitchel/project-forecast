# PostgreSQL residual risk review

**12 December 2026 · A03 · Partial, pilot on hold.** The technical owner should retain the pinned image for the internal synthetic demo and keep all residual findings open. No package change is justified by the reviewed priority advisories today. Independent approval remains outstanding.

## Scope and acceptance criteria

Review [merged main after PR #26](https://github.com/animitchel/project-forecast/commit/7966f9b650e73dcee86c697271f16bf2e8500d11). Reconcile the existing base and patched inventories for each platform, separate package matches from distinct advisories, check every Critical and High ID against Debian Trixie, and assign follow-up work. Keep raw reports and individual findings outside Git. Require a fresh scan of the exact target before claiming coverage for that environment.

## Evidence and limits

Reanalysed restricted evidence `PF-A03-RETEST-2026-12-12-f0b494e`, using the corrected cold builds recorded in the [consolidated retest](INTERNAL_ASSURANCE.md#consolidated-a03-retest). Verified the stored SHA-256 checksums for the four reports, index listing, corrected build logs and Debian snapshot. The embedded manifest and config hashes matched their recorded digests. The base platform manifests appeared in the pinned index listing. Each derived image retained the base filesystem layers plus one layer. Its recorded build command matched the [Dockerfile](../local/postgres/image/Dockerfile) after whitespace normalisation. Both logs confirmed the pinned archive check. This checks internal consistency, without independently authenticating the evidence bundle.

The [post-merge run](https://github.com/animitchel/project-forecast/actions/runs/48991713857) passed the credential checks, 37 Java tests, restore drill, repeated migration, runtime demo and six browser journeys. The hosted AMD64 config digest differs from the archived AMD64 scan target. A shared recipe alone cannot establish identical contents. Docker was unavailable during this review, so no new build or Grype scan ran. The inventory below covers only the recorded images. Package changes and new advisory IDs since the scan remain unverified.

## Reconciled inventory

All four reports used [Grype 0.122.1](https://github.com/anchore/grype/releases/tag/v0.122.1) with advisory data built 12 December 2026 at 06:22:59 UTC. Count one pair per binary package name and advisory ID within a platform. Compare sets before and after patching. Count each remaining ID once for the distinct column.

| Linux platform | Base pairs | Removed | Added | Remaining | Distinct remaining IDs |
| --- | ---: | ---: | ---: | ---: | ---: |
| AMD64 | 399 | 75 | 0 | 324 | 130 |
| ARM64 | 399 | 75 | 0 | 324 | 130 |

The platform sets agreed on package name, installed version, source package, ID, severity and fix state. The 75 removed pairs accounted for 23 IDs absent from the patched reports. The residual inventory covers 68 binary packages from 29 source packages. Do not add the two platforms together.

| Scanner severity | Pairs per platform | Distinct IDs |
| --- | ---: | ---: |
| Critical | 1 | 1 |
| High | 90 | 26 |
| Medium | 88 | 43 |
| Low | 29 | 11 |
| Negligible | 116 | 49 |
| **Total** | **324** | **130** |

The [Debian tracker snapshot](https://security-tracker.debian.org/tracker/data/json) dated 12 December marked all 324 Trixie pairs open. Grype labelled 198 pairs `wont-fix` and 126 `not-fixed`. Neither label constitutes a project risk decision. On 12 December 2026, rechecked the individual [Debian Security Tracker](https://security-tracker.debian.org/tracker/) records for all 27 priority IDs, including Trixie security revisions and relevant source packages where multiple packages were listed. No fixed Trixie version was identified for those IDs. The other 103 IDs retain snapshot status only.

## Priority review and actions

The following groups cover all 91 Critical and High pairs once per platform. They reflect a static review of application SQL, migrations, local tooling, [Compose](../compose.yaml) and [database authentication](../local/postgres/pg_hba.conf). No runtime tracing was performed. An absent direct call does not exclude indirect library use, administrative operations or future configuration changes.

| Review group | Pairs | IDs | Evidence and disposition |
| --- | ---: | ---: | --- |
| XML processing | 7 | 7 | Includes the sole Critical ID. No direct XML operations were identified in project SQL or Java. Keep open and verify enabled database features and input paths on the intended image first. |
| System and compiler runtime libraries | 14 | 4 | Shared dependencies can be invoked indirectly. Establish runtime linkage and configuration before assessing applicability. |
| Authentication libraries | 6 | 2 | The configured TCP paths use SCRAM. Check client and maintenance dependencies separately before excluding optional authentication paths. |
| Embedded database and scripting packages | 15 | 6 | No direct use of the relevant embedded database or scripting features was identified in the exchange. Review maintenance tooling and installed extensions. |
| System utilities and administration | 49 | 8 | Review build, entrypoint and operator use separately from normal trading. Confirm package ownership and dependencies before considering removal. |
| **Total** | **91** | **27** | **All remain under investigation for project exposure.** |

## Follow-up register

| Owner | Trigger | Evidence required |
| --- | --- | --- |
| Technical owner | Next isolated build and before pilot reliance | Record exact platform image identities and fresh inventories. Scan both bases and derived images with one verified advisory database. Reconcile the hosted digest difference and any new or removed IDs. |
| Technical owner | Next review on 19 December 2026 (proposed), or earlier on a relevant advisory, fix, image or configuration change | Recheck priority findings first. Review the remaining 103 IDs, promoting any new urgent evidence. Record individual versions, controls, uncertainty and next actions in restricted evidence. |
| Technical owner | Supported fix or justified package removal | Follow the [image refresh procedure](LOCAL_DATABASE_SECURITY.md#refreshing-the-database-image). Preserve signing and hash checks, volume data, authentication, migration replay, restore, trading and browser regressions on the candidate. |
| Independent reviewer, pending appointment | Before A03 closure | Validate dispositions, build provenance and environment evidence. Escalate unresolved material exposure before any pilot decision. |

This review grants no risk acceptance, external enrolment or real-money authority. The [pilot release checklist](PILOT_RELEASE_CHECKLIST.md) remains in force.

## Follow-up on 16 December 2026

The [sampling branch check](https://github.com/animitchel/project-forecast/actions/runs/49785087327) triggered the early review. Require the same pinned PostgreSQL index and base configs, signed Debian metadata, matching archive hashes, native hosted checks, fresh local comparison on both platforms, zero introduced pairs and zero fixable priority matches. Review every residual priority ID against the Debian tracker before updating the inventory reference. Preserve the pilot hold, authentication, volume and all regression checks.

Both initial hosted scans rejected the old inventory. A private recheck of the old recipe against the 16 December database found 384 residual pairs, including 106 High or Critical pairs. Two had fixes reported in [Debian's security tracker](https://security-tracker.debian.org/tracker/source-package/shadow). Refresh the [signed security archive](https://snapshot.debian.org/archive/debian-security/20261215T211352Z/) to 15 December at 21:13:52 UTC. Keep the PostgreSQL index, package allowlist and APT signature checks. The two existing binary packages from that source now install version `1:4.17.5-0+deb13u1`.

Verified the raw index hash, both platform manifest digests and their config pins. Both uncached builds passed the signed metadata and InRelease hash check. The private Grype 0.122.1 comparison used the advisory archive built 16 December at 06:19:50 UTC, SHA-256 `b652f900ed9d0be778d34dd788c8fbb4f0f4930feb44163492fee811181e3170`. The local ARM64 build was native and AMD64 was cross-built. Verified the derived config hashes against the build records, original layers and patch history. Hosted CI must also verify each native build.

| Platform | Base pairs | Removed | Added | Remaining | Priority pairs | Priority IDs | Priority pairs with a reported fix |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| AMD64 | 459 | 77 | 0 | 382 | 104 | 31 | 0 |
| ARM64 | 459 | 77 | 0 | 382 | 104 | 31 | 0 |

Both residual sets agreed on binary, installed version, source, advisory, severity and fix state. Cross-checked all 382 pairs (146 IDs) against the [Debian Trixie tracker data](https://security-tracker.debian.org/tracker/data/json) on 16 December, snapshot SHA-256 `9ab9e1f1a480f2a4f7a87232ca462aa7891422d4301c8cb1cd90c24fd62cdee6`. All remained open. The revised priority fingerprint covers one Critical and 103 High pairs. Using the earlier review groups, XML accounts for 7, system and compiler libraries 14, authentication libraries 18, embedded databases and scripting 16, and system utilities 49. Keep every group under the follow-up register above. Recheck authentication dependencies and maintenance tooling in particular. Runtime exposure and independent review remain unresolved.

The reference in [the verifier](../local/image-review/review.py) records that inventory only. Continue to reject priority changes in either direction, fixable priority findings, introduced pairs and incomplete evidence. No exclusion, risk acceptance or pilot approval follows from the refresh.

## Priority inventory review on 17 December 2026

### Scope and acceptance criteria

The [last passing main run](https://github.com/animitchel/project-forecast/actions/runs/49960563925) used the 16 December database. The [next branch](https://github.com/animitchel/project-forecast/actions/runs/50048856341) and [PR checks](https://github.com/animitchel/project-forecast/actions/runs/50050442729) rejected the inventory on both architectures. Require a private comparison against the reviewed fingerprint, Debian applicability checks, matching priority sets, no introduced pairs and no priority fixes. Change only the [priority reference](../local/image-review/review.py) and its documentation. Require both native CI scans and the common database check before merge.

### Evidence

Grype 0.122.1 used the database built at 06:19:49 UTC on 17 December, archive SHA-256 `e0a6632b4e0b4470306ecfd0565ff3b989979a902c1b3ec502fee3bbfe797fa7`. Both failed hosted checks and the private reproduction used this archive. The private scans covered the pinned base and the retained 16 December derived image on each architecture. Config, base layers and patch history passed verification. The local image IDs differ from the ephemeral hosted targets. Aggregate counts agree. The hosted raw reports are unavailable for a byte-level comparison.

| Per platform | Base pairs | Removed | Added | Remaining | Distinct IDs | Priority pairs | Priority IDs | Fixable priority pairs |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| AMD64 | 460 | 77 | 0 | 383 | 147 | 112 | 33 | 0 |
| ARM64 | 460 | 77 | 0 | 383 | 147 | 112 | 33 | 0 |

Both platforms agreed on binary, source, versions, advisory, severity and fix state. The revised inventory covers 9 Critical and 103 High pairs per platform. Two additional priority IDs account for eight Critical pairs in the scripting group. Comparing the other 104 priority rows reproduced the 16 December fingerprint exactly. The earlier raw bundle was unavailable, so the full lower-severity delta remains unverified. All rows remain in the scans.

The [Debian tracker snapshot](https://security-tracker.debian.org/tracker/data/json) retrieved on 17 December, SHA-256 `ef40c554a725926195b5e176fd05badb684a66745a8ff65544b190fc4f41b0d2`, marked all 383 pairs open for Trixie. The affected component is present on both architectures. Static inspection identified maintenance libraries that use it. No direct use surfaced in the application or database setup. Runtime exposure remains unresolved. Keep detailed findings and reports in restricted evidence.

### Disposition

Record the reviewed inventory for internal synthetic verification. Keep both new advisories and all prior findings open. Keep untrusted scripts and module selection out of maintenance workflows. The technical owner should recheck the Debian status on any relevant advisory or usage change and before pilot review. When a supported fix appears, follow the [signed image refresh procedure](LOCAL_DATABASE_SECURITY.md#refreshing-the-database-image) and repeat both platform checks and full regression verification.

The [existing rejection rules](CI.md#failure-and-maintenance) still apply, including any priority drift in either direction or a reported priority fix. This review grants no risk acceptance or pilot clearance. Independent sign-off remains pending.

## PR #71 inventory review

Before changing the fingerprint, verify both pinned platforms against the same fresh advisory database. Reconcile the prior priority inventory, confirm fix status with Debian and require no added pairs from the patch, no available priority fixes and identical reviewed priority inventories. Retain all rejection rules.

### Evidence on 19 December 2026

Reproduced [the hosted failure](https://github.com/animitchel/project-forecast/actions/runs/50399142156/attempts/4) privately using Grype 0.122.1 and the same 06:18:18 UTC database archive, SHA-256 `b2273e712e655cf2df05338916610b14046281d97cbacafb5dad77f26f8c7c29`. Checked the pinned bases and locally built images (native ARM64 and cross-built AMD64), including config identities, layer ancestry and patch history. Hosted aggregate counts matched. Hosted raw reports were unavailable.

On each architecture the patch removed 77 of 464 pairs and introduced zero. The 387 remaining pairs covered 151 advisory IDs. The two platforms agreed on packages, sources, versions, IDs, severities and fix states. The priority set contained 9 Critical and 105 High pairs across 35 IDs with no reported fixes. Removing the two new High rows from the comparison reproduced the 17 December fingerprint. The lower-severity delta was not independently reconstructed.

The [Debian tracker](https://security-tracker.debian.org/tracker/data/json) snapshot retrieved 19 December, SHA-256 `88f16f910de36f8434613e64882a1446d881c80ea86ecc1e69ddb7b13fffa543`, listed all 387 pairs as open for Trixie. The newly flagged embedded database library is installed. No direct references surfaced in application sources, Maven configuration or database setup. Indirect runtime exposure remains unresolved.

Retain all findings as open for internal synthetic verification only. Recheck before pilot review and on advisory or usage changes. Follow the [signed refresh procedure](LOCAL_DATABASE_SECURITY.md#refreshing-the-database-image) when a fix is available. Independent sign-off remains pending.

## PRs #73 and #74 inventory review

### Acceptance criteria

Require the same pinned base and recipe, both architectures, a single fresh advisory archive, no added pairs, no reported priority fixes and identical inventories. Reconcile the prior fingerprint and verify Debian status before updating the reference. Reject new fixes even if only a version is reported. Continue rejecting drift in either direction.

### Evidence on 27 December 2026

Reproduced the [hosted ARM64 failure](https://github.com/animitchel/project-forecast/actions/runs/52042426396/job/161141132206) privately. Grype 0.122.1 used the 06:18:46 UTC [Anchore archive](https://grype.anchore.io/databases/v6/vulnerability-db_v6.1.11_2026-12-23T00:18:54Z_1798352326.tar.zst), SHA-256 `c44db1129bc754f6cd6534a80e6296f3853c4adb62853f6032b5469856e77a75`. Compared the pinned bases to uncached native ARM64 and cross-built AMD64 images. Both passed config, layer and recipe checks. The original verifier rejected each for priority inventory drift.

On each platform the existing patch removed 77 of 501 package/advisory pairs and introduced zero. The remaining 424 covered 183 IDs. Package names, versions, source names, advisory IDs, severity and fix states agreed across platforms. The priority inventory contained 9 Critical and 114 High pairs across 39 IDs. Removing the nine additional High rows across four IDs reproduced the 19 December fingerprint exactly. No priority fix was reported. Lower-severity changes were not individually reconstructed.

The [Debian security tracker](https://security-tracker.debian.org/tracker/data/json) snapshot retrieved 27 December, SHA-256 `72b9615774b5bfe3e1951b98ce1a6a59b0cd8a550a1dd3b47b1e560b13d9f256`, listed all 424 pairs as open for Trixie. Review of application and database setup found no explicit use of the affected key administration, full-text index, certificate extension or character converter features. Indirect library exposure remains unresolved.

This refresh records open findings for internal synthetic checks only. It grants no risk acceptance or pilot clearance. Keep the [signed refresh procedure](LOCAL_DATABASE_SECURITY.md#refreshing-the-database-image) and repeat verification on fix availability or usage changes. Independent sign-off remains pending.

### Evidence on 31 December 2026

For [PR #85](https://github.com/animitchel/project-forecast/pull/85), require matching priority inventories on uncached builds for both platforms, reconciliation against the 27 December reference and a Debian fix check before changing the reference. Keep the existing verification rules and release hold.

Reproduced the [AMD64](https://github.com/animitchel/project-forecast/actions/runs/52967795908/job/163998716391) and [ARM64](https://github.com/animitchel/project-forecast/actions/runs/52967795908/job/163998716740) failures privately with checksum-verified Grype 0.122.1 and the [06:20:45 UTC archive](https://grype.anchore.io/databases/v6/vulnerability-db_v6.1.11_2026-12-31T00:19:33Z_1798698045.tar.zst), SHA-256 `b41ba1ef1e14840b9effe6b19a09830d36cfec71e705c6604732294134f3f4c8`. Verified the pinned index, platform manifests and config digests. The cross-built AMD64 and native ARM64 images passed layer and recipe checks. Both failed only the priority fingerprint check.

On each platform the existing patch removed 77 of 530 pairs and added zero. The remaining 453 pairs covered 198 IDs. Both inventories agreed, including 9 Critical and 117 High pairs across 40 IDs. Rescanning the same ARM64 image with the checksum-verified 27 December archive reproduced the previous fingerprint and 424 pairs. All 29 additional pairs were new to that inventory, including three High matches for one advisory. No priority fix was reported.

The [Debian security tracker](https://security-tracker.debian.org/tracker/data/json) snapshot retrieved 31 December, SHA-256 `dfe5b3baba3d34baa6eaa3d6f5139f8882caa78936c2bfe69992c06722dbedd8`, showed all 453 pairs open for Trixie. The new priority advisory is postponed pending a future security update. The installed revision matches Trixie security. No direct use of the affected API was found in application or database setup code. Indirect exposure remains unresolved. Retain the signed image inputs and recheck when a fix becomes available. This inventory update grants no risk acceptance or release clearance.
