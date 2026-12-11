---
name: maintain-project-requirements
description: Create, update, or audit SCMobiGlas long-term requirements when user-visible behavior, external contracts, compatibility, privacy, data lifecycle, or OSS/full distribution behavior changes.
---

# Maintain project requirements

1. Read `docs/requirements/INDEX.md` and `docs/agents/artifact-boundaries.md`.
2. Compare the requested or implemented behavior with the related requirement, code, tests, and change record.
3. Update the smallest relevant requirement with externally observable SHALL-style behavior or clear invariants; exclude class names and implementation sequencing.
4. Link the related change or ADR when helpful, without copying their detail.
5. Update the requirements index when adding, renaming, superseding, or removing a requirement.
6. If behavior is unchanged, do not edit requirements merely to satisfy the Hook; report the audit conclusion and evidence instead.
