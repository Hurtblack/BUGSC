---
title: Shared UI with incremental Android bridges
description: Share feature UI without coupling Android to desktop and iOS hosts.
area: [clients, ui, storage]
terms: [Compose Multiplatform, BUG]
---

# Shared UI with platform adapters

## Context

Android remains the released Fragment/XML client. The desktop/iOS host already combines UI with platform network and credential adapters. BUG rules and data models are shared, but Android and cross-platform UI diverged and cross-platform favorites were transient.

## Decision

Keep platform-neutral feature UI in `sharedUi`, depending on `shared` domain contracts. Android embeds features using ComposeView while retaining legacy destinations for operations not yet migrated. The desktop/iOS `composeApp` depends on the same UI module. Ordinary settings/favorites, credential storage, packaged resources, indexes, external links, clipboard, sharing and diagnostics have explicit platform contracts; contracts do not imply every platform adapter is complete.

BUG uses one shared query engine and session model. Android adapts its existing repository without changing preference keys or local submission/share formats. iOS uses ordinary preferences for favorites and Keychain for account credentials. Failed storage operations must be observable and must not publish a successful favorite toggle.

## Rationale

An Android target in the entire `composeApp` would require Android actual implementations for unrelated host networking and credential functions before one feature could be embedded. A small UI library avoids that coupling and protects the existing Android service/distribution boundary. A separate SwiftUI business implementation would duplicate rules.

## Consequences

Each feature can move independently; legacy entry points are needed until all related operations migrate. There is an additional Gradle module. Platform adapter and lifecycle tests remain necessary; shared compilation alone does not prove iOS or Android runtime behavior. Android Room remains untouched. Full service implementation and signing configuration stay private.
