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

#### Download assets
bash buildScript/lib/assets.sh

#### 下载内置 Xray 核心
bash buildScript/lib/plugins.sh

