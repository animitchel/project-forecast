# A03 review of dependencies, builds and runtime controls

**12 December 2026 · Partial · External participation on hold**

Continue internal testing with synthetic accounts and virtual credits. Move the next engineering effort to restoring the registered source assessment (A01). Keep A03 open until the technical owner can account for the remaining advisories, verify the exact intended environment and obtain independent review. No risk acceptance, security sign-off or release authority is recorded here.

## Scope and evidence standard

This review covers [merged commit 27d7635](https://github.com/animitchel/project-forecast/commit/27d76359ecd8a88f65614dc586e3e41abc4009a1) after [PR #31](https://github.com/animitchel/project-forecast/pull/31). It consolidates PRs #21–30 and includes the support regression as adjacent evidence. The review asks which controls ran on that revision, which conclusions still depend on earlier snapshots and what evidence is needed for pilot reliance. It adds no production controls or workflow permissions.

The [PR run](https://github.com/animitchel/project-forecast/actions/runs/49006671422) tested a merge candidate. The [main run](https://github.com/animitchel/project-forecast/actions/runs/49007323287) is the source of the merged results below. Keep evidence tied to its commit and job. A later build from the same recipe can have a different image ID.

## Merged verification

| Area | Observed on the merged revision | Limit |
| --- | --- | --- |
| Database credentials and recovery | The [backend job](https://github.com/animitchel/project-forecast/actions/runs/49007323287/job/150737852145) checked credential scopes, administrator TCP rejection, two migrations, runtime-only startup and the interrupted payout and pilot grant restore drill. | The local user and Docker operator remain trusted. Test fixtures retain runtime and migration access. No pilot recovery target was measured. |
| Session and quota regression | 41 Java tests passed, including the [100-round quota check](../src/test/java/com/projectforecast/web/PilotRehearsalTest.java) and [token replacement check](../src/test/java/com/projectforecast/web/LoginCsrfTest.java). The six browser journeys include concurrent first submissions. | These results exercise the local implementation. They do not replace the registered source assessment. |
| Java and Node | Java and Maven used 25.0.5.1 and Node used 24.24.0. The [workflow](../.github/workflows/ci.yml) requests Temurin signature verification and disables cross-run JDK caching. | The version checks do not authenticate every preinstalled tool, cache entry or plugin. |
| Frontend and browser | The frontend lockfile audit returned zero matches. npm verified 44 registry signatures and 18 attestations. Ten browser policy tests passed. The verified Linux archive launched Headless Shell 160.0.8195.19. | These npm results cover the frontend dependency graph only. The [browser comparison](BROWSER_PROVENANCE.md) covers both archive pins. macOS execution of the new launcher and publisher authentication remain separate. |
| Database images | CI scanned the tested AMD64 image and a [native ARM64 build](https://github.com/animitchel/project-forecast/actions/runs/49007323287/job/150737851775) against their platform bases. The [comparison job](https://github.com/animitchel/project-forecast/actions/runs/49007323287/job/150739796630) confirmed one advisory archive digest. | ARM64 received an image check only. The checks establish consistency for these builds, without signed provenance or a pilot environment identity. |

### Image evidence

Grype 0.122.1 used data built 12 December 2026 at 06:22:59 UTC. Both runners reported archive SHA-256 `2d4bbda8d937495a62940a73ccc7a7f960424fa2067ca081289f533424c5fddf`.

| Linux platform | Derived image config SHA-256 | Base pairs | Removed | Added | Remaining | Distinct IDs |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| AMD64 | `06b0aff21ef1c2310a83e2ecfb8855228149c4e918734bf96685b276f0a10f66` | 399 | 75 | 0 | 324 | 130 |
| ARM64 | `8768f1f39063787ea4d17a0dae604a52bb362a25d05172196dd6c399efe55ba8` | 399 | 75 | 0 | 324 | 130 |

The 91 High or Critical package/advisory pairs per platform matched the reviewed fingerprint. The [prior review](POSTGRES_SUPPLY_CHAIN_REVIEW.md) maps them to 27 distinct IDs, one Critical and 26 High. The policy detected no reported fix for those priority pairs. It compares the patch with its base and checks priority drift. Identical totals cannot prove that every lower-severity match stayed the same. The old digest discrepancy remains historical.

## Evidence rechecked separately

- **Dependencies.** Offline Maven resolution matched all 92 coordinates and versions in the [earlier OSV comparison](INTERNAL_ASSURANCE.md#consolidated-a03-retest). Its 92 responses were empty. No new advisory query ran. The frontend lockfile matched the earlier browser review byte for byte.
- **GitHub Actions.** The three commit pins and 49 retained distribution files matched the reviewed archives. The [Action assessment](ACTIONS_PROVENANCE.md) records 16 distinct production advisory IDs and a separate upstream development audit failure. Those results concern different software from the frontend audit. The upstream builds were not independently reproduced.
- **Secret patterns.** Checksum-verified Gitleaks 8.30.1 found zero matches in a redacted scan of an archive of the tracked tree equivalent to the merged revision. The earlier 56-commit scan is historical. This pass did not refresh the full remote history, inspect untracked files or prove that credentials have never been exposed.

## Internal build identity

The [CI JAR check](CI.md#backend-build-identity) records the backend digest for one run and compares it across the demo and browser steps. Use the exact run and checkout revision when reviewing this evidence. The release artifact, trusted builder, signing policy and target environment remain undecided.

## Maven inventory follow-up

On 12 December 2026, offline Maven 3.9.11 with Java 25.0.5.1 and Dependency Plugin 3.10.0 resolved 92 project JARs and nine plugin roots on the PR #35 tree. Combining the project list and plugin resolution output by repository path produced 285 distinct JARs, ten containing plugin descriptors. This local comparison included plugins for phases beyond verification. It did not refresh advisory data.

The [per-build inventory](CI.md#maven-jar-inventory) covers the narrower clean verification run and can include dynamically selected test providers. Compare like builds only. Keep publisher checks, advisory review and approval of target inputs open.

The 12 December 2026 [branch](https://github.com/animitchel/project-forecast/actions/runs/49015754143/job/150765345557), [PR #36](https://github.com/animitchel/project-forecast/actions/runs/49016658816/job/150768272726) and [merged main](https://github.com/animitchel/project-forecast/actions/runs/49017395628/job/150770650978) jobs agreed on 168 JARs, seven plugin descriptors and the same schema 1 SHA-256. The workflow uses this digest as the initial change detection reference for hosted Linux builds. The broader 285-JAR set covers a different scope and cannot serve as that reference. Matching builds establish repeatability for these runs. Publisher verification and independent approval remain open.

## Open work and closure criteria

Mitchel Ani coordinates technical follow-up. Keep detailed evidence outside Git. For each unresolved item record its affected build, evidence, assigned reviewer, disposition, conditions, date and next review. Escalate material unresolved exposure before any pilot decision.

| Priority and owner | Next action | Evidence needed to close |
| --- | --- | --- |
| Technical owner, next advisory review proposed for 19 December 2026 or sooner on relevant changes | Recheck the 27 priority image advisories first, then the other 103. Review the 16 Action advisory IDs separately. | Per-item applicability and fix decisions for the actual target, supporting evidence, retest of any change and independent review. No automatic baseline update. |
| Technical owner, before target selection is approved | Refresh Maven advisory coverage, include plugins, verify runtime downloads, host libraries and cache inputs. Review publisher evidence for Actions and browser binaries. | Versioned inventory, authenticated inputs or independently checked builds, documented remaining trust and applicable platform test results. |
| Repository owner and technical owner, before relying on build identity | Identify the release artifact and intended environment. Determine signing eligibility and verification policy without expanding PR permissions. | Verifiable link from reviewed commit to the selected artifact, target scan results and documented verification of credentials, isolation, restore and rollback in that environment. |
| Independent reviewer, appointment pending | Review the restricted evidence and any remaining risk decisions against the exact candidate. | Written decision with scope, conditions and retest references. Keep A03 partial until this evidence exists. |

## Stage 4 handoff

A01 can resume once a registered assessment context is available. Its prior timeout provided no source assurance. A02 still requires manual CI verification until mandatory checks are confirmed. A04 and A05 cover independent reviews, operational readiness and counsel. See the [follow-up register](INTERNAL_ASSURANCE.md#prioritized-follow-up-register).

This work contributes evidence to R3 and R4. Browser automation also supports R6. All eight [release gates](PILOT_RELEASE_CHECKLIST.md#gates-and-sign-off) remain pending. Keep external recruitment, public participation and all real-money features disabled.
