---
title: Isolated service HTTP sessions
description: Keep cross-client service cookies, cancellation and bounded HTTP responses inside explicit platform session scopes.
area: [clients, networking, security, distribution]
terms: [HTTP, cookies, cancellation, service scopes]
status: accepted
---

# Isolated service HTTP sessions

## Context

The desktop/iOS generic HTTP adapters use a shared Foundation session or a process-wide JVM cookie handler. Official account requests, SCM requests, public news and user-configured model requests currently share these generic entry points. Cookie export without an origin cannot safely distinguish services or identically named cookies. Whole-response buffering and blocking reads also do not provide an enforceable streaming size bound or complete-request deadline.

WB, timer synchronization and ship images already have independent platform adapters. Android keeps its released service and distribution boundaries. Full service availability and real account acceptance are separate from the generic HTTP mechanism.

## Decision

Give each cross-client service an explicit transport scope. Official RSI accounts, SCM accounts, anonymous catalogs, news and model requests do not share cookie state. Account/catalog cookie jars remain in memory and belong to their scope generation; news and model requests do not automatically receive account cookies. Read cookies only for a confirmed request origin/path, and clear one scope without changing the others. Cookie path matching must respect path-segment boundaries: `/account` may match `/account/child`, but not `/accounting`. Sending and inspecting cookies must use the same selection rules.

Use platform-owned clients and cancellation handles, not global HTTP session or cookie-handler mutation. Bind the scope before request preparation, including preparation performed by convenience wrappers, then recheck ownership when registering network work. Scope replacement cancels outstanding work and leaves old callbacks and cookie jars unable to mutate the new generation. Registry locks protect state only; resume or cancel caller continuations after releasing them. Callers must also guard business-state publication against obsolete account operations.

Bound responses while receiving data, including absent or misleading lengths. The generic maximum is 8 MiB and the complete-request deadline defaults to 30 seconds, with 60 seconds for the existing model request path. An internal test policy may use smaller limits and loopback fixtures; it does not weaken production account transport. Explicit cancellation propagates, while an adapter's own deadline produces an observable timeout failure.

Do not automatically follow redirects. Preserve the real redirect status or a typed failure so a service can later handle confirmed destinations explicitly. Never forward credentials to an unconfirmed redirect target. Account transports require HTTPS and retain platform certificate validation. Existing explicitly configured model HTTP/HTTPS addresses remain compatible.

Report transport failures by safe category without exposing request URLs, credentials, headers or response bodies. A non-HTTP result is a failure rather than a successful empty response.

## Rationale

Explicit scopes remove reliance on URL guessing and process-global state. Streaming bounds and actual cancellation constrain resource use and prevent abandoned requests from continuing indefinitely. Rejecting implicit redirects makes credential forwarding reviewable. The existing dedicated anonymous adapters remain independent.

## Consequences

Every generic call site must choose its service explicitly. A service that requires redirects needs a separately verified policy. Transport generation checks do not replace account-controller generation checks. Public disabled capability contracts and private full composition remain necessary; this decision neither supplies a private provider nor proves a real sign-in.

This complements [ADR0003](0003-public-anonymous-scapi-queries.md) and [ADR0005](0005-shared-ui-platform-adapters.md). It does not change Android Room, local catalogs or ordinary user storage.

## References

The platform choices were checked against Apple's [ephemeral session configuration](https://developer.apple.com/documentation/foundation/urlsessionconfiguration/ephemeral) and [redirect delegate contract](https://developer.apple.com/documentation/foundation/urlsessiontaskdelegate/urlsession(_:task:willperformhttpredirection:newrequest:completionhandler:)), plus [RFC 6265 path matching](https://www.rfc-editor.org/rfc/rfc6265#section-5.1.4). Local integration tests verify both platform implementations rather than assuming their cookie behavior is identical.
