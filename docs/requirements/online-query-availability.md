---
title: Online query availability and fallback
description: How public online catalog queries use anonymous SCAPI access and fall back when unavailable.
area: [data, distribution, privacy]
terms: [SCAPI, SCM, Full build, OSS build]
---

# Online query availability and fallback

## Eligibility

- Online catalog queries SHALL NOT require SCM or RSI sign-in.
- A distribution that includes the online integration SHALL use SCAPI's public client authentication
  flow for user-triggered catalog queries.
- The OSS build SHALL remain usable with local data and SHALL report the online integration as unavailable.

## Anonymous quota

- Anonymous capacity is governed by SCAPI's shared public IP window. The application SHALL NOT present
  that shared allowance as an account-specific or device-specific limit.
- Search limits, short-lived detail caching, and user-triggered-only access SHALL reduce unnecessary Cost.
- A short-lived detail-cache hit SHALL NOT contact the online service.

## Failure behavior

- Anonymous quota exhaustion SHALL tell the user “请登录 SCM 账号获取更多查询额度，或 30 分钟后再试”.
- Quota exhaustion while signed in to SCM SHALL instead tell the user “查询额度已用尽，请稍后再试”, since prompting a signed-in user to log in is noise.
- Upstream unavailability and recoverable network failures SHALL tell the user “服务器正忙，请稍后再试”.
- Every recoverable online failure SHALL preserve usable local results. Local fallback data SHALL
  retain its local source label and SHALL NOT be presented as live SCAPI data.
- One user-initiated query round SHALL present at most one online-failure message.

## Successful detail caching

- A successfully retrieved online ship detail SHALL be normalized, supplemented with compatible packaged static data when fields are missing, and persisted by stable ship identity for later offline use.
- A later successful online query SHALL replace the corresponding cached normalized detail. Cache reads SHALL be labeled as cached online data rather than live data.
- Persisted detail data SHALL remain backward compatible when new optional display fields are added; an unreadable or incompatible entry SHALL fail independently without disabling packaged local fallback.

## iOS normalized catalog supplements

- Supplied catalog services SHALL be invoked only by an explicit online query or detail action; an unavailable provider, empty input or cache restoration SHALL issue no protected request.
- Ship results SHALL preserve authoritative online fields, exact store cents and locked source equipment while allowing only compatible missing static fields to be supplemented from the same stable local identity. Local fitting SHALL remain a separately identified local configuration.
- Blueprints, mining, missions and Wikelo MAY display normalized, plain-text online documents separately from packaged records. Online supplements SHALL not replace packaged recipe curves, mineral probabilities or local exchange calculations. An entry without a supplied detail SHALL say so rather than inventing a complete document.
- A query for these document kinds SHALL fetch at most three results. A local detail MAY show an already retrieved online supplement only when its resource and stable identity match uniquely, or its explicit Chinese/English entity names identify exactly one packaged entity. A presentation title, substring match or ambiguous name SHALL NOT establish identity; identity candidates SHALL use the same complete alias set for every entity. Showing this supplement SHALL issue no additional request and SHALL retain its source and retrieval time.
- Successful bounded documents and ship records SHALL support independent atomic caching and accurate cached labels. Failed reads/writes SHALL preserve usable prior data and disclose unavailable storage. Restoring a cache SHALL not trigger an online request. A malformed identity, source or over-budget document SHALL not become online evidence.
- Query changes, navigation and replacement hosts SHALL cancel only the operation owned by that page lease; an obsolete page SHALL not cancel a newer host's query. Online result expansion SHALL preserve access to local controls in narrow and landscape layouts.

## Credential and distribution boundary

- The SCAPI partner API Key, issued identity, and identity token SHALL NOT appear in Android source,
  build configuration, APK contents, logs, or committed documentation.
- Anonymous session cookies, tickets, nonce, and sequence SHALL remain inside the private full
  implementation and SHALL be short-lived runtime state rather than partner credentials.
- The anonymous analytics Worker SHALL remain separate and SHALL NOT receive SCM identity or proxy SCAPI.

Related: [ADR 0003](../adr/0003-public-anonymous-scapi-queries.md).
