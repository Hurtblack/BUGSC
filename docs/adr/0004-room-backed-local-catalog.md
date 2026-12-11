---
title: Use Room as the Android runtime index for packaged catalogs
description: Large packaged ship, component, blueprint, and mission datasets are imported into a rebuildable Room index outside the main thread.
area: [android, data, performance]
terms: [Room, local catalog, packaged data]
status: accepted
---

# Use Room as the Android runtime index for packaged catalogs

## Context

Android ships static ship-fit, blueprint, mission, translation, and relationship data as JSON assets. Several of these datasets are multiple megabytes. Process-local JSON caches avoid repeated work within one process, but every cold process still has to parse large documents before list and search screens become ready.

The packaged snapshots and optional downloaded replacements are source data, while the structures required by lists and searches are smaller and stable enough to index. Online catalog responses have separate availability and caching rules and must not be confused with the packaged local catalog, but keeping their durable cache in unrelated per-record files would duplicate persistence and migration mechanisms.

## Decision

- Android uses one Room database as the runtime index for packaged ship, ship-component, blueprint, and mission catalogs.
- Ship slots and the global component catalog remain normalized separately. Existing type/size compatibility rules relate them at query time instead of duplicating a component list for every ship.
- Database construction and refresh run outside the main thread and begin during application startup.
- List and search queries use lightweight indexed columns; full blueprint and mission payloads are read only for a selected detail.
- Each dataset has an independent source signature. An application update or downloaded source-file change invalidates and transactionally rebuilds only the affected tables.
- JSON assets and downloaded JSON remain import and fallback formats. Room is a rebuildable derivative, not the sole durable source.
- Successful online ship details are upserted into a separate Room cache table. They never overwrite packaged catalog rows; a later successful response for the same stable ID replaces the older cached payload.
- Existing per-ship file cache entries are migrated lazily when read. A Room write failure retains the file fallback.
- The derived database is excluded from backup and device transfer.
- Full and OSS distributions use the same local database schema; protected online adapters remain outside the public source boundary.

## Rationale

This removes multi-megabyte JSON parsing from repeated cold-screen entry while preserving offline availability and the existing data-generation/update workflow. A shared database avoids separate caches with conflicting invalidation rules. Lightweight projections prevent Room from loading detail payloads for list rendering.

## Rejected alternatives

- Keeping only process-local JSON objects still repeats parsing after every process restart.
- Storing one whole JSON document as a database blob changes its container but not its parsing cost.
- Eagerly materializing every full detail for every list query wastes memory and I/O.
- Treating Room as the only copy would make a corrupt or incompatible cache disable offline fallback.

## Consequences

- The first run after install or data update performs a background import and uses more temporary CPU and storage.
- Subsequent cold processes can read indexed summaries without parsing the source documents.
- Schema changes require a database version change; destructive recreation is acceptable because the database contains no user-authored data.
- Dataset refresh code must invalidate the matching Room tables as well as process memory caches.
- Online-cache records are refreshed when an online detail request succeeds. Process memory has a bounded freshness window so a long-running process eventually retries on an explicit query; this decision does not introduce background polling.
