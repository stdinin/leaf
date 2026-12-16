#!/usr/bin/env bash
set -euo pipefail
mode=${1:-unsigned}
SDK=${ANDROID_HOME:-${SDK:-}}
: "${SDK:?Set ANDROID_HOME to the Android SDK directory}"
export PATH="$SDK/build-tools/35.0.0:$PATH"
jar="$SDK/platforms/android-35/android.jar"
old_cert=6f5b5783e4fd6e98bcc60020e2a3690efeb48b5ed571c22364ce92bd5f788bcd

case "$mode" in
  unsigned|preview|qa) ;;
  release)
    : "${LEAF_KEYSTORE:?Set LEAF_KEYSTORE to the original signing keystore}"
    test -f "$LEAF_KEYSTORE"
    ;;
  *) echo "Usage: bash build.sh [unsigned|release|preview|qa]" >&2; exit 2 ;;
esac

mkdir -p out
build_dir=$(mktemp -d out/build.XXXXXX)
trap 'rm -rf "$build_dir"' EXIT
mkdir "$build_dir/classes"
manifest=AndroidManifest.xml
if [[ "$mode" == preview ]]; then
    manifest="$build_dir/AndroidManifest.xml"
    sed -e 's/package="studio.leaf.reader"/package="studio.leaf.reader.preview"/' \
        -e 's/android:name=".Main"/android:name="studio.leaf.reader.Main"/' \
        -e 's/android:label="拾页"/android:label="拾页预览"/' AndroidManifest.xml > "$manifest"
fi

aapt2 compile --dir res -o "$build_dir/res.zip"
aapt2 link -I "$jar" -A assets --manifest "$manifest" -o "$build_dir/app.apk" "$build_dir/res.zip"
javac -encoding UTF-8 -source 8 -target 8 \
    -bootclasspath "$jar:$SDK/build-tools/35.0.0/core-lambda-stubs.jar" \
    -d "$build_dir/classes" ./*.java
d8 --lib "$jar" --min-api 26 --output "$build_dir" "$build_dir"/classes/studio/leaf/reader/*.class
(cd "$build_dir" && zip -q app.apk classes.dex)
zipalign -f 4 "$build_dir/app.apk" "$build_dir/aligned.apk"

if [[ "$mode" == unsigned ]]; then
    cp "$build_dir/aligned.apk" Leaf-unsigned.apk
    echo "Leaf-unsigned.apk"
    exit 0
fi

if [[ "$mode" == release || ( "$mode" == preview && -n "${LEAF_KEYSTORE:-}" ) ]]; then
    target=Leaf.apk
    if [[ "$mode" == preview ]]; then
        old_cert=74aeb725174bce97d1fa3cf43b95aaa4300926c36553c300bef5d9b8fd915f3d
        target=Leaf-preview.apk
    fi
    options=()
    if [[ -n "${LEAF_KEYSTORE_PASSWORD_FILE:-}" ]]; then
        options+=(--ks-pass "file:$LEAF_KEYSTORE_PASSWORD_FILE")
    fi
    if [[ -n "${LEAF_KEY_PASSWORD_FILE:-}" ]]; then
        options+=(--key-pass "file:$LEAF_KEY_PASSWORD_FILE")
    fi
    apksigner sign --ks "$LEAF_KEYSTORE" --ks-key-alias "${LEAF_KEY_ALIAS:-leaf}" \
        "${options[@]}" --out "$build_dir/release.apk" "$build_dir/aligned.apk"
    fingerprint=$(apksigner verify --print-certs "$build_dir/release.apk" |
        awk '/certificate SHA-256 digest:/ {print $NF}')
    if [[ "$fingerprint" != "$old_cert" ]]; then
        echo "The signing certificate does not match the requested update. No update APK was published." >&2
        exit 1
    fi
    cp "$build_dir/release.apk" "$target"
    echo "$target"
    exit 0
fi

umask 077
if [[ "$mode" == preview && ! -f out/qa-signing.p12 ]]; then
    echo "Specify LEAF_KEYSTORE for a preview update." >&2
    exit 1
fi
if [[ ! -f out/qa-signing.p12 ]]; then
    keytool -genkeypair -keystore out/qa-signing.p12 -storepass android -keypass android \
        -alias qa -dname "CN=Leaf Preview" -keyalg RSA -validity 3650
fi
apksigner sign --ks out/qa-signing.p12 --ks-pass pass:android \
    --out "$build_dir/preview.apk" "$build_dir/aligned.apk"
apksigner verify "$build_dir/preview.apk"
if [[ "$mode" == preview ]]; then
    apksigner verify --print-certs "$build_dir/preview.apk" | grep -q '74aeb725174bce97d1fa3cf43b95aaa4300926c36553c300bef5d9b8fd915f3d'
    cp "$build_dir/preview.apk" Leaf-preview.apk
    echo "Leaf-preview.apk"
else
    cp "$build_dir/preview.apk" Leaf.apk
fi
