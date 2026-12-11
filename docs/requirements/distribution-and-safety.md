---
title: Distribution and safety boundaries
description: Stable behavior separating public and full builds and protecting sensitive user actions.
area: [distribution, privacy, market, ai]
terms: [OSS build, Full build, MobiGuide, SCM]
---

# Distribution and safety boundaries

## Public and full distributions

- The OSS build must compile and provide its supported local capabilities without private service implementations.
- Protected or third-party online integrations must remain behind public interfaces or data-source contracts.
- Private endpoints, credentials, and protected protocol implementations must not be committed to public source sets or public documentation.
- A disabled integration must present an unavailable/disabled state rather than pretending that an online operation succeeded.

## Credentials and sessions

- API keys, passwords, cookies, tokens, signing credentials, and private service configuration must not be embedded in source or committed documentation.
- Passwords must not be persisted as ordinary application data.
- Authentication state and secure credentials must use the appropriate platform boundary; signing out must clear the corresponding retained session data.
- User-exportable diagnostics must remain local until the user explicitly shares them, must use short-lived retention, and must exclude account input, credentials, session values, complete response bodies, and private integration addresses.

## iOS HTTP sessions

- Generic HTTP requests SHALL use explicit, isolated service sessions for official RSI accounts, SCM accounts, anonymous catalogs, news and user-configured models. News and model requests SHALL not automatically receive account cookies. Runtime cookie state SHALL remain in memory and SHALL not change process-global cookie handling.
- Cookie inspection SHALL use the requested host/path and the same selection rules as sending. A cookie scoped to `/account` SHALL not match `/accounting`. Clearing a service session SHALL preserve unrelated sessions and prevent a request still being prepared, including a POST convenience call, from joining the replacement session.
- Responses SHALL be limited to 8 MiB while data arrives, independently of declared length. Generic requests SHALL have a complete-request deadline of 30 seconds by default, with 60 seconds for the existing model request path. Navigation and parent cancellation SHALL propagate and stop outstanding I/O; the request's own timeout SHALL remain distinguishable from cancellation.
- Generic HTTP clients SHALL not automatically follow redirects. Account/catalog requests SHALL require HTTPS with platform certificate validation; existing explicitly configured model HTTP/HTTPS addresses SHALL remain compatible. A non-HTTP result SHALL be a failure, while actual HTTP statuses SHALL remain observable.
- Request failures SHALL expose safe categories without URLs, credentials, headers or response bodies. Completion or cancellation of one request SHALL not hold a shared session lock while executing its caller's continuation.

These transport guarantees do not imply that a private provider is installed or that a real account operation has succeeded. Dedicated WB, timer and ship-image adapters retain their independent contracts.

## iOS account state

- RSI and SCM SHALL have independent account state shared by the application's account entry points. Changing tabs, changing the responsive layout or recreating a host within the same process SHALL not create competing session writers. Passwords and verification input SHALL remain temporary page input and SHALL not be persisted or copied to another account entry point.
- Signing out or replacing an account SHALL immediately invalidate that account's pending work and HTTP session. An obsolete login, challenge, inventory page, restore, failure or loading completion SHALL not restore the old account, start another inventory request or save obsolete credentials. Unrelated account state SHALL remain independent.
- Credential operations SHALL retain their ordering beyond a page's lifetime. An already-started save SHALL finish before a later clear or replacement save; obsolete queued saves SHALL not run after the replacement. A failed clear SHALL remain retryable across host recreation and SHALL not become a restore of the session being removed.
- Retained sessions SHALL use iOS Keychain. Hosts without a supported secure backend SHALL report unavailability without a reversible-encoding fallback. Missing entries, corrupt session data and read/write/delete failures SHALL remain distinguishable; a failed save or clear SHALL not be reported as persistently complete.
- Restore SHALL reject invalid UTF-8 and invalid required session field types while accepting valid historical records that omit optional fields. A legacy session SHALL be removed only after its validated replacement has been securely written and read back; another invalid or unrelated secure entry SHALL not cause the recoverable legacy value to be deleted. Sensitive values SHALL not appear in command arguments, environment variables or logs.
- Default public capabilities SHALL expose protected SCM account and anonymous catalog services as unavailable. The public default SHALL not restore an SCM session, make protected requests or display a usable SCM login form. Official public RSI account access SHALL remain independent; enabling a supplied provider SHALL require explicit host assembly.
- Optional market, warehouse, transaction, message and account-workflow providers SHALL also remain absent in the default public assembly. Public DTOs, pages and controlled acceptance fixtures SHALL not imply that a private provider is installed or that a real business operation has been verified.

## AI-assisted operations

- MobiGuide may query tools and prepare an SCM order draft, but the user must explicitly confirm any real submission.
- Destructive market actions require explicit confirmation and sufficient identifiers.
- Model output must not be presented as a tool result. When data is unavailable or a tool fails, the application must communicate the limitation rather than inventing current market or account data.
- On iOS, private account tool facts SHALL be provided to the selected model only under explicit permission for that round. Changing or signing out of either account SHALL revoke it even if an equal session value is later restored. Credentials, passwords, email/contact fields, private media addresses and unfiltered service bodies SHALL not be appended to tool results. Private rounds and derived answers SHALL not enter persisted chat history as full text.
