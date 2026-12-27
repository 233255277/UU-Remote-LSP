#!/usr/bin/env bash
# 一键准备本地构建环境（幂等，不删除 Gradle 缓存）：
#   1) 从参考工程复制 Gradle 8.13 wrapper（gradlew + gradle-wrapper.jar + properties）
#   2) 下载 libxposed API 102（compileOnly）与 service/interface 102（打进 APK）的 classes.jar
#        到 app/libs/（来源 Maven Central io.github.libxposed:{api,service,interface}:102.0.0）
#   3) 用 keytool 按 keystore.properties 生成工程独立签名 keystore/uulsp.jks
#   4) 下载安装 Android SDK：cmdline-tools + platforms;android-35 + build-tools;35.0.0 + platform-tools
#        到 /root/workspace/android-sdk（可用 ANDROID_SDK_ROOT 覆盖）
#   5) 仅 aarch64 主机：Android SDK 的 build-tools 只有 x86_64 的 aapt2，无法在 ARM64 上运行/解析
#        android-35 资源；下载 lzhiyong/android-sdk-tools 的静态 aarch64 工具到
#        /root/workspace/tools/arm64，并把 android.aapt2FromMavenOverride 写进 gradle.properties
#   6) 写 local.properties（sdk.dir=...）
#
# 用法: bash scripts/bootstrap.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

REF_PROJECT="${REF_PROJECT:-/root/workspace/chxcodepro_uu-enhance-android}"
SDK_ROOT="${ANDROID_SDK_ROOT:-/root/workspace/android-sdk}"
CMDLINE_URL="${CMDLINE_URL:-https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip}"
CMDLINE_MIRROR="${CMDLINE_MIRROR:-https://mirrors.cloud.tencent.com/AndroidSDK/commandlinetools-linux-13114758_latest.zip}"
GRADLE_DIST_OFFICIAL="https://services.gradle.org/distributions/gradle-8.13-bin.zip"
GRADLE_DIST_MIRROR="${GRADLE_DIST_MIRROR:-https://mirrors.cloud.tencent.com/gradle/gradle-8.13-bin.zip}"

step() { printf '\n==> %s\n' "$*"; }
fail() { printf '错误: %s\n' "$*" >&2; exit 1; }
have() { command -v "$1" >/dev/null 2>&1; }

have java || fail "找不到 java，请先安装/配置 OpenJDK 17 或 21"
have curl || fail "找不到 curl"
have unzip || fail "找不到 unzip"

step "环境检查"
java -version 2>&1 | sed -n '1,3p'
echo "工程目录:   $ROOT"
echo "参考工程:   $REF_PROJECT"
echo "Android SDK: $SDK_ROOT"
echo "GRADLE_USER_HOME=${GRADLE_USER_HOME:-$HOME/.gradle}（不会删除）"

# ---------------------------------------------------------------- 1) wrapper
step "1/5 Gradle wrapper + libxposed API 102 / service / interface jars"
WRAPPER_PROPS="gradle/wrapper/gradle-wrapper.properties"
if [ ! -f gradle/wrapper/gradle-wrapper.jar ] || [ ! -f gradlew ] || [ ! -f "$WRAPPER_PROPS" ]; then
  [ -f "$REF_PROJECT/gradlew" ] || fail "找不到参考工程 wrapper: $REF_PROJECT（可用 REF_PROJECT=... 指定）"
  mkdir -p gradle/wrapper
  cp -f "$REF_PROJECT/gradlew" gradlew
  cp -f "$REF_PROJECT/gradlew.bat" gradlew.bat
  cp -f "$REF_PROJECT/gradle/wrapper/gradle-wrapper.jar" gradle/wrapper/gradle-wrapper.jar
  cp -f "$REF_PROJECT/gradle/wrapper/gradle-wrapper.properties" "$WRAPPER_PROPS"
  chmod +x gradlew
  echo "已复制 wrapper: $(grep '^distributionUrl=' "$WRAPPER_PROPS" || true)"
else
  echo "wrapper 已存在，跳过: $(grep '^distributionUrl=' "$WRAPPER_PROPS" || true)"
fi
grep -q '^distributionUrl=.*gradle-8\.13-bin\.zip' "$WRAPPER_PROPS" \
  || echo "提示: wrapper 分发版本不是 8.13，当前为: $(grep '^distributionUrl=' "$WRAPPER_PROPS" || true)"

# 官方 Gradle 分发站不可达时自动改用腾讯镜像（只改 distributionUrl 一行）
if ! curl -fsIL --max-time 20 "$GRADLE_DIST_OFFICIAL" >/dev/null 2>&1; then
  if curl -fsIL --max-time 20 "$GRADLE_DIST_MIRROR" >/dev/null 2>&1; then
    echo "官方 Gradle 分发站不可达，distributionUrl 改用镜像: $GRADLE_DIST_MIRROR"
    sed -i "s|^distributionUrl=.*|distributionUrl=$GRADLE_DIST_MIRROR|" "$WRAPPER_PROPS"
  else
    echo "警告: 官方与镜像 Gradle 分发站均不可达，Gradle 下载可能失败（可手动配置代理/镜像）" >&2
  fi
fi

LIBXPOSED_MAVEN="https://repo.maven.apache.org/maven2/io/github/libxposed"
fetch_libxposed_jar() { # <artifact> <dest>
  local artifact="$1" dest="$2" tmp
  if [ -s "$dest" ]; then
    echo "$dest 已存在，跳过"
    return 0
  fi
  mkdir -p "$(dirname "$dest")"
  tmp="$(mktemp -d)"
  echo "下载 $artifact 102.0.0 (Maven Central) ..."
  if ! curl -fL --retry 3 --connect-timeout 20 -o "$tmp/$artifact.aar"       "$LIBXPOSED_MAVEN/$artifact/102.0.0/$artifact-102.0.0.aar"; then
    rm -rf "$tmp"
    fail "下载 libxposed $artifact 失败；请检查网络后重试"
  fi
  unzip -p "$tmp/$artifact.aar" classes.jar > "$dest" || { rm -rf "$tmp"; fail "解压 $artifact classes.jar 失败"; }
  rm -rf "$tmp"
  echo "已生成 $dest"
}
fetch_libxposed_jar api "app/libs/libxposed-api-102.jar"
fetch_libxposed_jar service "app/libs/libxposed-service-102.jar"
fetch_libxposed_jar interface "app/libs/libxposed-interface-102.jar"

# ---------------------------------------------------------------- 2) keystore
step "2/5 签名 keystore"
prop() { sed -n "s/^$1=//p" keystore.properties | tail -n 1; }
[ -f keystore.properties ] || fail "找不到 keystore.properties"
STORE_FILE="$(prop storeFile)"
STORE_PASS="$(prop storePassword)"
KEY_ALIAS="$(prop keyAlias)"
KEY_PASS="$(prop keyPassword)"
[ -n "$STORE_FILE" ] && [ -n "$STORE_PASS" ] && [ -n "$KEY_ALIAS" ] && [ -n "$KEY_PASS" ] \
  || fail "keystore.properties 缺少字段（storeFile/storePassword/keyAlias/keyPassword）"

KEYTOOL_BIN="${KEYTOOL:-}"
if [ -z "$KEYTOOL_BIN" ]; then
  KEYTOOL_BIN="$(command -v keytool || true)"
  if [ -z "$KEYTOOL_BIN" ]; then
    JAVA_BIN="$(command -v java || true)"
    [ -n "$JAVA_BIN" ] && KEYTOOL_BIN="$(dirname "$(readlink -f "$JAVA_BIN")")/keytool"
  fi
fi
[ -n "$KEYTOOL_BIN" ] && [ -x "$KEYTOOL_BIN" ] || fail "找不到 keytool（需要 JDK）"

if [ ! -f "$STORE_FILE" ]; then
  mkdir -p "$(dirname "$STORE_FILE")"
  "$KEYTOOL_BIN" -genkeypair -v \
    -keystore "$STORE_FILE" -storetype PKCS12 \
    -storepass "$STORE_PASS" -keypass "$KEY_PASS" \
    -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=UU Remote LSP, OU=DSH, O=DSH, L=Local, ST=Local, C=CN"
  echo "已生成 $STORE_FILE（alias=$KEY_ALIAS，独立于参考工程 key）"
else
  echo "已存在 $STORE_FILE，跳过（同一 key 才能覆盖安装）"
fi

# ---------------------------------------------------------------- 3) SDK
step "3/5 Android SDK"
mkdir -p "$SDK_ROOT"
SDKMANAGER="$SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"
if [ ! -x "$SDKMANAGER" ]; then
  TMP_DIR="$(mktemp -d)"
  trap 'rm -rf "$TMP_DIR"' EXIT
  echo "下载 cmdline-tools: $CMDLINE_URL"
  if ! curl -fL --retry 3 --connect-timeout 20 -o "$TMP_DIR/cmdline-tools.zip" "$CMDLINE_URL"; then
    echo "官方源下载失败，改用镜像: $CMDLINE_MIRROR"
    curl -fL --retry 3 --connect-timeout 20 -o "$TMP_DIR/cmdline-tools.zip" "$CMDLINE_MIRROR"
  fi
  unzip -q "$TMP_DIR/cmdline-tools.zip" -d "$TMP_DIR"
  [ -d "$TMP_DIR/cmdline-tools" ] || fail "cmdline-tools.zip 解压结构异常"
  rm -rf "$SDK_ROOT/cmdline-tools/latest"
  mkdir -p "$SDK_ROOT/cmdline-tools"
  mv "$TMP_DIR/cmdline-tools" "$SDK_ROOT/cmdline-tools/latest"
  rm -rf "$TMP_DIR"
  trap - EXIT
  SDKMANAGER="$SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"
  [ -x "$SDKMANAGER" ] || fail "sdkmanager 安装失败"
  echo "cmdline-tools 已安装: $SDKMANAGER"
else
  echo "cmdline-tools 已存在，跳过: $SDKMANAGER"
fi

export ANDROID_HOME="$SDK_ROOT"
export ANDROID_SDK_ROOT="$SDK_ROOT"

NEED_SDK=0
[ -f "$SDK_ROOT/platforms/android-35/android.jar" ] || NEED_SDK=1
[ -x "$SDK_ROOT/build-tools/35.0.0/aapt" ] || NEED_SDK=1
if [ "$NEED_SDK" = "1" ]; then
  echo "接受 SDK licenses ..."
  yes | "$SDKMANAGER" --sdk_root="$SDK_ROOT" --licenses >/dev/null 2>&1 || true
  echo "安装 platforms;android-35 build-tools;35.0.0 platform-tools ..."
  "$SDKMANAGER" --sdk_root="$SDK_ROOT" \
    "platforms;android-35" "build-tools;35.0.0" "platform-tools"
else
  echo "SDK 组件已存在，跳过安装"
fi
[ -f "$SDK_ROOT/platforms/android-35/android.jar" ] || fail "SDK 安装不完整: 缺少 platforms/android-35/android.jar"
[ -x "$SDK_ROOT/build-tools/35.0.0/aapt" ] || fail "SDK 安装不完整: 缺少 build-tools/35.0.0"

# ---------------------------------------------------------------- 4) aarch64 aapt2
step "4/5 aarch64 aapt2（SDK build-tools 只有 x86_64 aapt2）"
ARCH="$(uname -m)"
AAPT2_OVERRIDE="$(sed -n 's/^android\.aapt2FromMavenOverride=//p' gradle.properties 2>/dev/null | tail -n 1 || true)"
AAPT2_OK=0
if [ -n "$AAPT2_OVERRIDE" ] && [ -x "$AAPT2_OVERRIDE" ]; then
  AAPT2_OK=1
  echo "gradle.properties 已指定可执行的 aapt2，跳过: $AAPT2_OVERRIDE"
fi
if [ "$ARCH" = "aarch64" ] || [ "$ARCH" = "arm64" ]; then
  if [ "$AAPT2_OK" = "0" ]; then
    TOOLS_ARM64="${TOOLS_ARM64:-/root/workspace/tools/arm64}"
    AAPT2_STATIC_URL="${AAPT2_STATIC_URL:-https://github.com/lzhiyong/android-sdk-tools/releases/download/37.0.0/android-sdk-tools-static-aarch64.zip}"
    AAPT2_BIN="$TOOLS_ARM64/build-tools/aapt2"
    if [ ! -x "$AAPT2_BIN" ]; then
      echo "下载静态 aarch64 工具: $AAPT2_STATIC_URL"
      echo "（来源: https://github.com/lzhiyong/android-sdk-tools ，aapt2 2.20-android-17.0.0_r1）"
      TMP_AAPT="$(mktemp -d)"
      curl -fL --retry 3 --connect-timeout 20 -o "$TMP_AAPT/aapt2-arm64.zip" "$AAPT2_STATIC_URL"
      mkdir -p "$TOOLS_ARM64"
      unzip -q -o "$TMP_AAPT/aapt2-arm64.zip" -d "$TOOLS_ARM64"
      rm -rf "$TMP_AAPT"
    fi
    chmod +x "$AAPT2_BIN" 2>/dev/null || true
    [ -x "$AAPT2_BIN" ] || fail "aarch64 aapt2 不可用: $AAPT2_BIN"
    [ -f gradle.properties ] || fail "找不到 gradle.properties"
    if grep -q '^android\.aapt2FromMavenOverride=' gradle.properties; then
      sed -i "s|^android\.aapt2FromMavenOverride=.*|android.aapt2FromMavenOverride=$AAPT2_BIN|" gradle.properties
    else
      printf '\n# aarch64 主机：Android SDK build-tools 只有 x86_64 aapt2，改用静态 aarch64 aapt2（见 README）\nandroid.aapt2FromMavenOverride=%s\n' "$AAPT2_BIN" >> gradle.properties
    fi
    echo "已写入 gradle.properties: android.aapt2FromMavenOverride=$AAPT2_BIN"
  fi
else
  if [ -n "$AAPT2_OVERRIDE" ] && [ ! -x "$AAPT2_OVERRIDE" ]; then
    echo "提示: 当前主机为 $ARCH（非 aarch64），而 gradle.properties 里的 aapt2 覆盖路径不存在；如构建报 aapt2 错误，请注释/删除 android.aapt2FromMavenOverride 那一行。" >&2
  fi
fi

# ---------------------------------------------------------------- 5) local.properties
step "5/5 local.properties"
if [ ! -f local.properties ]; then
  printf 'sdk.dir=%s\n' "$SDK_ROOT" > local.properties
  echo "已写入 local.properties: sdk.dir=$SDK_ROOT"
else
  echo "local.properties 已存在: $(grep '^sdk.dir=' local.properties || true)"
fi

step "准备完成"
echo "SDK:        $SDK_ROOT"
echo "构建:       ./build.sh   （= ./gradlew --no-daemon :app:assembleRelease）"
echo "校验:       bash scripts/verify-apk.sh"
echo "产物:       app/build/outputs/apk/release/app-release.apk"
echo "注意: 首次构建需下载 Gradle 8.13 与 AGP 8.13.2 依赖，耗时取决于网络；缓存保留在 ${GRADLE_USER_HOME:-$HOME/.gradle}。"
