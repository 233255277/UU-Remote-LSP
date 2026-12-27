#!/usr/bin/env bash
# 校验 legacy release APK：签名、包名/SDK/应用名、Xposed 元数据、assets/xposed_init、作用域、是否误打包 Xposed API。
# 工具探测顺序：ARM64 静态工具（/root/workspace/tools/arm64/build-tools）→ SDK build-tools → PATH，
# 每个候选都用 `version`/`--version`/`-v`/`help` 探针确认真能执行（aarch64 主机上 SDK build-tools 的
# aapt/aapt2 是 x86_64，直接执行会 exec format error / Syntax error，不能只看 -x 权限）。
# 可用环境变量覆盖：APKSIGNER=... AAPT=... AAPT2=... bash scripts/verify-apk.sh
set -euo pipefail
cd "$(dirname "$0")/.."

SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/root/workspace/android-sdk}}"
ARM64_BUILD_TOOLS="${ARM64_BUILD_TOOLS:-/root/workspace/tools/arm64/build-tools}"
BT=""
if [ -d "$SDK_ROOT/build-tools" ]; then
  BT="$(ls -d "$SDK_ROOT"/build-tools/*/ 2>/dev/null | sort -V | tail -n 1 || true)"
  BT="${BT%/}"
fi

# 能否真正执行：x86_64 二进制在 aarch64 上探针会失败；aapt/aapt2/apksigner 都支持 version（或 --version/-v/help）
runnable() {
  local bin="$1"
  [ -n "$bin" ] && [ -x "$bin" ] || return 1
  local probe
  for probe in version --version -v help; do
    if "$bin" "$probe" >/dev/null 2>&1; then
      return 0
    fi
  done
  return 1
}

resolve_tool() { # <env-value> <name>
  local envval="$1" name="$2" cand
  if [ -n "$envval" ]; then
    if runnable "$envval"; then
      printf '%s\n' "$envval"
      return 0
    fi
    echo "警告: 环境变量指定的 $name 不可执行: $envval，改为自动探测" >&2
  fi
  for cand in \
    "$ARM64_BUILD_TOOLS/$name" \
    "${BT:+$BT/$name}" \
    "$(command -v "$name" 2>/dev/null || true)"; do
    if runnable "$cand"; then
      printf '%s\n' "$cand"
      return 0
    fi
  done
  return 1
}

APKSIGNER="$(resolve_tool "${APKSIGNER:-}" apksigner || true)"
AAPT="$(resolve_tool "${AAPT:-}" aapt || true)"
AAPT2="$(resolve_tool "${AAPT2:-}" aapt2 || true)"

if [ -z "$APKSIGNER" ]; then
  echo "找不到可执行的 apksigner（SDK build-tools / PATH）" >&2
  exit 1
fi
if [ -z "$AAPT" ]; then
  echo "找不到可执行的 aapt。aarch64 主机请先运行 bash scripts/bootstrap.sh 下载 arm64 工具，或手动指定：" >&2
  echo "  AAPT=$ARM64_BUILD_TOOLS/aapt AAPT2=$ARM64_BUILD_TOOLS/aapt2 bash scripts/verify-apk.sh" >&2
  exit 1
fi
command -v unzip >/dev/null 2>&1 || { echo "找不到 unzip" >&2; exit 1; }

APK="$(ls app/build/outputs/apk/legacy/release/*.apk 2>/dev/null | head -n 1 || true)"
if [ -z "$APK" ]; then
  APK="$(ls app/build/outputs/apk/release/*.apk 2>/dev/null | head -n 1 || true)"
fi
[ -n "$APK" ] || { echo "找不到 release APK，请先运行 ./build.sh" >&2; exit 1; }

PASS=0
FAIL=0
ok() { PASS=$((PASS + 1)); printf '  [PASS] %s\n' "$1"; }
bad() { FAIL=$((FAIL + 1)); printf '  [FAIL] %s\n' "$1"; }
contains() { # <label> <text> <needle>
  if printf '%s\n' "$2" | grep -qF -- "$3"; then
    ok "$1"
  else
    bad "$1（未找到: $3）"
  fi
}

echo "APK: $APK"
echo "apksigner: $APKSIGNER"
echo "aapt:      $AAPT"
echo "aapt2:     ${AAPT2:-（不可用，作用域检查回退到 aapt dump resources）}"
echo

# ---------------------------------------------------------------- 1) 签名
echo "[1/7] 签名（apksigner verify）"
if SIGN_INFO="$("$APKSIGNER" verify --verbose --print-certs "$APK" 2>&1)"; then
  printf '%s\n' "$SIGN_INFO" | grep -E "Verifies|Verified using|Signer #1 certificate DN|Signer #1 certificate SHA-256" || true
  ok "apksigner verify 通过"
  contains "签名证书是工程独立 key（CN=UU Remote LSP）" "$SIGN_INFO" "CN=UU Remote LSP"
else
  printf '%s\n' "$SIGN_INFO"
  bad "apksigner verify 失败"
fi

# ---------------------------------------------------------------- 2) badging
echo
echo "[2/7] badging（包名 / SDK / 应用名 / 启动 Activity）"
BADGING="$("$AAPT" dump badging "$APK" 2>/dev/null)"
printf '%s\n' "$BADGING" | grep -E "^(package:|sdkVersion:|targetSdkVersion:|application-label:|launchable-activity:)" || true
contains "包名 com.dsh.uuremote.lsp" "$BADGING" "package: name='com.dsh.uuremote.lsp'"
contains "minSdk 26" "$BADGING" "sdkVersion:'26'"
contains "targetSdk 35" "$BADGING" "targetSdkVersion:'35'"
contains "应用名 UU远程 LSP 增强" "$BADGING" "application-label:'UU远程 LSP 增强'"
contains "可启动 Activity com.dsh.uuremote.lsp.SettingsActivity" "$BADGING" "launchable-activity: name='com.dsh.uuremote.lsp.SettingsActivity'"

# ---------------------------------------------------------------- 3) xposed_init
echo
echo "[3/7] assets/xposed_init"
INIT="$(unzip -p "$APK" assets/xposed_init 2>/dev/null | tr -d '\r\n' || true)"
if [ "$INIT" = "com.dsh.uuremote.lsp.XposedEntry" ]; then
  ok "assets/xposed_init -> com.dsh.uuremote.lsp.XposedEntry"
else
  bad "assets/xposed_init 内容异常: '$INIT'"
fi

# ---------------------------------------------------------------- 4) manifest meta-data
echo
echo "[4/7] AndroidManifest meta-data（xposed*）"
TREE="$("$AAPT" dump xmltree "$APK" AndroidManifest.xml 2>/dev/null)"
for name in xposedmodule xposeddescription xposedminversion xposedscope xposedsharedprefs; do
  contains "meta-data $name 存在" "$TREE" "\"$name\""
done

# aapt xmltree 会把 meta-data 的 android:value 显示成带类型的值，不能直接 grep 十进制/布尔字面量：
#   字符串: "true" / "93"
#   整数:   (type 0x10)0x5d        （0x5d = 93；0x10 = INT_DEC，0x11 = INT_HEX）
#   布尔:   (type 0x12)0xffffffff  （true；false 为 (type 0x12)0x0）
# 所以这里按 type + hex 解析：整数用 printf '%x' 得到十六进制再匹配，布尔匹配 0xffffffff/0x0。
meta_block() { # <name>：取该 meta-data 的 name 行及其后 2 行（name / value|resource 各占一行）
  printf '%s\n' "$TREE" | grep -A2 -F "\"$1\"" | head -n 3 || true
}

meta_int() { # <name> <expected>
  local block hex
  block="$(meta_block "$1")"
  hex="$(printf '%x' "$2")"
  if printf '%s\n' "$block" | grep -Eq "\(type 0x1[01]\)0x${hex}([^0-9a-fA-F]|$)|\"$2\""; then
    ok "meta-data $1 = $2（接受 (type 0x10)0x${hex} / 字符串 \"$2\"）"
  else
    bad "meta-data $1 应为 $2（实际片段: $(printf '%s' "$block" | tr '\n' ' ')）"
  fi
}

meta_bool() { # <name> <true|false>
  local block
  block="$(meta_block "$1")"
  if [ "$2" = "true" ]; then
    if printf '%s\n' "$block" | grep -Eq '\(type 0x12\)0xffffffff|"true"'; then
      ok "meta-data $1 = true（接受 (type 0x12)0xffffffff / 字符串 \"true\"）"
    else
      bad "meta-data $1 应为 true（实际片段: $(printf '%s' "$block" | tr '\n' ' ')）"
    fi
  else
    if printf '%s\n' "$block" | grep -Eq '\(type 0x12\)0x0([^0-9a-fA-F]|$)|"false"'; then
      ok "meta-data $1 = false"
    else
      bad "meta-data $1 应为 false（实际片段: $(printf '%s' "$block" | tr '\n' ' ')）"
    fi
  fi
}

meta_int xposedminversion 93
meta_bool xposedsharedprefs true
meta_bool xposedmodule true

# xposeddescription / xposedscope 是资源引用，确认 android:resource 存在即可（内容分别在 strings.xml / arrays.xml）
if printf '%s\n' "$(meta_block xposeddescription)" | grep -q 'android:resource'; then
  ok "xposeddescription 指向资源（@string/app_desc）"
else
  bad "xposeddescription 不是资源引用"
fi
if printf '%s\n' "$(meta_block xposedscope)" | grep -q 'android:resource'; then
  ok "xposedscope 指向资源（@array/xposed_scope）"
else
  bad "xposedscope 不是资源引用"
fi

# 打印关键项供人工核对（含 aapt 的原始类型化值）
printf '%s\n' "$TREE" | grep -A2 -E '"xposed(module|description|minversion|scope|sharedprefs)"' \
  | grep -E 'android:name|android:value|android:resource' | head -n 24 || true
echo "  说明: (type 0x10)0x5d = 93；(type 0x12)0xffffffff = true；@0x7f... 是资源引用"

# ---------------------------------------------------------------- 5) scope
echo
echo "[5/7] 作用域 xposed_scope 数组"
RES=""
if [ -n "$AAPT2" ] && [ -x "$AAPT2" ]; then
  RES="$("$AAPT2" dump resources "$APK" 2>/dev/null || true)"
fi
if [ -z "$RES" ]; then
  RES="$("$AAPT" dump resources "$APK" 2>/dev/null || true)"
fi
if printf '%s\n' "$RES" | grep -qF "com.netease.uuremote"; then
  ok "编译后的 xposed_scope 资源含 com.netease.uuremote"
else
  bad "资源 dump 里没找到 com.netease.uuremote（请人工核对 arrays.xml）"
fi

# ---------------------------------------------------------------- 6) 打包内容
echo
echo "[6/7] 打包内容（Xposed API 不应进包 / Provider / xposed_init）"
ENTRIES="$(unzip -Z1 "$APK" 2>/dev/null || true)"
if printf '%s\n' "$ENTRIES" | grep -qE 'de/robv/android/xposed|io/github/libxposed'; then
  bad "APK 内打进了 Xposed API 类（必须 compileOnly）"
else
  ok "未打包 Xposed API 类（compileOnly 生效）"
fi
contains "只读配置 Provider authority 存在" "$TREE" "com.dsh.uuremote.lsp.prefs"
if printf '%s\n' "$ENTRIES" | grep -q '^assets/xposed_init$'; then
  ok "APK 内存在 assets/xposed_init"
else
  bad "APK 内没有 assets/xposed_init"
fi

# ---------------------------------------------------------------- 7) 文件信息
echo
echo "[7/7] 文件信息"
ls -lh "$APK"
if command -v sha256sum >/dev/null 2>&1; then
  sha256sum "$APK"
fi

echo
echo "结果: PASS=$PASS FAIL=$FAIL"
if [ "$FAIL" -ne 0 ]; then
  echo "校验未通过" >&2
  exit 1
fi
echo "校验全部通过"
