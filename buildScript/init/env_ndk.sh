#!/bin/bash

if [ -z "$ANDROID_HOME" ]; then
  if [ -d "$HOME/Android/Sdk" ]; then
    export ANDROID_HOME="$HOME/Android/Sdk"
  elif [ -d "$HOME/.local/lib/android/sdk" ]; then
    export ANDROID_HOME="$HOME/.local/lib/android/sdk"
  elif [ -d "$HOME/Library/Android/sdk" ]; then
    export ANDROID_HOME="$HOME/Library/Android/sdk"
  fi
fi

_NDK_VERSION=25.0.8775105
_NDK="$ANDROID_HOME/ndk/$_NDK_VERSION"
# CI runner 只预装新版 NDK、没有固定版时，用 sdkmanager 装固定版（不放宽版本要求）。
# 本地没有 sdkmanager 或装失败则走下面的原有报错，不静默换版本。
if [ ! -f "$_NDK/source.properties" ] && [ -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
  echo "Installing pinned NDK $_NDK_VERSION via sdkmanager..."
  yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "ndk;$_NDK_VERSION" > /dev/null || true
fi
[ -f "$_NDK/source.properties" ] || _NDK="$ANDROID_NDK_HOME"
[ -f "$_NDK/source.properties" ] || _NDK="$NDK"
[ -f "$_NDK/source.properties" ] || _NDK="$ANDROID_HOME/ndk-bundle"

if [ ! -f "$_NDK/source.properties" ]; then
  echo "Error: NDK not found."
  exit 1
fi

# 回退找到的 NDK 也必须是这个版本：libcore/build.sh 的链接参数是按 r25 链接器的行为加的，换版本行为会变
_NDK_REV=$(sed -n 's/^Pkg\.Revision *= *//p' "$_NDK/source.properties" | tr -d '[:space:]')
if [ "$_NDK_REV" != "$_NDK_VERSION" ]; then
  echo "Error: NDK at $_NDK is ${_NDK_REV:-of unknown version}, need $_NDK_VERSION."
  exit 1
fi

export ANDROID_NDK_HOME=$_NDK
export NDK=$_NDK

# 固定 Go 工具链版本：vendored gomobile 已移植上游 Alias 修复并删掉
# godebug gotypesalias（Go 1.27 已移除该设置），libcore 按 go1.27.5 构建
# （tsubasa 内嵌要求 1.27.5+）。GOTOOLCHAIN 让 go 命令自动下载并使用
# 指定版本，不改任何 go.mod。
export GOTOOLCHAIN="${GOTOOLCHAIN:-go1.27.5}"
