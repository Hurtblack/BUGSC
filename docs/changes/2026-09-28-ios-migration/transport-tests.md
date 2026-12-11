# Scoped transport verification

The iOS integration suite uses real Foundation sessions and requires an external loopback fixture. Run it in another terminal:

    python3 tools/scoped_transport_fixture.py --state-file /tmp/scmobiglas-http-fixture.json

The fixture prints its primary and secondary URLs. It listens only on loopback, logs no request headers or bodies, and supports GET/POST, path-scoped cookies, redirect targets, bounded/slow streams and disconnect counters. Stop it with Ctrl-C after verification.

Build the Native test executable:

    ./gradlew :composeApp:linkDebugTestIosSimulatorArm64

Run the complete client executable on a booted arm64 Simulator through the signed helper below, passing the printed fixture URL and the same custom device set used to boot that device. Bare `simctl spawn` does not supply the application identity required by the Keychain tests. The transport integration suite fails clearly when its fixture variable is absent.

The `/news-challenge`, `/news-ordinary-503` and `/news-unrelated-marker` routes serve identical synthetic HTTP 503 HTML. They distinguish the exact Cloudflare response marker from no marker or an unrelated value; the marked route also sends a fixture cookie so NEWS cookie rejection can be checked.

The migration evidence in verification.md records the exact device, executable, URL, command and logs used in this workspace. These loopback results do not claim real-account sign-in, physical-device validation or Windows runtime validation.

## Signed Native credential acceptance

The client Native suite now includes a real Keychain round trip in two fresh UUID namespaces. Running the bare test executable without an application identity returns `errSecMissingEntitlement`; that is a failed test, not a reason to skip its assertions. On the verified Simulator host, run the executable inside a signed test app:

    python3 tools/run_ios_native_acceptance.py \
      --test-executable /absolute/path/to/composeApp/bin/iosSimulatorArm64/debugTest/test.kexe \
      --device-set /absolute/path/to/SimulatorDeviceSet \
      --device BOOTED_DEVICE_UUID \
      --fixture-base http://127.0.0.1:FIXTURE_PORT \
      --expected-tests CLIENT_TEST_COUNT \
      --output-dir /absolute/path/to/a/new/evidence-directory

Set `CLIENT_TEST_COUNT` to the number of client cases built for the selected distribution (287 in the December 11 public build). The helper selects the sole existing valid Apple Development identity, or accepts its SHA-1 through `--signing-identity` when there are several. It does not export keys, print certificate names or request provisioning changes. It creates a separate test bundle and obtains the team identifier from the signature. This host uses the `com.apple.application-identifier` entitlement spelling; the iOS spelling was rejected by its AMFI policy. No security policy was disabled. This is Simulator evidence, not a physical-device signing recipe.

The Keychain test checks its isolated service names before any read, write or cleanup. It never reads ordinary account entries. The helper validates the loopback fixture origin and requires the supplied count of distinct passed tests, the Keychain case itself, zero failures and the completion marker, because a successful `simctl launch --console` can otherwise conceal a failing test process. Update the expected count deliberately when adding client Native tests. Run it after UI tests have finished, since it launches its own app.

## Controlled RSI UIKit fixture

The DEBUG host accepts `SCMOBIGLAS_TEST_RSI_FIXTURE=account-flow` or `slow-login` only with the existing `offline` mode, a valid run UUID and a valid isolated credential UUID. It uses `RsiFixtureURLProtocol` instead of the ordinary offline protocol. All HTTP(S) is intercepted: only the known official HTTPS sign-in, image challenge, two-step and hangar routes receive synthetic responses; other requests fail locally. Invalid credential isolation keeps the offline protocol active.

`account-flow` exercises a synthetic image challenge, another image on refresh, email-code verification, complete two-page inventory, second-page denial retaining the previous inventory, and a successful replacement retry. `slow-login` schedules an eight-second response and supports cancellation. Callback delivery and cancellation share a serial executor with reentrant cancellation support. Trace entries contain only fixed stages and numeric counters, never account input, request bodies, URLs or cookie values.

UIKit tests supply only `.invalid` email and fixed synthetic input. The same isolated credential UUID is reused for cold restore and logout checks; a new run UUID identifies each process. Tests also verify that cold signed-out states have a usable login form and no storage read failure, and compare the actual challenge-image pixels before and after refresh. These are controlled app tests, not real RSI authentication or CAPTCHA acceptance.

## News original-link UI fixture

The reader's system-browser acceptance uses a separate synthetic article server:

    python3 tools/news_article_fixture.py --port 64266 --state-file /tmp/scmobiglas-original-fixture.json

It listens only on `127.0.0.1`. The reader UI tests supply a mixed-case HTTP source URL with an escaped path, signed query value, repeated query key and fragment. The server records only its controlled path and query, validates those parameters, and serves a clearly labelled test page. Safari must show the fragment target and the app must retain its reader on return. The DEBUG-only fixture URL cannot be supplied to an ordinary app session. Stop the server with Ctrl-C after verification.

The actual UIKit completion is recorded separately from the HTTP request and Safari's visible target. A rejected fixture scheme tests the application's guard and retry UI; it does not establish a false UIKit completion. This server neither hosts real news nor demonstrates production challenge clearance.

## News verification WebKit fixture

    python3 tools/news_verification_fixture.py --port 58878 --state-file /tmp/scmobiglas-verification-fixture.json

This separate loopback server is reached by real WKWebView, independently of Foundation URLProtocol. The DEBUG host accepts only a valid integer port in the existing fixture mode with a valid run UUID. Missing or invalid configuration disables webpage networking for the fixture; ordinary hosts use the fixed production HTTPS origin.

Controlled pages exercise same-document navigation, input continuity, same-attempt cookie retention, a fresh store on another opening, normal cross-origin frames, rejected top navigation/new windows/downloads, attachment responses and redirects. Only route, time and synthetic-cookie presence are recorded, never headers, cookie values, input or request bodies. Page loading is independent of API retry; native feed fixtures separately cover another challenge and a valid list/count/default-cache commit. These checks do not complete or solve a production challenge. Stop the server with Ctrl-C after verification.
