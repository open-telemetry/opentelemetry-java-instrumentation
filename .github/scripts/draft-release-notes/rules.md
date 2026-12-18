# Classification rules

Single source of truth for the draft-release-notes skill. Read by
`classify.py` (embedded verbatim into the per-PR LLM prompt) and by
humans during the finalize step.

## Schema

Respond with a single JSON object matching exactly this schema and
nothing else (no prose). A surrounding `json` code fence is tolerated
by the parser but discouraged — prefer a bare JSON object:

```text
{
  "decision": "include" | "omit",
  "entries": [
    {
      "section": "breaking-stable" | "breaking-non-stable" | "deprecations" | "new-javaagent" | "new-library" | "enhancements" | "bug-fixes",
      "bullet": "<final CHANGELOG sentence without the PR link>"
    }
  ],
  "surface": "<short phrase describing what the diff changes>",
  "user_visible_effect": "<one sentence a user notices after upgrade, or 'none' if omit>",
  "evidence": "<2-4 line verbatim quote from the diff that justifies the decision>"
}
```

For `omit`, return `"entries": []`. For `include`, return one or more entries.
Use one entry unless users need distinct migration instructions or the changes
belong in different sections.

The response must be parseable by `json.loads`. JSON-escape every special
character in string values, including `"` as `\"`, `\` as `\\`, and newlines
as `\n`. Pay particular attention to Java string literals copied into
`evidence`, and verify the complete object is valid JSON before responding.

## Core rule

Use only the PR diff to establish what changed and to quote evidence.
The classifier strips `CHANGELOG.md` from the diff. Do not consult it during
release checks either. PR titles, manifest `subject`, scratch-bucket
headings, file lists, and `--stat` summaries are indexing metadata, not
evidence. If the diff and the metadata disagree, the diff wins.

Use `git grep` and `git show` at the revisions in the prompt to verify stability,
opt-ins, and the telemetry users receive before and after upgrading. Check the
configuration reader and its callers even if they aren't in the diff. A property
may still exist but no longer control the affected behavior.

## Breaking changes

Use `breaking-stable` for changes that break a stable contract under
[VERSIONING.md](../../../VERSIONING.md). Use `breaking-non-stable` for breaking changes
to non-stable APIs and experimental telemetry. Check the artifact that exposes
the API or emits the telemetry. An opt-in alone does not determine stability.
If a PR breaks both stable and non-stable contracts, write a separate entry
under each heading. For example, describe how to enable MongoDB query text in
the Java agent and Spring Boot starter with `otel.instrumentation.mongo.capture-query-text=true`
under `breaking-stable` and in the standalone library with
`MongoTelemetryBuilder.setCaptureQueryText(true)` under `breaking-non-stable`.

Breaking API changes include removing or changing the signature of a non-private method, class, or
interface in a non-stable (`-alpha`) module or in `javaagent-extension-api`
/ `*/internal/**`. Examples:

- removal of a non-`@Deprecated` method,
- removal of a `default` method from an internal interface,
- signature change even when the method never carried `@Deprecated`.

Omit compatibility changes to APIs introduced after the previous release. If
the prompt's release context says the API-diff snapshot marks both signatures
as new, and changing that API is the PR's only user-visible effect, the
decision must be `omit`.

Treat non-private `Experimental*` helpers in published `:library`
artifacts as incubating public API even when their package name
contains `.internal`; removals or binary-incompatible reshaping belong
under Breaking.

Classify a change to the telemetry contract as Breaking when upgrading with the same supported
configuration requires users to update queries, dashboards, alerts, or filters. This includes
removing or renaming an emitted attribute, span, or metric, and replacing a value users match on.
The rule also applies to existing opt-ins. Describe the old and new telemetry. For example, when
`otel.instrumentation.xxl-job.experimental-span-attributes=true`, replacing `job.system=xxl-job`
with `job.system=xxl_job` belongs in `breaking-non-stable`.

Before reporting a telemetry migration, verify that the previous release emitted the old
output under the affected configuration and that the release revision changes it.
Describe the change between releases, not intermediate names or values. If one PR adds an
attribute and another renames it before release, describe the final name as an enhancement
in the first PR and omit the rename. There is no telemetry migration for a first release.

See Bug fixes for implementation errors and unbounded metric cardinality.

Deprecate-then-remove across two PRs in one cycle produces two bullets —
one under Deprecations, one under Breaking.

## Deprecations

Use Deprecations for a newly deprecated user-facing API or a configuration
rename that keeps the old name as a deprecated alias. Check the readers:
if the rename drops support for a previously released key, use `breaking-stable`
or `breaking-non-stable` according to the old key's stability, not Deprecations.
Name both flat properties when available. Include YAML keys for a distinct
migration or when there is no flat equivalent.

If a PR both adds replacement functionality and deprecates the old surface,
classify it under Deprecations and describe the migration, not the new feature.
Name every user-facing property, API, configuration key, and artifact that the
PR newly deprecates, along with the replacement for each. Keep each old name
and its replacement in the same bullet. Group API and configuration changes
only when they describe the same migration. Use separate bullets for independent
migrations.

Stability policy:

- Stable property/API: may be deprecated in any minor; removable only in
  a major.
- Experimental property (name contains `experimental` or YAML key ends
  with `/development`): may be deprecated in one release and removed in
  the next.

Omit changes that only adjust the planned removal version or wording for APIs
that are already deprecated.

Every deprecation bullet must begin with `Deprecate` and use the form
`Deprecate <old> in favor of <replacement>.` Do not mention when the deprecated
surface may be removed. Do not restate how the deprecated surface behaves
unless that behavior is needed to migrate to the replacement.
For span suppression, name the programmatic
`Experimental.setSpanSuppressionStrategy(...)` replacement without adding
declarative instrumentation configuration as another alternative.

## New javaagent / library instrumentation

Only for a brand-new module under `instrumentation/<name>/javaagent/**`
or `instrumentation/<name>/library/**` — new `build.gradle.kts`, new
sources, and a new `settings.gradle.kts` entry. Renames or extractions
do not qualify.

## Enhancements

Additive telemetry, new config flags, new stable-semconv support, and measurable hot-path
performance improvements belong here when existing configurations do not require migration.
This includes new telemetry available only through a new opt-in.

## Bug fixes

Classify corrections to previously incorrect telemetry as Bug fixes when they restore the
existing telemetry contract, even if users must update queries or filters. Describe the old
and corrected output. If the contract itself changes, apply the Breaking rule.

Missing spans, NPE/leak/deadlock fixes, latest-dep
compatibility, instrumentation-activation fixes (muzzle `versionRange`,
SPI resource names, type matchers), startup ordering, context
propagation, and class-loading fixes. Restoring silently broken
behavior is a bug fix, not an enhancement — diffs that remove an
over-restrictive condition, add a fallback branch, or invert an `&&`
usually belong here. Describe the user-visible symptom.

Changing a **metric** attribute value is a bug fix, even for an opt-in metric,
when the previous value caused unbounded cardinality:
it varied per process, per instance, or per restart (a per-process
identity hash, a VM-allocated token, a restart-varying counter), so it
could never aggregate into a stable time series.

The cardinality exception does not cover span names, span attributes, or log attributes.
It also does not cover metric attribute values that were stable but merely inconvenient,
renamed, or reformatted.

The bullet must still state that the value changes, so readers who
aggregated on the old series are not surprised at upgrade.

## metadata.yaml is documentation, not evidence

`metadata.yaml` files are static documentation; they don't change
runtime behavior. Treat any change to `metadata.yaml` as describing
existing functionality. Don't emit an Enhancements bullet for a config
property whose only diff evidence is a metadata.yaml entry.

## When to omit

Omit only when the PR's `src/main` runtime changes are entirely limited
to one or more of:

- changes to unreleased APIs or telemetry with no separate effect on upgrading users,
- pure refactor, style, or naming cleanup of non-API surfaces,
- test-only changes, cross-testing, moving tests out of default packages,
- CI/build-tooling with no runtime effect,
- renames of internal (not extension-API) fields, packages, or helpers,
- new package-private, `internal`-package, or test-only methods,
- `metadata.yaml` documentation (see section above).

Do not use the internal-helper omit rule for non-private `Experimental*`
classes in published artifacts; classify their
removal or binary-incompatible reshaping under Breaking.

Trivial omits (renovate bumps, all-test/docs/build paths, post-release
version bumps) are handled by `classify.py --preclassify-only`.
Everything else must be decided from the diff on a per-PR basis.

Omit reasons that lean on appearance words — "probably internal",
"mostly plumbing", "looks like refactor", "reads as tooling", "diff is
dominated by X" — are not acceptable while `src/main` runtime code is
touched. Re-read the diff and write a concrete user-visible effect, or
keep the PR.

## Bias toward keeping when the diff touches

- Emitted telemetry: new attributes, gated-behavior changes, schema URL
  changes, new `SemconvStability.emitStable…` branches.
- Startup, context propagation, class loading, or lifecycle behavior
  that can disable telemetry, leak memory, deadlock, or otherwise break
  normal operation (removal of an early `GlobalOpenTelemetry.get()`
  call; closing bridged callbacks on GC; fixing an agent deadlock).
- Agent transformation correctness: inlined vs non-inlined `@Advice`, advice
  scope, helper-class exposure to the application class loader.
- Any public or extension-facing API, builder method, config key, or
  semconv surface, even when the diff also includes plumbing.

## Bullet style

- One sentence per bullet.
- Name concrete user-facing surfaces: flag names, property names, class
  names, attribute names. Use backticks for config keys, property names,
  attributes, and class/method names.
- If behavior requires an opt-in in the release being documented, name the exact property
  and value that enable it. Omit retired flags rather than substituting another flag.
- Do not describe implementation details ("refactored", "moved",
  "simplified") unless that is the user-visible change.
- Do not credit authors.

The merger renders bullets with the PR link on the second line, indented
two spaces:

```text
- Short user-facing description
  ([#NNNN](https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/NNNN))
```
