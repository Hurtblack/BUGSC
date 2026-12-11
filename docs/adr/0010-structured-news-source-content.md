---
title: Structured news source content
description: Retain source fragments and project them into bounded, non-executable reader blocks.
area: [clients, news, security, storage]
terms: [HTML, article reader, source content, cache compatibility]
status: accepted
---

# Structured news source content

## Context

The public news model retains a summary and up to eight card images, then discards the source description and ordered detail fragments. Those derived fields cannot reconstruct the supplied article content. Android opens the original article externally; an in-app reader is an additional client capability, and the source fields do not prove that the upstream service supplied the entire original article.

## Decision

Retain the original description and ordered detail strings as optional source content in the shared model and first-page cache. Old records remain readable as summaries. Cache raw source fields rather than a permanent rendering projection, so parser changes can reinterpret them without inventing missing content or rewriting original article links.

Project source content into bounded text, heading and image blocks for a Compose reader. Preserve source order, text and repeated image positions; keep the existing card summary and eight-image limit separate from the reader. Content labels distinguish supplied details, a description or legacy summary, and absent displayable content. They do not assert article completeness.

The reader does not execute source HTML. Active elements, forms, frames, scripts, styles and navigation side effects are excluded from the projection. Resource requests remain explicit platform operations under the news session boundary. Interactive webpage verification has its own origin and session concerns and remains outside this reader decision.

Use an application-owned projection wrapper around the pinned Ksoup 0.6.0 HTML events and entities packages. Disable the tokenizer's entity decoding and decode allowed text/attributes once through the entities wrapper, preserving complete Unicode results and handling malformed entities locally. Keep parser-specific types out of the news model. Parse away from the UI thread with input, nesting and output-work limits and cancellation checks; the library is not a sanitizer or a coroutine cancellation boundary.

## Rationale

Structured Compose content uses the existing cross-platform UI and anonymous image transport. A general WebView reader would add executable content, cookie ownership and navigation policy to ordinary reading. The small event parser avoids maintaining another HTML tokenizer; the wrapper retains control of rendering, safety and resource use.

The [pinned release](https://github.com/MohamedRejeb/Ksoup/releases/tag/v0.6.0) publishes JVM and iOS artifacts under Apache-2.0. Its [tokenizer](https://github.com/MohamedRejeb/Ksoup/blob/v0.6.0/ksoup-html/src/commonMain/kotlin/com/mohamedrejeb/ksoup/html/tokenizer/KsoupTokenizer.kt) motivates the explicit entity-decoding wrapper. Published targets do not replace this project's Kotlin/Native build and runtime verification.

## Consequences

The shared model gains optional source fields and the build gains two small parser modules. Old cache and summary-only records retain their available information. The application must test malformed markup, inactive subtrees, Unicode entities, long content, ordering, cache size failures and cancellation on JVM and Native. Image loading, previews, reading-position restoration and actual system-open callbacks need their own platform and UI evidence.

This follows [ADR0005](0005-shared-ui-platform-adapters.md) and [ADR0008](0008-isolated-service-http-sessions.md).

Interactive news verification is separately governed by [ADR0011](0011-isolated-news-verification.md).
