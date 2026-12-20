#!/usr/bin/env bash
# 用 Gradle 构建可直接安装到测试机的 Debug APK。
# 依赖 JDK 17+，以及 Android SDK packages: platforms;android-35, build-tools;35.0.0。
set -euo pipefail

project="$(cd "$(dirname "$0")" && pwd)"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$sdk" && -f "$project/local.properties" ]]; then
  sdk="$(sed -n 's/^sdk.dir=//p' "$project/local.properties" | tail -n 1)"
fi
if [[ -z "$sdk" ]]; then
  sdk="$HOME/Library/Android/sdk"
fi
platform="$sdk/platforms/android-35/android.jar"
tools="$sdk/build-tools/35.0.0"
if [[ ! -f "$platform" || ! -x "$tools/aapt2" ]]; then
  echo "请在 ANDROID_HOME 下安装 platforms;android-35 和 build-tools;35.0.0。" >&2
  exit 1
fi

export ANDROID_HOME="$sdk"
export ANDROID_SDK_ROOT="$sdk"
cd "$project"
./gradlew assembleDebug
mkdir -p "$project/build"
apk="$(find "$project/build/outputs/apk/debug" -name '*.apk' | head -n 1)"
if [[ -z "$apk" ]]; then
  echo "未找到 Debug APK。" >&2
  exit 1
fi
cp "$apk" "$project/build/spark-debug.apk"
echo "$project/build/spark-debug.apk"
