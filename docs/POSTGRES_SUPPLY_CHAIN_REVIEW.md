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
