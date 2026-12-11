---
title: Application account session ownership
description: Keep account operation generations and credential writes outside page lifetimes and enable protected services through explicit capabilities.
area: [clients, authentication, security, distribution]
terms: [account sessions, generations, credentials, capabilities]
status: accepted
---

# Application account session ownership

## Context

The desktop/iOS profile page starts login, challenge and inventory work from page-local state. Its callbacks can publish a previously captured session after logout or account replacement, and a logged-in Boolean cannot distinguish two different accounts. Local session changes also write credentials directly, without an application-level ordering boundary.

The transport now isolates service generations, but a response may already have left the transport when the account changes. Protected providers and their installation status must remain separate from public account models and local features. Existing legacy service code is user work and requires a reversible migration rather than deletion.

## Decision

Keep one application account owner shared by both profile entry points and responsive layouts. RSI and SCM have independent account generations and operation sequences. Starting an incompatible operation, replacing an account or beginning logout invalidates old work before another result can publish. Validate the operation again before challenge changes, additional inventory pages, errors, final loading states and credential persistence.

Serialize credential operations beyond page lifetimes. An already-started save must finish before a subsequent clear or replacement write, and an obsolete queued save must not run after the new account's write. A page leaving the composition cannot release a physical credential write into a later account operation. A recreated host must retain the owner or coordinate the old writer before restoring.

Logout immediately invalidates local work and the corresponding transport generation. Remote logout is best effort using the old session's context; it must not reopen a replacement cookie jar. Report a credential-clear failure and allow retry rather than reporting a persistently completed logout.

Keep missing credentials distinct from corrupt data, unavailable storage and failed reads/writes/deletes. Use iOS Keychain, macOS Keychain and the existing Windows CurrentUser DPAPI boundary. A reversible encoding in ordinary preferences is not encryption. Migrate a legacy value only after secure persistence and readback succeed, and preserve the old value on failure. Unsupported hosts fail closed without an insecure fallback. Do not put sensitive values in process arguments, logs or raw user-facing errors.

Represent protected SCM authentication and anonymous catalog access through independently injectable capabilities. The public default is explicitly unavailable with no protected login form, request or session restore. Official public RSI functionality remains independent. A supplied service can be tested with controlled fixtures, while actual full assembly still requires its known package interfaces and platform targets.

## Rationale

Transport cancellation alone cannot stop a completed response from reviving account state. Application ownership and ordered persistence give one place to reject stale results and preserve the final clear or replacement. Explicit capabilities prevent disabled integrations from looking successful.

## Consequences

Authentication state and storage failure handling move out of page callbacks. Platform credential adapters need tests for actual errors and safe process boundaries. Default unavailable providers do not prove that legacy protected source or artifacts have been physically isolated; that migration and real full-package assembly remain explicit change tasks.

The macOS adapter invokes Security.framework through the system JavaScript runtime with its script and value on standard input. It uses atomic item updates and readback, without an extra helper binary or build dependency. The earlier interactive `security` command was rejected after a long-session fixture exposed its [4096-byte input buffer](https://github.com/apple-oss-distributions/Security/blob/main/SecurityTool/macOS/security.c). Windows invokes PowerShell by a validated absolute system path, so current-directory or PATH lookup cannot select a replacement process to receive credentials.

This complements [ADR0005](0005-shared-ui-platform-adapters.md) and [ADR0008](0008-isolated-service-http-sessions.md).
