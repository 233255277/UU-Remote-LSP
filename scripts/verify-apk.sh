#!/usr/bin/env bash
# 校验 libxposed API 102 modern release APK：
#   签名 / 包名与 SDK / META-INF/xposed 元数据 / XposedProvider / 类打包边界 / 文件信息。
# 工具探测顺序：ARM64 静态工具（/root/workspace/tools/arm64/build-tools）→ SDK build-tools → PATH，
# 每个候选都用 version/--version/-v/help 探针确认真能执行（aarch64 主机上 SDK build-tools 的
# aapt/aapt2 是 x86_64，直接执行会 exec format error / Syntax error，不能只看 -x 权限）。
# apkanalyzer 来自 cmdline-tools，用于检查 DEX 里“定义了哪些类”。
# 可用环境变量覆盖：APKSIGNER=... AAPT=... APKANALYZER=... bash scripts/verify-apk.sh
set -euo pipefail
cd "$(dirname "$0")/.."

SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/root/workspace/android-sdk}}"
ARM64_BUILD_TOOLS="${ARM64_BUILD_TOOLS:-/root/workspace/tools/arm64/build-tools}"
BT=""
if [ -d "$SDK_ROOT/build-tools" ]; then
  BT="$(ls -d "$SDK_ROOT"/build-tools/*/ 2>/dev/null | sort -V | tail -n 1 || true)"
  BT="${BT%/}"
fi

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
if [ -n "${APKANALYZER:-}" ] && [ -x "$APKANALYZER" ]; then
  :
elif [ -x "$SDK_ROOT/cmdline-tools/latest/bin/apkanalyzer" ]; then
  APKANALYZER="$SDK_ROOT/cmdline-tools/latest/bin/apkanalyzer"
else
  APKANALYZER="$(command -v apkanalyzer 2>/dev/null || true)"
fi

if [ -z "$APKSIGNER" ]; then
  echo "找不到可执行的 apksigner（SDK build-tools / PATH）" >&2; exit 1
fi
if [ -z "$AAPT" ]; then
  echo "找不到可执行的 aapt。aarch64 主机请先运行 bash scripts/bootstrap.sh 下载 arm64 工具，或手动指定：" >&2
  echo "  AAPT=$ARM64_BUILD_TOOLS/aapt bash scripts/verify-apk.sh" >&2
  exit 1
fi
command -v unzip >/dev/null 2>&1 || { echo "找不到 unzip" >&2; exit 1; }

APK="$(ls app/build/outputs/apk/release/*.apk 2>/dev/null | head -n 1 || true)"
[ -n "$APK" ] || { echo "找不到 modern release APK（app/build/outputs/apk/release/），请先运行 ./build.sh" >&2; exit 1; }

PASS=0
FAIL=0
ok() { PASS=$((PASS + 1)); printf '  [PASS] %s\n' "$1"; }
bad() { FAIL=$((FAIL + 1)); printf '  [FAIL] %s\n' "$1"; }
contains() { # <label> <text> <needle>
  if grep -qF -- "$3" <<< "$2"; then ok "$1"; else bad "$1（未找到: $3）"; fi
}

echo "APK: $APK"
echo "apksigner: $APKSIGNER"
echo "aapt:      $AAPT"
echo "apkanalyzer: ${APKANALYZER:-（不可用）}"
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

# ---------------------------------------------------------------- 3) libxposed 模块元数据
echo
echo "[3/7] META-INF/xposed（libxposed API 102 module metadata）"
JAVA_INIT="$(unzip -p "$APK" META-INF/xposed/java_init.list 2>/dev/null | tr -d '\r\n' || true)"
if [ "$JAVA_INIT" = "com.dsh.uuremote.lsp.ModuleMain" ]; then
  ok "java_init.list -> com.dsh.uuremote.lsp.ModuleMain"
else
  bad "java_init.list 内容异常: '$JAVA_INIT'"
fi
MODULE_PROP="$(unzip -p "$APK" META-INF/xposed/module.prop 2>/dev/null | tr -d '\r' || true)"
printf '%s\n' "$MODULE_PROP" | sed 's/^/  /' || true
if grep -qx 'minApiVersion=102' <<< "$MODULE_PROP"; then ok "module.prop minApiVersion=102"; else bad "module.prop 缺少 minApiVersion=102"; fi
if grep -qx 'targetApiVersion=102' <<< "$MODULE_PROP"; then ok "module.prop targetApiVersion=102"; else bad "module.prop 缺少 targetApiVersion=102"; fi
if grep -qx 'staticScope=true' <<< "$MODULE_PROP"; then ok "module.prop staticScope=true"; else bad "module.prop 缺少 staticScope=true"; fi
SCOPE_LIST="$(unzip -p "$APK" META-INF/xposed/scope.list 2>/dev/null | tr -d '\r' || true)"
contains "scope.list 含 com.netease.uuremote" "$SCOPE_LIST" "com.netease.uuremote"

# ---------------------------------------------------------------- 4) manifest
echo
echo "[4/7] AndroidManifest（libxposed 服务 Provider / 无 legacy Xposed 元数据）"
TREE="$("$AAPT" dump xmltree "$APK" AndroidManifest.xml 2>/dev/null)"
contains "XposedProvider 已声明" "$TREE" '"io.github.libxposed.service.XposedProvider"'
contains "XposedService authority 正确" "$TREE" '"com.dsh.uuremote.lsp.XposedService"'
if grep -qE '"xposed(module|description|minversion|scope|sharedprefs)"' <<< "$TREE"; then
  bad "manifest 仍包含 legacy xposed* meta-data"
else
  ok "manifest 不含 legacy xposed* meta-data"
fi
if grep -q 'com.dsh.uuremote.lsp.prefs' <<< "$TREE"; then
  bad "manifest 仍包含旧的只读配置 Provider authority"
else
  ok "旧的 PrefsProvider authority 已移除"
fi
printf '%s\n' "$TREE" | grep -A6 '"io.github.libxposed.service.XposedProvider"' | grep -E 'android:name|android:authorities|android:exported' | sed 's/^/  /' || true

# ---------------------------------------------------------------- 5) 打包边界/类
echo
echo "[5/7] DEX 类定义（apkanalyzer）：libxposed API 不应进包、service 必须进包、无 legacy Xposed 类"
ENTRIES="$(unzip -Z1 "$APK" 2>/dev/null || true)"
if grep -qx 'assets/xposed_init' <<< "$ENTRIES"; then
  bad "APK 仍包含 legacy assets/xposed_init"
else
  ok "未包含 legacy assets/xposed_init"
fi
if [ -z "$APKANALYZER" ]; then
  bad "找不到 apkanalyzer，无法检查 DEX 类定义（请安装 cmdline-tools 或设置 APKANALYZER）"
else
  CLASSES="$("$APKANALYZER" dex packages "$APK" 2>/dev/null || true)"
  if [ -z "$CLASSES" ]; then
    bad "apkanalyzer 无法读取 DEX 类清单"
  else
    if grep -qE '^C d .*io\.github\.libxposed\.api\.' <<< "$CLASSES"; then
      bad "APK 定义了 libxposed API 类（必须 compileOnly，由框架提供）"
    else
      ok "APK 未定义 libxposed API 类（compileOnly/框架提供；仅引用）"
    fi
    if grep -qE '^C d .*de\.robv\.android\.xposed\.' <<< "$CLASSES"; then
      bad "APK 定义了 legacy Xposed 类，迁移不完整"
    else
      ok "APK 未定义 legacy Xposed 类"
    fi
    for cls in io.github.libxposed.service.XposedService io.github.libxposed.service.XposedProvider io.github.libxposed.service.IXposedService io.github.libxposed.service.RemotePreferences com.dsh.uuremote.lsp.ModuleMain; do
      if grep -qE "^C d .*[[:space:]]${cls//./\\.}$" <<< "$CLASSES"; then
        ok "已定义 $cls"
      else
        bad "缺少类定义 $cls"
      fi
    done
  fi
fi

# ---------------------------------------------------------------- 6) APK 内容
echo
echo "[6/7] APK 内容（META-INF/xposed、API provider、无旧配置文件）"
for f in META-INF/xposed/java_init.list META-INF/xposed/module.prop META-INF/xposed/scope.list; do
  if grep -qxF "$f" <<< "$ENTRIES"; then ok "包含 $f"; else bad "缺少 $f"; fi
done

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
