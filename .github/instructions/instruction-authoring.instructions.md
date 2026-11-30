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
- State each requirement once. Make the smallest wording change that addresses the case.
  Prefer a short qualifier for a plausible edge case. Add an example only when the rule remains
  hard to apply without one. Before adding a paragraph or standalone rule, explain in the PR
  description why a shorter edit would not suffice. Keep case-specific evidence in the PR
  description, not the rule.
- Use sections for guidance that needs more space or applies to several rules. For example,
  `Validation` can group checks with several steps.
- Each requirement that can be violated and fixed independently has its own top-level `-` bullet.
- Keep a rule's conditions, exceptions, rationale, and examples in the same bullet so it makes
  sense on its own. Indent continuation paragraphs, nested lists, tables, and code fences by two
  spaces.
- Use headings to group related rules. State each rule's conditions in the bullet itself.
- If a file needs a scope note, put it in one plain paragraph immediately below the `#` title,
  without a separate heading. Use the note to say where the file's rules apply, not to state
  individual requirements.
