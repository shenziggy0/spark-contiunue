#!/usr/bin/env bash
# 用官方 Android SDK 工具构建可直接安装到测试机的 APK。
# 依赖 JDK 17+，Android SDK packages: platforms;android-35, build-tools;35.0.0。
set -euo pipefail

project="$(cd "$(dirname "$0")" && pwd)"
source_dir="$project/src/main"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
platform="$sdk/platforms/android-35/android.jar"
tools="$sdk/build-tools/35.0.0"
if [[ ! -f "$platform" || ! -x "$tools/aapt2" ]]; then
  echo "请在 ANDROID_HOME 下安装 platforms;android-35 和 build-tools;35.0.0。" >&2
  exit 1
fi

mkdir -p "$project/build"
work="$(mktemp -d "$project/build/work.XXXXXXXX")"
trap 'rm -r -- "$work"' EXIT
mkdir -p "$work/generated" "$work/classes" "$work/dex"

"$tools/aapt2" compile --dir "$source_dir/res" -o "$work/resources.zip"
"$tools/aapt2" link -I "$platform" --manifest "$source_dir/AndroidManifest.xml" \
  --java "$work/generated" -o "$work/base.apk" "$work/resources.zip"

sources=()
while IFS= read -r -d '' file; do
  sources+=("$file")
done < <(find "$source_dir/java" "$work/generated" -name '*.java' -print0)
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$tools/core-lambda-stubs.jar:$platform" \
  -d "$work/classes" "${sources[@]}"
jar cf "$work/classes.jar" -C "$work/classes" .
"$tools/d8" --lib "$platform" --min-api 31 --output "$work/dex" "$work/classes.jar"
zip -q -j "$work/base.apk" "$work"/dex/*.dex
"$tools/zipalign" -f 4 "$work/base.apk" "$work/aligned.apk"

# 测试签名放在用户目录；同一台 Mac 构建后可覆盖安装，保留手机端配置。
key_dir="$HOME/.android"
keystore="$key_dir/debug.keystore"
if [[ ! -f "$keystore" ]]; then
  mkdir -p "$key_dir"
  (umask 077; keytool -genkeypair -keystore "$keystore" -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US")
fi
"$tools/apksigner" sign --ks "$keystore" --ks-key-alias androiddebugkey \
  --ks-pass pass:android --key-pass pass:android --out "$work/spark-debug.apk" "$work/aligned.apk"
"$tools/apksigner" verify "$work/spark-debug.apk"
mv "$work/spark-debug.apk" "$project/build/spark-debug.apk"
echo "$project/build/spark-debug.apk"
