#!/bin/bash
# Prepare script for Actions Gradle build
set -e

#### Install SDK platform/build-tools if the runner does not have them
# compileSdk 37 / buildTools 36.0.0（见 buildSrc Helpers.kt）；本地已有则跳过。
if [ -n "$ANDROID_HOME" ] && [ -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
  if [ ! -d "$ANDROID_HOME/platforms/android-37.0" ] || [ ! -d "$ANDROID_HOME/build-tools/36.0.0" ]; then
    yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" \
      "platforms;android-37.0" "build-tools;36.0.0" > /dev/null
  fi
fi

#### Build libcore if the cache handoff missed it
# release.yml 用 actions/cache 在 job 间传 libcore.aar，但 cache key 里的
# golang_status 由 find|xargs cat 生成、顺序不稳定，两个 job 算出的 key
# 可能不同导致 APK job 拿不到 aar。缺失时在这里现编，不静默跳过。
if [ ! -f app/libs/libcore.aar ]; then
  echo "app/libs/libcore.aar missing (cache handoff miss); building libcore..."
  ./run lib core
fi

#### Download assets
bash buildScript/lib/assets.sh

#### 下载内置 Xray 核心
bash buildScript/lib/plugins.sh

