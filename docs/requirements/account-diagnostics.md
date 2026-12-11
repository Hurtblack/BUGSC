---
title: Account diagnostics and support export
description: Safe local diagnostics for account-related online flows and RSI hangar failures.
area: [account, diagnostics, privacy]
terms: [RSI, SCM, diagnostic log]
---

# Account diagnostics and support export

## Local retention and export

- Android SHALL keep diagnostic events for account-related online flows locally on the device and SHALL NOT upload them as part of diagnostics.
- iOS SHALL also retain local account transport diagnostics and expose explicit export from Profile. Their records SHALL use closed service, operation-stage, outcome and error categories, with a valid HTTP status when available. Unavailable network metadata SHALL remain unknown rather than be inferred. Stored records and export metadata SHALL be validated and reconstructed from permitted fields; arbitrary stored values SHALL not enter exported diagnostics.
- Diagnostic events SHALL be retained only for the current local calendar day. On the next application launch, files from earlier dates SHALL be removed.
- The Android and iOS Profile areas SHALL let the user export the current day's diagnostic log through the system share interface.
- Exported diagnostics SHALL identify the application version, distribution, platform, network category, operation stage, outcome, safe error code, and upstream request identifier when available.
- Diagnostic storage and export SHALL NOT contain account input, email addresses, passwords, verification codes, Cookie or authorization values, tokens, CSRF values, complete response bodies, or private service addresses.
- iOS export SHALL open the system share sheet. Opening the sheet SHALL imply that another application received or uploaded the log. Logs SHALL remain bounded and retain only the current local day.

## RSI hangar failure behavior

- An RSI Access Denied document returned with a successful HTTP status SHALL be reported as an upstream access denial, not as an expired login or a generic HTML parse error.
- Access denial guidance SHALL suggest checking the current network, VPN, proxy, or private DNS without claiming that reauthentication will fix the problem.
- A failed refresh SHALL preserve any previously usable local hangar cache.
- iOS SHALL publish a replacement inventory only after reaching the end of a complete refresh. A failed later page, an unfinished pagination limit or a continuing page without new items SHALL preserve the previously committed inventory and login state. Retrying SHALL start from the first page.
- iOS SHALL reject an unrecognized response or a pledge row without a usable identity rather than publish an empty or partial inventory. Marker text in JSON, comments, scripts or templates SHALL not establish a valid pledge row. Inventory failures SHALL expose safe error categories without response bodies and SHALL not clear credentials or infer that the user must sign in again.

Related change: [2026-09-03 login diagnostics and mission filters](../changes/2026-09-03-login-diagnostics-and-mission-filters/requirements-clarification.md).

Related migration: [2026-09-28 iOS migration](../changes/2026-09-28-ios-migration/phase-3-5-execution.md).
