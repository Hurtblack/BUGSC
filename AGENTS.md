# SCMobiGlas agent guide

## Start here

- Read `docs/agents/INDEX.md` and follow its task-based routing. Do not load all of `docs/` by default.
- Treat `docs/requirements/` as the source of truth for stable, externally observable behavior.
- Treat `openspec/changes/` and `docs/superpowers/` as change/history artifacts, not automatically as current requirements.
- Preserve the OSS/full distribution boundary in `docs/requirements/distribution-and-safety.md`.

## Repository shape

- `app/`: Android application (Fragment/XML with some Compose), including `oss` and `full` flavors.
- `shared/`: Kotlin Multiplatform models, rules, parsers, repositories, and data-source contracts shared by clients.
- `composeApp/`: Compose Multiplatform UI for iOS.
- `iosApp/`: SwiftUI host for the iOS client.
- `cloudflare/analytics-worker/`: optional anonymous analytics Worker; this directory is intentionally ignored by Git.
- `.private/`: local full-build implementations; never expose or commit private endpoints, credentials, or protocol details.

## Build and verification

- Android unit tests: `./gradlew :app:testOssDebugUnitTest`
- Android debug build: `./gradlew :app:assembleDebug`
- Shared tests: `./gradlew :shared:allTests`
- iOS simulator tests (Apple silicon): build with `./gradlew :composeApp:linkDebugTestIosSimulatorArm64`, then run the [signed test host with its loopback fixture](docs/changes/2026-09-28-ios-migration/transport-tests.md).
- Prefer the smallest relevant command first, then broaden according to risk and touched modules.
- Never claim iOS device/simulator validation unless it was actually run on a suitable host.

## Requirements workflow

For changes that add or alter user-visible behavior, API contracts, compatibility, security/privacy behavior, data lifecycle, or distribution behavior:

1. Read the related files under `docs/context/`, `docs/requirements/`, and any directly relevant ADR.
2. Clarify unknown behavior before encoding it as fact. Use `docs/agents/requirements-clarification.md`.
3. Update the stable requirement in `docs/requirements/`; use OpenSpec or `docs/changes/` for change-specific plans and verification.
4. Add an ADR only when a long-lived architectural choice and its consequences need to remain discoverable.
5. Implement and verify the change.
6. Run the requirements audit. If behavior did not change, state that conclusion explicitly in the final handoff.

Pure tests, formatting, logging, generated-data refreshes, and internal refactors that preserve behavior normally do not need new requirement documents.

## Safety and review

- Do not move private service implementations into public source sets or documentation.
- AI-assisted market actions must preserve explicit user confirmation and must not fabricate tool or market results.
- Review against `docs/agents/pre-merge-review.md` before merge-ready handoff.
- Existing user work may be present. Do not discard or overwrite unrelated changes.
