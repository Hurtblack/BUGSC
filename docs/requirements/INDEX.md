# Requirements index

This directory records stable, externally observable SCMobiGlas behavior. Requirements should describe what remains true when internal classes, UI wiring, or data-source implementations change.

## Current requirements

| Area | Document | Status |
|---|---|---|
| Navigation and product surface | [product-behavior.md](product-behavior.md) | Current baseline |
| Distribution, privacy, and assisted actions | [distribution-and-safety.md](distribution-and-safety.md) | Current baseline |
| Online query eligibility, limits, and fallback | [online-query-availability.md](online-query-availability.md) | Current baseline |
| Account diagnostics and support export | [account-diagnostics.md](account-diagnostics.md) | Current baseline |

## Authoring rules

- Add or update requirements when user-visible behavior, external contracts, compatibility, privacy/security, data lifecycle, or distribution behavior changes.
- Do not put class names, wiring steps, test helpers, or temporary implementation plans here.
- Put one-change proposals, designs, tasks, and verification in `openspec/changes/<change>/` when using OpenSpec, or in `docs/changes/<change>/` for a lightweight change record.
- Put long-lived architecture decisions in `docs/adr/`.
- Link the related change or ADR when that improves traceability; do not duplicate their contents.
- Mark uncertain claims as `待确认` instead of guessing.
