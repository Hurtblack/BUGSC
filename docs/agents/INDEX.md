# AI documentation router

Read only the rows relevant to the task.

| Task | Read first | Then read when relevant |
|---|---|---|
| Understand the project | `docs/context/project-background.md` | `docs/context/glossary.md`, `README.md` |
| Answer about current behavior | `docs/requirements/INDEX.md` and the linked requirement | Related code and tests |
| Analyze a new requirement | Context, related requirements, `requirements-clarification.md` | Related OpenSpec change, ADR, implementation |
| Fix a local bug | Related code and tests | Requirements only if observable behavior may change |
| Design architecture | Context and related requirements | `docs/adr/`, related change/design docs |
| Maintain requirements | `docs/requirements/INDEX.md`, `artifact-boundaries.md` | Related change and ADR |
| Review before merge | Current diff and `pre-merge-review.md` | Directly constraining requirements and ADRs |

## Existing document systems

- `docs/requirements/` is the stable behavior source of truth.
- `openspec/changes/` remains the structured lifecycle for existing and future larger changes. Its proposal/design/tasks/specs are change-scoped until stable behavior is synchronized into `docs/requirements/`.
- `docs/superpowers/specs/` and `docs/superpowers/plans/` are historical design/plan records. Verify them against current code and requirements before relying on them.
- Other `docs/*.md` files are focused policies, audits, integration notes, or migration plans. They remain in place and should be read only for related work.
