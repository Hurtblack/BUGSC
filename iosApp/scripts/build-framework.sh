#!/bin/sh
set -eu
cd "$SRCROOT/.."
set -- :composeApp:embedAndSignAppleFrameworkForXcode "-PscmIosDistribution=${SCM_IOS_DISTRIBUTION:-public}"
if [ -n "${KOTLIN_NATIVE_HOME:-}" ]; then
    set -- "$@" "-Pkotlin.native.home=$KOTLIN_NATIVE_HOME"
fi
if [ -n "${SCMOBIGLAS_PROJECT_CACHE:-}" ]; then
    set -- "$@" --project-cache-dir "$SCMOBIGLAS_PROJECT_CACHE"
fi
./gradlew "$@"
