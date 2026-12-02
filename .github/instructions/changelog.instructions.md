---
applyTo: "CHANGELOG.md"
---

# Changelog entries

- Outside release preparation, add a hand-written entry in `Unreleased` for deprecations and
  breaking changes only, as specified in [CONTRIBUTING.md](../../CONTRIBUTING.md). This includes
  deprecations of settings and instrumentation enablement aliases. Leave other changes to the
  generated changelog.
- Put breaking changes under the appropriate stable or non-stable heading in `Unreleased`.
- Keep entries short. For deprecations, name the deprecated interface and its replacement without
  repeating removal timing or obvious migration steps.
- Describe the behavior users get in the release. Omit preview flags used to stage the change
  unless users need to know that the release changes or removes a flag's effect.
- Omit unchanged behavior.
- If a migration applies only to a particular API, configuration form, or deployment mode, say
  which one.
- Check the flat-property readers for the affected release and deployment. Reserve
  `Rename <old flat property> to <new flat property>.` for name-only changes that remove the old
  name without prior deprecation. State that a previously deprecated alias was removed and give
  its replacement, if any. Use `Deprecate <old flat property> in favor of <new flat property>.`
  when the old name stays supported as a deprecated alias. Describe any required migration beyond
  changing the name.
- Omit YAML key renames that only repeat a flat property rename. Include YAML details when they
  describe different behavior, a distinct migration, or configuration with no flat equivalent.
