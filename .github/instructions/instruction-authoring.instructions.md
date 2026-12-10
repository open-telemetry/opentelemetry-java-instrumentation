---
applyTo: ".github/copilot-instructions.md,.github/instructions/**/*.instructions.md"
---

# Writing repository instructions

- State what must be true of the code, tests, configuration, or documentation. That includes
  compatibility guarantees across releases. Most rules don't need steps. Include a short step in
  the same bullet only if it gives the reader a non-obvious way to meet or check the rule.
- Base new rules and substantive rule changes on a concrete case where the existing guidance
  is missing, ambiguous, or leads to the wrong result. In the PR description for the instruction
  change, cite the concrete example and explain what someone following the new guidance would
  do differently in that case.
- State each requirement once. Prefer a short qualifier over a new paragraph or rule.
  Add examples only when needed to make the rule clear.
- Do not restate requirements enforced by pull request CI. If CI checks only part of a requirement,
  document only what can still be wrong when the checks pass.
- Use sections for guidance that needs more space or applies to several rules. For example,
  `Validation` can group checks with several steps.
- Each requirement that can be violated and fixed independently has its own top-level `-` bullet.
- Keep a rule's conditions, exceptions, rationale, and examples in the same bullet so it makes
  sense on its own. Indent continuation paragraphs, nested lists, tables, and code fences by two
  spaces.
- Use headings to group related rules.
- If a file needs a scope note, put it in one plain paragraph immediately below the `#` title,
  without a separate heading. Use the note to say where the file's rules apply, not to state
  individual requirements.
