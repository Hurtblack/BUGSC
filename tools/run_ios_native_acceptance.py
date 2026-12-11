#!/usr/bin/env python3
"""Run the client Native suite in a signed Simulator app with Keychain identity."""

import argparse
import json
import os
from pathlib import Path
import plistlib
import re
import shutil
import subprocess
import sys
from urllib.parse import urlsplit


BUNDLE_ID = "com.euedrc.scmobiglas.native-acceptance"
KEYCHAIN_CASE = ("keychainRoundTripIsIsolatedByAcceptanceUuidAndAccount "
                 "(com.euedrc.bugsc.client.IosCredentialNamespaceTest)")


def evaluate_result(text, launch_exit, expected_tests):
    passed_cases = re.findall(r"^Passed: (.+)$", text, re.MULTILINE)
    evidence = {
        "launchExit": launch_exit,
        "passed": len(passed_cases),
        "expected": expected_tests,
        "failed": len(re.findall(r"^Failed: .+$", text, re.MULTILINE)),
        "finished": re.search(r"^Testing finished$", text, re.MULTILINE) is not None,
        "keychainPassed": KEYCHAIN_CASE in passed_cases,
        "signedDevelopmentHost": True,
    }
    success = (launch_exit == 0 and evidence["finished"] and expected_tests > 0
               and evidence["passed"] == expected_tests and evidence["failed"] == 0
               and evidence["keychainPassed"] and len(set(passed_cases)) == expected_tests)
    return evidence, success


def run(arguments, stage):
    result = subprocess.run(arguments, capture_output=True)
    if result.returncode:
        raise RuntimeError(f"{stage} failed (exit {result.returncode})")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--test-executable", required=True, type=Path)
    parser.add_argument("--device-set", required=True, type=Path)
    parser.add_argument("--device", required=True)
    parser.add_argument("--fixture-base", required=True)
    parser.add_argument("--output-dir", required=True, type=Path)
    parser.add_argument("--expected-tests", required=True, type=int)
    parser.add_argument("--signing-identity", help="Existing Apple Development certificate SHA-1")
    arguments = parser.parse_args()
    if arguments.expected_tests <= 0:
        raise ValueError("The expected test count must be positive")

    fixture = urlsplit(arguments.fixture_base)
    if not (fixture.scheme == "http" and fixture.hostname == "127.0.0.1"
            and fixture.username is None and fixture.password is None
            and fixture.port is not None and 0 < fixture.port <= 65535
            and fixture.path in ("", "/") and not fixture.query and not fixture.fragment):
        raise ValueError("The transport fixture must use a loopback HTTP origin")

    identities = run(["/usr/bin/security", "find-identity", "-v", "-p", "codesigning"], "Identity lookup")
    development = re.findall(r'^\s*\d+\)\s+([0-9A-F]{40})\s+"Apple Development:[^"]+"',
                             identities.stdout.decode(), re.MULTILINE)
    identity = arguments.signing_identity
    if identity is None:
        if len(development) != 1:
            raise ValueError("Select one existing Apple Development identity with --signing-identity")
        identity = development[0]
    if identity.upper() not in development:
        raise ValueError("The selected identity is not a valid Apple Development identity")

    output = arguments.output_dir.resolve()
    output.mkdir(parents=True, exist_ok=False)
    app = output / "NativeCredentialAcceptance.app"
    app.mkdir()
    executable_name = "SCMobiGlasNativeTest"
    shutil.copy2(arguments.test_executable, app / executable_name)
    (app / "Info.plist").write_bytes(plistlib.dumps({
        "CFBundleIdentifier": BUNDLE_ID,
        "CFBundleExecutable": executable_name,
        "CFBundleName": "NativeCredentialAcceptance",
        "CFBundlePackageType": "APPL",
        "CFBundleVersion": "1",
        "CFBundleShortVersionString": "1.0",
        "CFBundleSupportedPlatforms": ["iPhoneSimulator"],
        "DTPlatformName": "iphonesimulator",
        "MinimumOSVersion": "17.0",
        "LSRequiresIPhoneOS": True,
    }))
    entitlements = output / "Simulator.entitlements"
    entitlements.write_bytes(plistlib.dumps({}))

    def sign():
        run(["/usr/bin/codesign", "--force", "--sign", identity,
             "--generate-entitlement-der", "--entitlements", str(entitlements), str(app)], "App signing")

    sign()
    signature = run(["/usr/bin/codesign", "-dvvv", str(app)], "Signing metadata")
    team = re.search(r"^TeamIdentifier=([A-Z0-9]{10})$", signature.stderr.decode(), re.MULTILINE)
    if team is None:
        raise ValueError("The development signature has no team identifier")
    # This Simulator host uses the macOS application-identifier spelling. The iOS
    # spelling is rejected by this host's AMFI policy; do not disable that policy.
    expected = {"com.apple.application-identifier": f"{team.group(1)}.{BUNDLE_ID}"}
    entitlements.write_bytes(plistlib.dumps(expected))
    sign()
    signature = run(["/usr/bin/codesign", "-d", "--entitlements", ":-", str(app)], "Entitlement check")
    data = signature.stdout
    start, end = data.find(b"<?xml"), data.find(b"</plist>")
    if start < 0 or end < start or plistlib.loads(data[start:end + 8]) != expected:
        raise ValueError("The signed test host has unexpected entitlements")

    simctl = ["/usr/bin/xcrun", "simctl", "--set", str(arguments.device_set)]
    run(simctl + ["install", arguments.device, str(app)], "Simulator installation")
    environment = os.environ.copy()
    environment["SIMCTL_CHILD_SC_TRANSPORT_FIXTURE_BASE"] = arguments.fixture_base
    log = output / "native-tests.log"
    with log.open("wb") as stream:
        result = subprocess.run(simctl + ["launch", "--console", arguments.device, BUNDLE_ID,
                                         "--ktest_logger=SIMPLE"], env=environment,
                                stdout=stream, stderr=subprocess.STDOUT)
    text = log.read_text(errors="replace")
    evidence, success = evaluate_result(text, result.returncode, arguments.expected_tests)
    evidence["entitlementKeys"] = sorted(expected)
    (output / "result.json").write_text(json.dumps(evidence, indent=2) + "\n")
    print(json.dumps({**evidence, "log": str(log)}))
    # simctl's successful launch does not propagate the test process's failure.
    return 0 if success else 1


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (ValueError, RuntimeError, OSError) as error:
        print(str(error), file=sys.stderr)
        sys.exit(1)
