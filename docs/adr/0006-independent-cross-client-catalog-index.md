---
title: Independent SQLite catalog indexes for desktop and iOS
description: Desktop and iOS use a rebuildable SQLite derivative without coupling their schema or user data to Android Room.
area: [clients, data, performance]
terms: [SQLite, local catalog, packaged data]
status: accepted
---

# Independent SQLite catalog indexes for desktop and iOS

## Context

[ADR 0004](0004-room-backed-local-catalog.md) defines Android's released Room index and separate online-response cache. The desktop/iOS client has equivalent shared blueprint and mission rules but still parses full packaged documents on page entry. Large ship and component catalogs also need a durable index before their complete query and loadout pages can be enabled.

The approved migration preserves Android Room. Desktop and iOS require their own platform storage adapter, consistent with [ADR 0005](0005-shared-ui-platform-adapters.md), while sharing source interpretation and domain results. A rebuildable index must not become the storage owner of favorites, submissions, timer settings, loadout presets, credentials or online snapshots.

## Decision

- Keep Android's Room schema, migration and online-cache behavior independent.
- Use AndroidX `BundledSQLiteDriver` for the desktop/iOS catalog adapter, with platform-specific cache paths. Keep platform APIs out of shared domain models.
- Persist ship summaries and ordered slots, a separate component catalog, and blueprint/mission summaries with details read by stable key. Do not store a component catalog inside every ship or parse complete source documents for ordinary cold list reads.
- Generate small packaged source fingerprints during the build. Each domain also has an import-rule version; a cold process compares this metadata before reading summaries.
- Import outside the UI thread. Serialize writes, give each operation exclusive ownership of its connection, recheck the signature inside a transaction, and publish the new signature with its rows atomically. Cancellation and failed rebuilds must not publish partial data or admit stale rows as current.
- Treat JSON as import and offline fallback data. Index failures may fall back to the current source without discarding unrelated domains or user data.
- Keep the derived database in an isolated cache location. Only its own files may be recreated; user-authored data, credentials and online caches remain in their existing stores.

## Rationale

This provides durable summary/detail separation without making the Android release depend on a cross-client database migration. Shared import rules keep local results equivalent; the index changes startup and read cost rather than source authority.

Dependency versions remain implementation choices constrained by the existing target matrix. The initial change pins 2.6.2: its [published metadata](https://dl.google.com/dl/android/maven2/androidx/sqlite/sqlite-bundled/2.6.2/sqlite-bundled-2.6.2.module) includes JVM, iOS ARM64, simulator ARM64 and iOS x64. The newer 2.7.1 metadata omits iOS x64; this decision does not remove a project target or upgrade Kotlin/Compose to accommodate a driver.

## Rejected alternatives

- Process-only JSON caches repeat full parsing in every cold process.
- Putting one complete source document in a database blob leaves the list-parsing cost intact.
- Sharing Android's released database schema couples independent platform migrations and fallback behavior.
- Treating the derivative as the sole source would make an index failure disable local features.

## Consequences

First import and affected-domain rebuilds need temporary CPU, memory and disk space. Schema and import-rule changes require explicit versioning and failure tests. Native driver loading and final iOS host linking require actual verification; metadata support alone is insufficient. Implementation and per-target evidence are tracked in the migration change plan.
