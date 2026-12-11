---
applyTo: "CHANGELOG.md"
---

# Changelog entries

- Outside release preparation, add a hand-written entry in `Unreleased` for deprecations and
  breaking changes only, as specified in [CONTRIBUTING.md](../../CONTRIBUTING.md). This includes
  deprecations of settings and instrumentation enablement aliases. Leave other changes to the
  generated changelog.
- Put breaking changes under the applicable heading in `Unreleased`. Apply
  [VERSIONING.md](../../VERSIONING.md) to each affected contract in the artifact that exposes it
  to users. When a change to an existing metric emitted by a stable distribution warrants a
  breaking-change entry, use `Breaking changes` even if the metric is experimental. Use separate
  entries when a change breaks both stable and non-stable contracts.
- Keep entries short. For deprecations, name the deprecated interface and its replacement without
  repeating removal timing or obvious migration steps.
- Describe the behavior users get in the release. Omit preview flags used to stage the change
  unless users need to know that the release changes or removes a flag's effect.
- Omit unchanged behavior unless users need it to decide whether or how to migrate.
- If a migration applies only to a particular API, configuration form, or deployment mode, say
  which one.
- Check the flat-property readers for the affected release and deployment. Reserve
  `Rename <old flat property> to <new flat property>.` for name-only changes that remove the old
  name without prior deprecation. When the old name stays supported as a deprecated alias, use
  `Deprecate <old flat property> in favor of <new flat property>.` When removing a previously
  deprecated alias with a replacement, use
  `Remove deprecated <old flat property> in favor of <new flat property>.` If there is no
  replacement, state that the alias was removed. Describe any required migration beyond changing
  the name.
- Omit YAML key renames only when both YAML paths can be inferred from the flat property names.
  Include YAML details when they describe different behavior, a distinct migration, or
  configuration with no flat equivalent.
