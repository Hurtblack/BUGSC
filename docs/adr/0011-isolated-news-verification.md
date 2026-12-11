---
title: Isolated news verification
description: Keep user operated webpage verification separate from article rendering, account sessions and native API success.
area: [clients, news, networking, security]
terms: [WebKit, verification, browser data, request ownership]
status: accepted
---

# Isolated news verification

## Context

The anonymous news source can return a browser challenge instead of API data. An explicit response marker identifies that requirement but does not establish that verification succeeded. Ordinary article reading already uses non-executable source blocks under [ADR0010](0010-structured-news-source-content.md). Native news transport remains anonymous under [ADR0008](0008-isolated-service-http-sessions.md).

Webpage navigation, browser cookies and native API requests have different lifetimes. A webpage can finish loading while still asking the user to complete a challenge. A delayed callback can also belong to an older failure with the same query and page as a newer failure.

## Decision

Open a verification page only after an explicit user action for a current news verification failure. Bind that opening to the actual failure instance and its original query, page and operation. Repeated openings create distinct attempts. Cancellation, leaving News, submitting another feed action, retrying or disposing the host invalidates the old attempt before releasing its resources. A delayed status, close or retry cannot act on a replacement attempt.

On iOS, give each attempt its own WebKit view and a newly created nonpersistent website data store. The attempt owns the browser and delegate lifetime; composition containers do not create another browser for the same attempt. Closing clears delegates, stops loading and releases the view. Do not export or persist browser cookies, import account sessions, mutate process-global cookie handling or clear the unrelated native news transport when closing a webpage. Desktop opens the fixed news source through the system browser and reports only the actual system-open result.

Restrict top-level navigation actions and final responses to the exact news HTTPS origin and default HTTPS port, without user information. Reject new windows, custom schemes, downloads and attachment responses. Keep normal platform certificate validation. Embedded frames and subresources follow WebKit's ordinary handling; the top-level policy is not an interception or first-party-only network guarantee. A controlled loopback origin may be selected by the existing DEBUG acceptance host using only a validated port, independently of the production origin.

Webpage loading and system-browser acceptance are display states, never verification success. The user explicitly requests a retry. Consume the current attempt once, then retry only if its captured failure remains current. Publish restored news only after the existing API response, page-information and required default-cache commit conditions succeed. No callback automatically retries, solves a production challenge or marks the source available.

## Rationale and alternatives

A separate browser lifetime preserves the non-executable reader and account isolation. Copying clearance cookies into Foundation or an account scope would add an unverified cross-client credential transfer. It is excluded from this decision. Reusing the article's arbitrary original URL as a verification target would also expand the allowed origin without source evidence.

WebKit's [nonpersistent data store](https://developer.apple.com/documentation/webkit/wkwebsitedatastore/nonpersistent()) creates a new store for website data held in memory. Its [navigation delegate](https://developer.apple.com/documentation/webkit/wknavigationdelegate) reports navigation progress and policy decisions, rather than native API availability. Cloudflare documents [visitor/device-bound clearance](https://developers.cloudflare.com/cloudflare-challenges/concepts/clearance/) and [limited embedded-browser support](https://developers.cloudflare.com/cloudflare-challenges/reference/supported-browsers/). These contracts do not establish that a browser interaction will authorize a separate native client.

## Consequences

Tests must distinguish page loading, user retry and successful feed publication. Controlled WebKit pages can verify navigation, resource release, same-attempt continuity and new-attempt data isolation, but cannot prove production challenge completion. Actual source acceptance and any required user interaction remain separate evidence. If the source does not support this native workflow, another supported service contract or source configuration is needed; the application must retain its prior snapshot and report the actual failure.

Implementation and runtime evidence are tracked in the [migration verification record](../changes/2026-09-28-ios-migration/verification.md).
