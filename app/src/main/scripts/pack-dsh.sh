#!/bin/bash
# 在 CI 上从 npm 拉 DSHA 并打核心包（去界面/Office/浏览器/语音）
set -e
OUT="$1"
VER="${2:-0.2.0-rc.2}"
WORK="${3:-$PWD/build/dshpack}"
mkdir -p "$WORK"
if [ ! -d "$WORK/node_modules/@deepseek-ai/dsh" ]; then
  echo "### HERMES: npm install dsh@$VER"
  npm install --prefix "$WORK" --omit=dev --no-audit --no-fund "@deepseek-ai/dsh@$VER" >/dev/null 2>&1 || \
    npm install --prefix "$WORK" --omit=dev --no-audit --no-fund "@deepseek-ai/dsh@$VER"
fi
ROOT="$WORK/node_modules/@deepseek-ai/dsh"
test -d "$ROOT/lib" || { echo "### HERMES: ERROR dsh lib missing"; exit 1; }
mkdir -p "$(dirname "$OUT")"
STAGE="$WORK/stage"
rm -rf "$STAGE"; mkdir -p "$STAGE/dsh"
cp -r "$ROOT/lib" "$STAGE/dsh/lib"
cp "$ROOT/package.json" "$STAGE/dsh/package.json"
mkdir -p "$STAGE/dsh/node_modules/@deepseek-ai"
for d in "$WORK"/node_modules/@deepseek-ai/*; do
  n=$(basename "$d")
  case "$n" in
    dsh-client*|dsh-web-frontend|libreoffice*|dsh-office-to-pdf|dsh-experimental-browser-use*|dsh-experimental-computer-use*|dsh-experimental-speech*) continue ;;
  esac
  cp -r "$d" "$STAGE/dsh/node_modules/@deepseek-ai/$n"
done
# 第三方依赖（如果有）
if [ -d "$WORK/node_modules" ]; then
  for d in "$WORK"/node_modules/*; do
    [ -d "$d" ] || continue
    n=$(basename "$d")
    [ "$n" = "@deepseek-ai" ] && continue
    cp -r "$d" "$STAGE/dsh/node_modules/$n"
  done
fi

# --- 给安卓补一个纯 JS 版的 require-builtin 绑定（原版没有安卓二进制） ---
SHIM="$STAGE/dsh/node_modules/node-addon-require-builtin-android-arm64"
mkdir -p "$SHIM"
cat > "$SHIM/package.json" <<'JSON'
{"name":"node-addon-require-builtin-android-arm64","version":"0.0.0-hermes",
 "main":"index.js","private":true}
JSON
cat > "$SHIM/index.js" <<'JS'
'use strict';
// Hermes: 安卓上用纯 JS 顶替原生绑定（原包只提供 requireBuiltin 等三个函数）
const nodeModule = require('node:module');
const BUILTINS = new Set(nodeModule.builtinModules || []);

function normalize(id) {
  return typeof id === 'string' && id.startsWith('node:') ? id.slice(5) : id;
}
function requireBuiltin(moduleId) {
  const id = normalize(moduleId);
  if (!isAllowedInternalId(id)) throw new Error('refusing to require non-builtin id: ' + moduleId);
  return require(id);
}
function isAllowedInternalId(moduleId) {
  const id = normalize(moduleId);
  if (typeof id !== 'string' || id.length === 0) return false;
  return BUILTINS.has(id);
}
function getNativeBindingInfo() {
  // loader 要求：{mode, backend, abi}；backend 只能是 napi 或 nodeabi，
  // napi 的 abi 必须是 napi-v9（见 buildAbiTag）
  return { mode: 'hermes-js-shim', backend: 'napi', abi: 'napi-v9' };
}
function getBindingInfo() {
  return getNativeBindingInfo();
}
module.exports = { requireBuiltin, isAllowedInternalId, getNativeBindingInfo, getBindingInfo };
module.exports.default = module.exports;
JS
echo "### HERMES: require-builtin JS 替身已放入"

# --- ripgrep：官方包只发 linux/darwin/win32，安卓上没有 android-arm64 ---
# dsh-tool-fs-search 按 process.platform-arch 找 @vscode/ripgrep-<platform>-<arch>，
# 安卓上必然解析失败（glob/grep 全报 ripgrep launch failed）。
# linux-arm64 那份是静态 ELF，直接当 android-arm64 用。
RGLINUX="$WORK/node_modules/@vscode/ripgrep-linux-arm64"
if [ -d "$RGLINUX" ]; then
  RGDST="$STAGE/dsh/node_modules/@vscode/ripgrep-android-arm64"
  rm -rf "$RGDST"; mkdir -p "$RGDST/bin"
  cp "$RGLINUX/bin/rg" "$RGDST/bin/rg"
  chmod 755 "$RGDST/bin/rg"
  cat > "$RGDST/package.json" <<'JSON'
{"name":"@vscode/ripgrep-android-arm64","version":"1.18.0","private":true,
 "main":"bin/rg","bin":{"rg":"bin/rg"}}
JSON
  echo "### HERMES: ripgrep 安卓副本已放入（$(du -h "$RGDST/bin/rg" | cut -f1)）"
else
  echo "### HERMES: WARN 没找到 ripgrep-linux-arm64，glob/grep 在手机上不可用"
fi

python3 "$(dirname "$0")/patch-android.py" "$STAGE"

# --- 瘦身：删掉源码映射/类型声明/其它平台二进制（不影响任何运行时代码）---
echo "### HERMES: 瘦身前 stage 大小 $(du -sh "$STAGE/dsh" | cut -f1)"
python3 "$(dirname "$0")/prune-dsh.py" "$STAGE/dsh"
echo "### HERMES: 瘦身后 stage 大小 $(du -sh "$STAGE/dsh" | cut -f1)"

cd "$STAGE"
rm -f "$OUT"
zip -rq9 "$OUT" dsh
echo "### HERMES: dsh-core.zip = $(du -h "$OUT" | cut -f1) （stage $(du -sh dsh | cut -f1)）"
