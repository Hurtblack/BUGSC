# Project background

SCMobiGlas is a Chinese-language Star Citizen utility application. The released Android app groups tools, news, queries, and profile/account capabilities in one client. The repository is also developing shared Kotlin Multiplatform logic and a Compose Multiplatform client for iOS.

## Confirmed repository scope

- `app` is the Android application and currently remains the release-oriented client.
- `shared` contains code intended to behave consistently across Android and iOS.
- `composeApp` contains the iOS UI.
- `iosApp` hosts the iOS UI.
- Local JSON assets provide blueprint, mining, ship-fit, Wikelo, and fallback WB data.
- Public and full distributions intentionally expose different online integrations.

## External systems

The code and existing documentation reference RSI services, CitizenWiki, SCM services, model providers using OpenAI-compatible APIs, update hosting, optional analytics endpoints, and several game-data sources. Their availability and contracts may change; consult the directly related requirement, change record, tests, and implementation before modifying an integration.

## Current delivery status

Android build commands and the current release version are documented in `README.md`. iOS work is described in `iosApp/README.md`; do not infer that every Android capability is already available on iOS.

## Unknowns

- The supported release matrix and CI policy for iOS are not yet documented as stable commitments.
- Ownership and review responsibility for individual integrations are not recorded in this repository.
