#!/usr/bin/env bash
# Builds Lunacy's APKs into out/, the same way every time.
#
#   ./build.sh debug     the shell (arm32 + arm64) and the keyboard, debug-signed
#   ./build.sh release   the same, signed with codepoet's key, from a clean committed tree
#   ./build.sh publish   a significant release, ready to upload: release, then debug, then the
#                        source of the GPL programs the APKs ship (gather-gpl-sources.py),
#                        out/Lunacy-<version>-gpl-sources.tar; options go to the release build
#
# Options:
#   --fetch        run AndroidLuna/fetch-assets.sh first (release does by default; debug does
#                  when LunaRuntimes/ or the script is newer than local-assets/)
#   --no-fetch     use AndroidLuna/local-assets/ as it is
#   --test-apps    include the test apps (debug only; a release never carries them)
#   --lint         run lint too (release always does: NewApi is fatal, minSdk 21 must hold)
#   --test         run ./test.sh first, and stop on a failure (release always does)
#   --allow-dirty  build a release from a tree with uncommitted changes
#
# What makes it repeatable: one JDK (17) and the Gradle wrapper's pinned Gradle, no daemon
# and no build cache, a clean build for a release, and every expected APK checked for and
# hashed into out/SHA256SUMS. See BUILDING.md.
set -euo pipefail
cd "$(dirname "$0")"
# The commit the build starts from: Gradle numbers the APKs as it configures, so a commit made
# while it builds changes nothing in them but would change the number said at the end (1.3.5's
# release APKs were build 955 though this said 956, 2026-12-20).
start_head=$(git rev-parse HEAD 2>/dev/null || echo none)

die() { echo "build.sh: $*" >&2; exit 1; }
# The header comment, all of it, whatever its length.
usage() { awk 'NR > 1 && /^#/ { sub(/^# ?/, ""); print; next } NR > 1 { exit }' "$0"; exit "${1:-0}"; }

type=""; fetch=""; test_apps=0; lint=0; tests=0; allow_dirty=0
for a in "$@"; do
    case "$a" in
        debug|release|publish) [ -z "$type" ] || die "one build type at a time"; type=$a ;;
        --fetch) fetch=1 ;;
        --no-fetch) fetch=0 ;;
        --test-apps) test_apps=1 ;;
        --lint) lint=1 ;;
        --test) tests=1 ;;
        --allow-dirty) allow_dirty=1 ;;
        -h|--help) usage ;;
        *) echo "build.sh: unknown argument: $a" >&2; usage 1 ;;
    esac
done
[ -n "$type" ] || usage 1

# publish: the six APKs and the GPL source, from one commit. Each step is this script again.
if [ "$type" = publish ]; then
    args=(); for a in "$@"; do [ "$a" = publish ] || args+=("$a"); done
    "$0" release "${args[@]}"
    "$0" debug
    echo "== gather-gpl-sources"
    python3 -I AndroidLuna/tools/gather-gpl-sources.py
    echo
    echo "Ready to upload: out/*.apk, out/Lunacy-$(sed -n 's/^versionName=//p' gradle.properties)-gpl-sources.tar and out/SHA256SUMS"
    exit 0
fi
Type=$(tr '[:lower:]' '[:upper:]' <<<"${type:0:1}")${type:1}

if [ "$type" = release ]; then
    [ "$test_apps" = 0 ] || die "a release never carries the test apps"
    lint=1
    tests=1
    fetch=${fetch:-1}
    [ -f keystore.properties ] || die "a release needs keystore.properties (its format is in build.gradle.kts); without it the APKs would be unsigned"
    if [ "$allow_dirty" = 0 ] && [ -n "$(git status --porcelain 2>/dev/null)" ]; then
        die "the tree has uncommitted changes, and a release carries the last commit's build number; commit first, or pass --allow-dirty"
    fi
fi
# A debug build takes local-assets/ as it is, unless what it is made from has changed since:
# a patch under LunaRuntimes/ committed after the last fetch was in no build at all (Mojo 0005,
# 2026-11-15: reported fixed, and the Fold3 still ran the stock stylesheet). rootfs.index is
# written at the end of every fetch.
if [ -z "$fetch" ]; then
    fetch=0
    stamp=AndroidLuna/local-assets/rootfs.index
    if [ -f "$stamp" ]; then
        newer=$(find LunaRuntimes AndroidLuna/fetch-assets.sh -type f -newer "$stamp" -print -quit)
        if [ -n "$newer" ]; then
            echo "== local-assets/ is older than $newer: fetching (--no-fetch skips this)"
            fetch=1
        fi
    fi
fi

# The toolchain.
java -version 2>&1 | grep -q 'version "17\.' || die "JDK 17 is needed (java -version says: $(java -version 2>&1 | head -1))"
sdk=$(sed -n 's/^sdk\.dir=//p' local.properties 2>/dev/null || true)
sdk=${sdk:-${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}}
[ -n "$sdk" ] && [ -d "$sdk" ] || die "no Android SDK: put sdk.dir=/path/to/Android/Sdk in local.properties"

# The assets that aren't committed.
if [ "$fetch" = 1 ]; then
    echo "== fetch-assets"
    AndroidLuna/fetch-assets.sh
fi
[ -d AndroidLuna/local-assets/fw ] || die "AndroidLuna/local-assets/ is empty: run with --fetch (it needs Workbench/vendor/ and the NDK)"

# The build machine's tests (Docs/test-plan.md, tier 1): a release is not built on a failure.
if [ "$tests" = 1 ]; then
    echo "== test.sh"
    ./test.sh || die "test.sh failed; a release is not built on a failing test"
fi

gradle=(./gradlew --no-daemon --no-build-cache --console=plain)
[ "$test_apps" = 1 ] && gradle+=(-PtestApps)

# Last build's APKs of this type go first, so nothing stale is left in out/ to be mistaken
# for this build's.
expected=(AndroidLuna-arm32-$type.apk AndroidLuna-arm64-$type.apk LunaKeyboard-$type.apk)
for f in "${expected[@]}"; do rm -f "out/$f"; done
# A release's GPL source belongs to the APKs it was gathered with; a new release drops it.
[ "$type" = release ] && rm -f out/*-gpl-sources.tar

tasks=()
[ "$type" = release ] && tasks+=(clean)
tasks+=("assemble$Type")
[ "$lint" = 1 ] && tasks+=("lint$Type")

echo "== gradle ${tasks[*]}"
"${gradle[@]}" "${tasks[@]}"

for f in "${expected[@]}"; do [ -f "out/$f" ] || die "out/$f was not built"; done

if [ "$type" = release ]; then
    apksigner=$(ls -d "$sdk"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1)
    [ -n "$apksigner" ] || die "no apksigner under $sdk/build-tools to check the signatures"
    for f in "${expected[@]}"; do
        # apksigner warns about every META-INF file a v1 signature doesn't cover; that is
        # Gradle's own metadata, so only a failure is shown.
        v=$("$apksigner" verify "out/$f" 2>&1) || { echo "$v" >&2; die "out/$f is not properly signed"; }
    done
    echo "signed by: $("$apksigner" verify --print-certs "out/${expected[0]}" 2>/dev/null | sed -n 's/.*certificate SHA-256 digest: //p' | head -1)"
fi

# What each Lunacy APK holds against what it was built from: every asset, bundled app, webOS
# root file and native library, with its content here, every framework patch in the tree applied
# (the APK's own assets/patches.applied), and the configuration parses
# (Workbench/apk-inventory.py). A gap fails the build before anything is checksummed.
lunacy=(); for f in "${expected[@]}"; do case $f in AndroidLuna-*) lunacy+=("out/$f");; esac; done
if [ ${#lunacy[@]} -gt 0 ]; then
    echo "== apk-inventory"
    inv=$(python3 Workbench/apk-inventory.py "${lunacy[@]}") || { echo "$inv" | head -20 >&2; die "an APK is missing files or has unreadable configuration"; }
    echo "$inv"
fi

# Checksums of every APK in out/, so a debug and a release build can sit side by side.
(cd out && sha256sum -- *.apk $(ls -- *-gpl-sources.tar 2>/dev/null) > SHA256SUMS)

version=$(sed -n 's/^versionName=//p' gradle.properties)
build=$(git rev-list --count "$start_head" 2>/dev/null || echo 1)
dirty=""; [ -n "$(git status --porcelain 2>/dev/null)" ] && dirty=" (uncommitted changes)"
echo
echo "Lunacy $version, build $build, $type, commit $(git rev-parse --short "$start_head" 2>/dev/null || echo none)$dirty"
[ "$(git rev-parse HEAD 2>/dev/null || echo none)" = "$start_head" ] ||
    echo "  WARNING: a commit was made during the build; these APKs are from $(git rev-parse --short "$start_head"), not HEAD: build again before a release" >&2
echo "  versionCodes: arm32 ${build}1, arm64 ${build}2, keyboard ${build}0"
for f in "${expected[@]}"; do
    printf '  out/%-32s %s\n' "$f" "$(du -h "out/$f" | cut -f1)"
done
echo "  out/SHA256SUMS"
