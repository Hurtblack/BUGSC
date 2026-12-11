# SCMobiGlas iOS host

The committed `SCMobiGlas.xcodeproj` and shared `SCMobiGlas` scheme host the Compose Multiplatform client. Open the project in Xcode, select an iOS simulator and run. No developer team is required for simulator builds. Keep local ad-hoc signing enabled: Xcode embeds the simulator-only Keychain entitlements from `Config/Simulator.entitlements`. Disabling signing produced Keychain error -34018 in an actual simulator run; manually adding these restricted entitlements to a code signature is not an equivalent substitute. The current engineering deployment target is iOS 15.0; this is not yet a release support promise.

For SCM login and personal inventory, select the **SCMobiGlasFull** scheme. It builds the local `.private/iosFull` provider. The SCMobiGlas scheme builds the public distribution. In the full app, open **个人信息 → 登录 SCM** or **查询 → SCM 个人仓储 → 登录 SCM**. The warehouse shows the signed-in account’s inventory, reserved amounts and available quantities. The full scheme provides read-only warehouse access. Open **查询 → SCM 市场** to browse sell and buy orders anonymously. After SCM login, use **我的挂单** or **创建挂单** to manage orders with a separate confirmation.

Prerequisites: Xcode with an installed iOS simulator runtime, JDK 17, Android SDK (Gradle configures Android modules), and network access for first-time Gradle dependencies. Kotlin 2.2.20 and Compose Multiplatform 1.8.2 are pinned. Do not infer compatibility or runtime validation from configuration alone; consult the migration verification record.

From the repository root:

```sh
./gradlew :composeApp:linkDebugFrameworkIosSimulatorArm64
xcodebuild -project iosApp/SCMobiGlas.xcodeproj -scheme SCMobiGlas \
  -configuration Debug -sdk iphonesimulator \
  -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath iosApp/build CODE_SIGNING_ALLOWED=YES CODE_SIGN_IDENTITY=- build
xcrun simctl list devices available
# Use the UUID of a booted simulator:
xcrun simctl install SIMULATOR_UUID iosApp/build/Build/Products/Debug-iphonesimulator/SCMobiGlas.app
xcrun simctl launch SIMULATOR_UUID com.euedrc.scmobiglas
```

The pre-build phase invokes `:composeApp:embedAndSignAppleFrameworkForXcode`, including Compose resources. The framework is static; do not additionally embed it as a dynamic framework. `project.yml` is the XcodeGen source; run `xcodegen generate --spec iosApp/project.yml` after editing it. XcodeGen is not needed to build the committed project.

For signed device builds, set your own team in ignored `iosApp/Config/Signing.xcconfig`. Never commit provisioning profiles or signing identities. To compile device code without claiming device execution:

```sh
./gradlew :composeApp:linkDebugFrameworkIosArm64
```

If an existing Kotlin/Native installation is available, Gradle accepts `-Pkotlin.native.home=/absolute/path/to/kotlin-native`. Xcode accepts `KOTLIN_NATIVE_HOME=/absolute/path/to/kotlin-native` through the build setting/environment; the framework script forwards it.

Run the real UI smoke test with a chosen simulator UUID:

```sh
xcodebuild -project iosApp/SCMobiGlas.xcodeproj -scheme SCMobiGlas \
  -destination 'platform=iOS Simulator,id=SIMULATOR_UUID' \
  -derivedDataPath iosApp/build -resultBundlePath iosApp/BugPilot.xcresult \
  -parallel-testing-enabled NO -collect-test-diagnostics never \
  CODE_SIGNING_ALLOWED=YES CODE_SIGN_IDENTITY=- test
```

The client includes packaged catalogs, BUG solutions/favorites/local submissions and share codes, ship loadouts, Wikelo, WB and timer tools, news, and official RSI account access. The November parity work adds global search/recent searches, public service status, citizen profiles and hangar details, bounded image loading with local retry, legal documents/diagnostics, local notification reminders, and MobiGuide local tools/history. Favorites and ordinary settings use local preferences; account credentials use Keychain with reported failures. SCM private integration is disabled in the public client. These implementation notes do not establish runtime acceptance or complete Android parity; consult the per-item verification record.

Actual commands, results and limitations: [migration verification](../docs/changes/2026-09-28-ios-migration/verification.md), [November parity audit](../docs/changes/2026-11-30-ios-parity-audit/verification.md).

The BUG detail page offers separate Issue Council template-copy and official-website actions. Users must review the report, sign in and submit in the browser. These actions do not post a report or share the app's login cookies. Local submission and share-code actions remain local and require explicit user actions.
