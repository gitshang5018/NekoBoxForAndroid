#!/bin/bash

# 内置外核：上游发布的 Xray 下载到 app/executableSo/<abi>/libxray.so，
# yamabiko（tsubasa 客户端核心，AFK-in-RL，PolyForm Noncommercial 非商用）
# 从官方仓库钉住 tag 交叉编译为 libtsubasa.so（gitignored，经 jniLibs 打包）。
# 版本固定；升级时同时更新版本与哈希。任一失败都让构建红，不出缺核包。

set -eo pipefail

source buildScript/init/verify_sha256.sh

XRAY_VERSION="v26.11.9"
YAMABIKO_VERSION="v314.03"

# 解包后原始二进制的 sha256，同时用于核对包内 Xray。与版本一起更新，防止同一 tag 下的发布资产被替换。
XRAY_SHA256_arm64_v8a=dbfe83c136ebb58635f5ad4e21d1df077473aa6fc4bfa1b7ee193516d0af8255
XRAY_SHA256_x86_64=63ba44d391e1bfd4061fad9584ed171671b5928b91128001bf4921e8cb9b46aa

ABIS="arm64-v8a x86_64"
DIR=app/executableSo
STAMP="$DIR/.versions"
WANT="xray=$XRAY_VERSION yamabiko=$YAMABIKO_VERSION"

is_elf() {
  [ "$(head -c 4 "$1" 2>/dev/null | od -An -tx1 | tr -d ' \n')" = "7f454c46" ]
}

check_pinned() {
  # $1: file, $2: abi
  local var="XRAY_SHA256_${2//-/_}"
  local expect="${!var}"
  [ -n "$expect" ] || { echo "no pinned sha256 for Xray $2"; return 1; }
  verify_sha256 "$1" "$expect" "pinned "
}

# 已安装核心匹配时跳过；版本戳与 ELF 头识别不了缓存损坏或替换，因此仍核对固定哈希。
if [ "$(cat "$STAMP" 2>/dev/null)" = "$WANT" ] \
  && is_elf "$DIR/arm64-v8a/libxray.so" && is_elf "$DIR/x86_64/libxray.so" \
  && check_pinned "$DIR/arm64-v8a/libxray.so" arm64-v8a \
  && check_pinned "$DIR/x86_64/libxray.so" x86_64 \
  && is_elf "$DIR/arm64-v8a/libtsubasa.so" && is_elf "$DIR/x86_64/libtsubasa.so"; then
  echo ">> plugin core up to date ($WANT)"
  exit 0
fi

# 候选目录只含本次下载并校验的核心；全部通过后交给 replace-assets.sh 原子替换，
# 下载或校验失败不改动现有可用核心，旧目录里的 mihomo 也随替换一并移除。
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
for abi in $ABIS; do mkdir -p "$TMP/next/$abi"; done
ROOT=$PWD
cd "$TMP"

check_sha256() {
  # $1: file, $2: dgst content with "SHA2-256= <hash>"
  local expect=$(echo "$2" | grep 'SHA2-256=' | awk '{print $2}')
  [ -n "$expect" ] || { echo "no SHA2-256 in dgst"; exit 1; }
  verify_sha256 "$1" "$expect" || exit 1
}

upstream_arch() {
  if [ "$1" = x86_64 ]; then echo amd64; else echo arm64-v8a; fi
}

for abi in $ABIS; do
  zip="Xray-android-$(upstream_arch $abi).zip"
  curl -fLSsO "https://github.com/XTLS/Xray-core/releases/download/$XRAY_VERSION/$zip"
  dgst=$(curl -fLSs "https://github.com/XTLS/Xray-core/releases/download/$XRAY_VERSION/$zip.dgst")
  check_sha256 "$zip" "$dgst"
  unzip -o -q "$zip" xray
  is_elf xray || { echo "xray is not an ELF binary"; exit 1; }
  check_pinned xray "$abi"
  mv xray "$TMP/next/$abi/libxray.so"
  rm -f "$zip"
done

# yamabiko 核心：官方仓库钉住 tag，源码交叉编译（不塞第三方二进制）。
# go.mod 要求 Go 1.27.5，工具链不够新时 go build 自己会报错，不静默降级。
command -v go >/dev/null || { echo "go toolchain missing, cannot build yamabiko core"; exit 1; }
git clone --depth 1 --branch "$YAMABIKO_VERSION" https://github.com/AFK-in-RL/yamabiko "$TMP/yamabiko"
grep -q "github.com/AFK-in-RL/tsubasa" "$TMP/yamabiko/go.mod" || { echo "yamabiko go.mod does not reference tsubasa"; exit 1; }
for abi in $ABIS; do
  # 两个 ABI 都 cgo 外部链接、用 NDK clang，与 libxray.so 和官方 Android 包
  # （gomobile cgo）一致。arm64 曾用 CGO_ENABLED=0，真机上 sidecar 没起来
  # （连接被拒绝、无日志），排除纯静态 Go 运行时在 Android 上的嫌疑
  if [ "$abi" = x86_64 ]; then
    goarch=amd64
    triple=x86_64-linux-android24
  else
    goarch=arm64
    triple=aarch64-linux-android24
  fi
  cc=$(ls "$ANDROID_HOME"/ndk/*/toolchains/llvm/prebuilt/linux-x86_64/bin/$triple-clang 2>/dev/null | sort -V | tail -1)
  [ -n "$cc" ] && [ -x "$cc" ] || { echo "NDK $triple clang not found under ANDROID_HOME"; exit 1; }
  (cd "$TMP/yamabiko" && CGO_ENABLED=1 CC="$cc" GOOS=android GOARCH=$goarch \
    go build -trimpath -ldflags "-s -w" -o "$TMP/next/$abi/libtsubasa.so" ./cmd/yamabiko)
  is_elf "$TMP/next/$abi/libtsubasa.so" || { echo "libtsubasa.so ($abi) is not an ELF binary"; exit 1; }
  # ELF 属性校验：Android 解释器 + 动态链接 libc，缺一真机 exec 就起不来
  readelf -lW "$TMP/next/$abi/libtsubasa.so" | grep -q '/system/bin/linker' \
    || { echo "libtsubasa.so ($abi) has no Android interpreter"; exit 1; }
  readelf -dW "$TMP/next/$abi/libtsubasa.so" | grep -q 'NEEDED.*libc\.so' \
    || { echo "libtsubasa.so ($abi) is not dynamically linked to libc"; exit 1; }
done
rm -rf "$TMP/yamabiko"

echo "$WANT" > "$TMP/next/.versions"
cd "$ROOT"
bash buildScript/lib/replace-assets.sh "$TMP/next" "$DIR"
echo ">> plugin core installed to $DIR (xray $XRAY_VERSION, yamabiko $YAMABIKO_VERSION)"
