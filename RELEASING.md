# Versioning and releasing

OpenTelemetry Auto-Instrumentation for Java uses [SemVer standard](https://semver.org) for versioning of its artifacts.

The version is specified in [version.gradle.kts](version.gradle.kts).

## Development and release branches

| Branch | Purpose |
| --- | --- |
| `main` | Primary development line |
| `maintenance/v<major>.x` | Further compatible minor releases of a supported older major |
| `release/v<major>.<minor>.x` | Preparation and publication of a minor release and its patches |

For example, `maintenance/v2.x` can prepare `release/v2.33.x` while `main` develops a newer major.
Before activating another maintenance line, configure its branch protections, protected-environment
access, and explicit Renovate base branch, then initialize it from a reviewed commit of that major.
The snapshot version's major must match the maintenance branch name.

## Snapshot builds

The daily build workflow on the default branch executes `./gradlew publishToSonatype`,
which publishes a snapshot build to
[Sonatype snapshot repository](https://central.sonatype.com/service/rest/repository/browse/maven-snapshots/io/opentelemetry/).
To publish a maintenance snapshot, manually run the
[Build (daily) workflow](https://github.com/open-telemetry/opentelemetry-java-instrumentation/actions/workflows/build-daily.yml)
with the maintenance branch selected, for example `maintenance/v2.x`.

## Release cadence

This repository roughly targets monthly minor releases from the `main` branch on the Wednesday after
the second Monday of the month (roughly a few days after the monthly minor release of
[opentelemetry-java](https://github.com/open-telemetry/opentelemetry-java)).

## Preparing a new major or minor release

Choose the development branch: `main` for the current major, or `maintenance/v<major>.x`
for a supported maintenance major.

- Check that
  [renovate has run](https://developer.mend.io/github/open-telemetry/opentelemetry-java-instrumentation)
  sometime in the past day (this link is only accessible if you have write access to the
  repository), and check that the applicable
  [renovate PRs](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pulls/app%2Frenovate)
  targeting the chosen development branch have been merged.
- For a maintenance release, backport the selected compatible changes and SDK upgrades to its development branch using the
  [Backport workflow](https://github.com/open-telemetry/opentelemetry-java-instrumentation/actions/workflows/backport.yml).
- Close the [release milestone](https://github.com/open-telemetry/opentelemetry-java-instrumentation/milestones)
  if there is one.
- Merge a pull request to the chosen development branch updating the `CHANGELOG.md`.
  - The heading for the unreleased entries should be `## Unreleased`.
  - Use `python3 .github/scripts/draft-release-notes/draft-release-notes.py`
    as the starting point for writing the change log. The default range starts after the highest patch
    of the preceding minor (or the highest full version of the preceding major for a major release).
- Run the [Prepare release branch workflow](https://github.com/open-telemetry/opentelemetry-java-instrumentation/actions/workflows/prepare-release-branch.yml).
  - Press the "Run workflow" button, and select the chosen development branch.
  - Review and merge the two pull requests that it creates
    (one is targeted to the release branch and one advances the snapshot version on the development branch).

## Preparing a new patch release

All patch releases should include only bug-fixes, and must avoid adding/modifying the public APIs.

In general, patch releases are only made for regressions, security vulnerabilities, memory leaks
and deadlocks.

- Backport pull request(s) to the release branch.
  - Run the [Backport workflow](https://github.com/open-telemetry/opentelemetry-java-instrumentation/actions/workflows/backport.yml).
  - Press the "Run workflow" button, then select the release branch from the dropdown list,
    e.g. `release/v1.9.x`, then enter the pull request number that you want to backport,
    then click the "Run workflow" button below that.
  - Review and merge the backport pull request as described below.
- Merge a pull request to the release branch updating the `CHANGELOG.md`.
  - The heading for the unreleased entries should be `## Unreleased`.
- Run the [Prepare patch release workflow](https://github.com/open-telemetry/opentelemetry-java-instrumentation/actions/workflows/prepare-patch-release.yml).
  - Press the "Run workflow" button, then select the release branch from the dropdown list,
    e.g. `release/v1.9.x`, and click the "Run workflow" button below that.
  - Review and merge the pull request that it creates for updating the version.

## Reviewing a backport

The Backport workflow uses the selected maintenance or release branch as its target.
A clean cherry-pick opens a regular pull request. If the cherry-pick conflicts, Copilot
can try to adapt it on branches allowed by the `protected` environment. Review the draft
otelbot pull request's diff, including any extra target-branch changes, omissions, and
reported validation before marking it ready. The protected environment does not gate clean picks.
The target branch must contain the Copilot-assisted version of the workflow.

If Copilot cannot resolve or validate the change, no pull request opens. Check the workflow
log and `backport-diagnostics` artifact, then backport manually if needed. Conflicting
changes under `.github/` require manual resolution.

## Making the release

- Run the [Release workflow](https://github.com/open-telemetry/opentelemetry-java-instrumentation/actions/workflows/release.yml).
  - Press the "Run workflow" button, then select the release branch from the dropdown list,
    e.g. `release/v1.9.x`, and click the "Run workflow" button below that.
  - This workflow will:
    - Publish the artifacts to Maven Central
    - Generate [GitHub Artifact Attestations](https://docs.github.com/en/actions/security-for-github-actions/using-artifact-attestations) for the Java agent jar and SBOM bundle
    - Publish a GitHub release with release notes, Java agent jar, and SBOM bundle
  - Review and merge the post-release pull request into `maintenance/vN.x` if it exists,
    otherwise into `main` with a matching snapshot major. Publication stops if the target is missing or mismatched.
    The PR always updates the changelog. Releases newer than the branch's API baseline also update
    the baseline and API diffs after reaching Maven Central, plus the README download link on maintenance branches.

## How to verify a published Java agent JAR

### Verify the download

Use either method:

- **GPG signature.** Download `opentelemetry-javaagent.jar.asc` from the same release and the
  [OpenTelemetry Java public key](https://keyserver.ubuntu.com/pks/lookup?op=get&search=0x17A27CE7A60FF5F0).
  Check that the key's full fingerprint is `3F05 DDA9 F317 301E 9271 36D4 17A2 7CE7 A60F F5F0`,
  then use that key to verify the JAR's signature.

- **GitHub build attestation.** Use [GitHub's attestation verifier](https://cli.github.com/manual/gh_attestation_verify)
  to check that this repository's `.github/workflows/release.yml` workflow attested the JAR.

### Rebuild and compare

1. Check out the Git tag for the release you downloaded.
2. Match the JDK build, OS distribution and version, and architecture listed in `build-info.txt`,
   available as a release asset starting with 3.0.0. Set `JAVA_HOME` to that JDK.
3. Run `./gradlew :javaagent:shadowJar`.
4. Compare the SHA-256 hashes of `javaagent/build/libs/opentelemetry-javaagent-<version>.jar`
   and the downloaded JAR.

## Credentials

Same as the core repo, see [opentelemetry-java/RELEASING.md#credentials](https://github.com/open-telemetry/opentelemetry-java/blob/main/RELEASING.md#credentials).
