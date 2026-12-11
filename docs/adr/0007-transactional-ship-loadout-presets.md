---
title: Transactional per-ship loadout presets
description: Keep interoperable ship presets as ordinary user data with conditional replacement and recoverable drafts.
area: [clients, storage, compatibility]
terms: [BUGFIT, loadouts, compare-and-set]
status: accepted
---

# Transactional per-ship loadout presets

## Context

The released Android client stores a complete BUGFIT:v1 code for each ship in shipfit_loadouts. The desktop/iOS fitting page initially has only session drafts. Reusing a rebuildable catalog would put user work at risk during cache replacement. Basic key/value settings do not provide the conditional replacement needed when an import preview or another editor observes an older saved record; desktop Preferences also cannot hold every supported preset value.

## Decision

Keep the released wire format and shared map-based codec/session rules. Persist presets outside catalog caches and credential stores through a per-ship contract supporting read and conditional replacement of an observed raw record. Import saves successfully before publishing its new active draft. Ordinary editing retains a distinct draft and saved snapshot so failure does not discard work or claim success.

Android retains its existing preference name, ship keys and encoded values, using observable commit results and restoring the previous memory-visible value on failure. iOS uses a dedicated ordinary preferences prefix with type checks and rollback. Desktop uses one SHA-256-named file per ship, a directory lock covering comparison/replacement and a temporary file in the same directory followed by atomic replacement. Unsupported or failed atomic replacement remains an error; it is not silently weakened into a partial overwrite.

Keep unknown historical IDs as data, independently of whether current catalogs recognize them. Import previews validate the active target, draft revision, saved baseline and current locked dependencies. Failed reads and damaged records require recovery or explicit confirmation, and never authorize an automatic template overwrite. Empty saved configurations and deletion are distinct operations.

Desktop/iOS keep active per-ship editors for the application session. Confirmed storage actions and their result snapshots belong to that owner rather than the currently visible page. Returning waits for the ship's pending action before comparing the retained baseline with storage. Initial page reads remain cancellable, while switching pages cannot discard the result of an already-started write or publish it into another ship's draft.

## Rationale

A common codec/session prevents platform-specific parsing and stale-import differences. Preserving Android keys allows existing presets to remain readable. Conditional replacement makes concurrent edits visible. A session owner closes the gap between a synchronous disk commit and cancellation of its former page observer. Separate ordinary storage preserves user data across catalog rebuilds without mixing it with account credentials. Desktop files avoid the value-size limit of Preferences; hashing names also prevents IDs from becoming filesystem paths.

## Consequences

Each platform needs storage-specific atomicity and failure tests. Android may automatically save explicit edits while desktop/iOS expose manual saving, but saved/unsaved state and import transaction rules remain common. Raw damaged records remain recoverable data rather than disposable cache. Exact JSON field ordering is not a wire guarantee. Platform runtime validation remains necessary; a common build alone is not a successful persistence test.

This complements [ADR0005](0005-shared-ui-platform-adapters.md) and [ADR0006](0006-independent-cross-client-catalog-index.md) without superseding them.
