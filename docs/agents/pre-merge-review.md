# Pre-merge review

Review the actual diff and report findings by severity before summarizing.

## Required checks

- Behavior matches the directly related requirement and change acceptance criteria.
- OSS builds do not acquire private endpoints, credentials, implementations, or false enabled states.
- Authentication, market, chat, and AI-assisted actions preserve confirmation, session clearing, and no-fabrication boundaries.
- Shared domain rules remain platform-neutral; platform APIs stay in adapters or platform source sets.
- New parsing, validation, state transitions, fallback, and error handling have focused regression coverage.
- UI changes consider loading, empty, error, narrow/wide layout, and platform-specific interaction where applicable.
- Data and schema changes consider compatibility, migration, rollback, and stale cache behavior.
- Logs, fixtures, documentation, and test output contain no secrets or private protocol material.
- Verification commands match the touched modules, and unverified host-specific behavior is stated explicitly.
- Requirements audit conclusion is present: either requirements were updated, or the diff preserves externally observable behavior.

Scripts and searches provide candidate evidence only; inspect context before calling a match a defect.
