---
name: maintain-project-adr
description: Create, revise, supersede, or review a SCMobiGlas ADR when a long-lived architecture choice affects modules, platform boundaries, data sources, security, or distribution.
---

# Maintain a project ADR

1. Read the related context, stable requirements, existing ADRs, and current change design.
2. Confirm the decision is long-lived; keep one-change implementation details in the change artifact.
3. Use `docs/adr/README.md` and the next sequential ADR filename.
4. Record context, decision, rationale, rejected alternatives when known, and positive/negative consequences.
5. Never encode private endpoints, credentials, or protected implementation details.
6. When replacing a decision, mark the old ADR superseded and link both directions instead of silently rewriting history.
