#!/usr/bin/env bash
#
# Builds the APK and raises the version on every run, so a freshly produced file can
# never carry an older version than the previous one. The single source of truth for
# the version is version.properties, which app/build.gradle.kts reads.
#
#   ./build-apk.sh            bump the patch part, assembleRelease, sign, copy to apk/
#   ./build-apk.sh --minor    1.0.3 -> 1.1.0
#   ./build-apk.sh --major    1.0.3 -> 2.0.0
#   ./build-apk.sh --no-bump  rebuild the version that is already in version.properties
#   ./build-apk.sh --debug    build the debug APK instead (no signing material needed)
#
# Signing material is never committed: if no keystore is configured the script creates
# release.keystore plus keystore.properties locally (both git-ignored) with a random
# password. Replace that key before publishing to Google Play, or better, let Play
# App Signing hold the upload key.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"

VERSION_FILE="version.properties"
OUT_DIR="apk"
KEYSTORE_FILE="release.keystore"
KEY_PROPS="keystore.properties"
ALIAS="sans"
APP_LABEL="Sans vs Plants"

bump="patch"
variant="release"

for arg in "$@"; do
    case "$arg" in
        --major) bump="major" ;;
        --minor) bump="minor" ;;
        --patch) bump="patch" ;;
        --no-bump) bump="none" ;;
        --debug) variant="debug" ;;
        -h | --help)
            sed -n '3,17p' "${BASH_SOURCE[0]}" | cut -c 3-
            exit 0
            ;;
        *)
            echo "build-apk.sh: unknown option '$arg' (see --help)" >&2
            exit 2
            ;;
    esac
done

read_prop() {
    grep -E "^$1=" "$VERSION_FILE" | tail -1 | cut -d= -f2 | tr -d '[:space:]'
}

# --- 1. version -------------------------------------------------------------

if [ ! -f "$VERSION_FILE" ]; then
    printf 'versionCode=1\nversionName=1.0.0\n' >"$VERSION_FILE"
fi

code="$(read_prop versionCode)"; code="${code:-1}"
name="$(read_prop versionName)"; name="${name:-1.0.0}"

if [ "$bump" != "none" ]; then
    IFS=. read -r major minor patch <<<"$name"
    major="${major:-1}"; minor="${minor:-0}"; patch="${patch:-0}"
    case "$bump" in
        major) major=$((major + 1)); minor=0; patch=0 ;;
        minor) minor=$((minor + 1)); patch=0 ;;
        *) patch=$((patch + 1)) ;;
    esac
    name="$major.$minor.$patch"
    code=$((code + 1))
    awk -v c="$code" -v n="$name" '
        /^versionCode=/ { print "versionCode=" c; next }
        /^versionName=/ { print "versionName=" n; next }
        { print }
    ' "$VERSION_FILE" >"$VERSION_FILE.tmp" && mv "$VERSION_FILE.tmp" "$VERSION_FILE"
    echo "==> version bumped to $name (versionCode $code)"
else
    echo "==> keeping version $name (versionCode $code)"
fi

# --- 2. signing material ----------------------------------------------------

if [ "$variant" = "release" ]; then
    configured=0
    if [ -n "${SANS_KEYSTORE:-}" ]; then configured=1; fi
    if [ -f "$KEY_PROPS" ] && grep -q '^storeFile=' "$KEY_PROPS"; then configured=1; fi

    if [ "$configured" = "0" ]; then
        echo "==> no keystore configured, creating a local signing key"
        # Every stage reads to the end, so nothing dies of SIGPIPE under pipefail.
        password="$(head -c 48 /dev/urandom | base64 | tr -d '/+=\n' | cut -c1-24)"
        keytool -genkeypair -v -keystore "$KEYSTORE_FILE" -alias "$ALIAS" \
            -keyalg RSA -keysize 2048 -validity 10000 \
            -storepass "$password" -keypass "$password" \
            -dname "CN=$APP_LABEL, OU=games, O=$APP_LABEL, L=NA, ST=NA, C=US" 2>/dev/null
        cat >"$KEY_PROPS" <<EOF
storeFile=$KEYSTORE_FILE
storePassword=$password
keyAlias=$ALIAS
keyPassword=$password
EOF
        chmod 600 "$KEYSTORE_FILE" "$KEY_PROPS"
        echo "    wrote $KEYSTORE_FILE and $KEY_PROPS (both git-ignored)"
    fi
fi

# --- 3. build ---------------------------------------------------------------

if [ "$variant" = "debug" ]; then task="assembleDebug"; else task="assembleRelease"; fi
echo "==> ./gradlew $task"
./gradlew --no-daemon "$task"

apk_path="$(find "app/build/outputs/apk/$variant" -maxdepth 1 -name '*.apk' -print 2>/dev/null | head -1)"
if [ -z "$apk_path" ]; then
    echo "build-apk.sh: gradle reported success but no APK was found under app/build/outputs/apk/$variant" >&2
    exit 1
fi

mkdir -p "$OUT_DIR"
if [ "$variant" = "debug" ]; then suffix="debug"; else suffix="release"; fi
out="$OUT_DIR/sans-vs-plants-$name-$code-$suffix.apk"
cp "$apk_path" "$out"

# --- 4. verify --------------------------------------------------------------

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$sdk" ] && [ -f local.properties ]; then
    sdk="$(grep -E '^sdk\.dir=' local.properties | cut -d= -f2 | tr -d '[:space:]')"
fi

apksigner=""
if [ -n "$sdk" ] && [ -d "$sdk/build-tools" ]; then
    apksigner="$(find "$sdk/build-tools" -maxdepth 2 -name apksigner -type f 2>/dev/null | sort | tail -1)"
fi

size="$(du -h "$out" | cut -f1)"

# A missing libgdx.so means the APK installs and then dies on the very first frame, so
# it is worth checking before calling the build good.
if command -v unzip >/dev/null 2>&1; then
    listing="$(unzip -l "$out")"
    for abi in arm64-v8a armeabi-v7a x86_64; do
        if ! grep -q "lib/$abi/libgdx.so" <<<"$listing"; then
            echo "build-apk.sh: lib/$abi/libgdx.so is missing from $out" >&2
            exit 1
        fi
    done
    echo "==> native libraries packaged for arm64-v8a, armeabi-v7a, x86_64"
fi

if [ -n "$apksigner" ] && [ "$variant" = "release" ]; then
    if "$apksigner" verify --print-certs "$out" >"$OUT_DIR/apksigner.log" 2>&1; then
        echo "==> signature verified: $(grep -m1 'Signer #1 certificate DN' "$OUT_DIR/apksigner.log" || echo 'ok')"
    else
        echo "build-apk.sh: the APK is NOT verified, see $OUT_DIR/apksigner.log" >&2
        exit 1
    fi
fi

echo "==> $out ($size)"
