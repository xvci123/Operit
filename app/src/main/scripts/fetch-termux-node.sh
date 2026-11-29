#!/bin/bash
# 取 Termux 的 Android 原生 Node（aarch64）及其依赖库
# 用法: fetch-termux-node.sh <jniLibs输出目录> <assets输出目录>
#
# 两条纪律：
# 1) 体积：安卓安装包里放不了软链接，Termux 的库大量是
#    libicudata.so -> .so.79 -> .so.79.1 这种链式快捷方式。
#    只存唯一真实文件，其余名字写进 links.txt，启动时现建软链接。
# 2) 不许静默失败：镜像站抽风是常态（实测目录页 30 秒超时会取不到包名），
#    所以有重试、有备用镜像、有仓库内预置副本，最后还有 ELF 依赖硬校验——
#    缺库就让构建失败，而不是让用户装一个开不了机的包。
set -euo pipefail

JNI_DST="$1"; ASSETS_DST="$2"
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
MIRRORS=(
  "https://mirrors.tuna.tsinghua.edu.cn/termux/apt/termux-main/pool/main"
  "https://packages.termux.dev/apt/termux-main/pool/main"
  "https://mirrors.ustc.edu.cn/termux/apt/termux-main/pool/main"
)
WORK="$(mktemp -d)"
mkdir -p "$JNI_DST" "$ASSETS_DST/lib"

pick() {  # pick <pool-subdir> <pkg-prefix> -> 输出 "文件名|镜像前缀"
  local sub="$1" pre="$2" base name try
  for base in "${MIRRORS[@]}"; do
    for try in 1 2 3; do
      name=$(curl -sL --max-time 25 --retry 2 "$base/$sub/" 2>/dev/null \
             | grep -oE "${pre}[^\"/]*_aarch64\\.deb" | sort -u | tail -1 || true)
      if [ -n "$name" ]; then
        echo "$name|$base"
        return 0
      fi
      sleep 2
    done
  done
  return 1
}

fetch() { # fetch <pool-subdir> <pkg-prefix>
  # 每个包：三个镜像 × 各 3 次，任一次成功就停。
  # 全都失败时只警告不退出——真缺库最后会被 verify-elf-libs.py 抓住，
  # 但网络抽风不该让整轮构建白等十分钟。
  local sub="$1" pre="$2" hit name base try ok=0
  if ! hit=$(pick "$sub" "$pre"); then
    echo "### HERMES: WARN 取不到 $pre 的包名（三个镜像都没响应）"
    return 0
  fi
  name="${hit%%|*}"
  for base in "${MIRRORS[@]}"; do
    for try in 1 2 3; do
      echo "### HERMES: fetch $name ($(echo "$base" | sed 's#.*//\([^/]*\).*#\1#')) 第 $try 次"
      if curl -sL --max-time 300 --retry 2 --retry-delay 2 -o "$WORK/$name" "$base/$sub/$name" \
         && [ -s "$WORK/$name" ] && dpkg-deb -x "$WORK/$name" "$WORK/x" 2>/dev/null; then
        ok=1
        break 2
      fi
      sleep 3
    done
  done
  if [ "$ok" != 1 ]; then
    echo "### HERMES: WARN $name 始终没下下来，跳过"
    rm -f "$WORK/$name"
  fi
  return 0
}

fetch n/nodejs nodejs
fetch z/zlib zlib
fetch c/c-ares c-ares
fetch libs/libsqlite libsqlite
fetch libf/libffi libffi
fetch o/openssl openssl
fetch libi/libicu libicu
fetch libc/libc++ libc++


NODE="$(find "$WORK/x" -path '*bin/node' -type f | head -1)"
if [ -z "$NODE" ]; then echo "### HERMES: ERROR 没取到 node 可执行文件"; exit 1; fi
cp "$NODE" "$JNI_DST/libnodebin.so"
chmod +x "$JNI_DST/libnodebin.so"
echo "### HERMES: node $(stat -c%s "$JNI_DST/libnodebin.so") bytes"

# --- 依赖库：真实文件只存一份，别的名字记进 links.txt ---
rm -rf "$ASSETS_DST/lib"
mkdir -p "$ASSETS_DST/lib"
MAN="$ASSETS_DST/lib/links.txt"
RAW="$WORK/links.raw"
: > "$RAW"

# 故意不加 -L：要看到“名字”（软链接自己的路径），再 readlink -f 找真身
find "$WORK/x" -path '*usr/lib*' 2>/dev/null | while read -r f; do
  [ -e "$f" ] || continue
  real=$(readlink -f "$f" 2>/dev/null) || continue
  [ -f "$real" ] || continue
  name=$(basename "$f")
  base=$(basename "$real")
  case "$base" in
    *.cmake|Makefile.inc|*.pc|*.la|pkgIndex.tcl|pkgdata.inc) continue ;;
  esac
  if [ ! -f "$ASSETS_DST/lib/$base" ]; then
    cp -L "$real" "$ASSETS_DST/lib/$base"
  fi
  if [ "$name" != "$base" ]; then
    printf '%s\t%s\n' "$name" "$base" >> "$RAW"
  fi
done

# 兜底：包里只给了带版本号的文件而没有快捷方式时，按“运行时真正会要的名字”补映射
for need in libz.so.1 libcares.so libsqlite3.so libffi.so libssl.so.3 libcrypto.so.3 libc++_shared.so; do
  if [ ! -f "$ASSETS_DST/lib/$need" ]; then
    cand=$(ls "$ASSETS_DST/lib" 2>/dev/null | grep -E "^${need}(\.|$)" | head -1 || true)
    if [ -n "$cand" ] && [ "$cand" != "$need" ]; then
      printf '%s\t%s\n' "$need" "$cand" >> "$RAW"
    fi
  fi
done

# libc++ 拉不到时用仓库内预置副本（必须是 Termux 那份，NDK 的 ABI 不是一回事）
if [ ! -f "$ASSETS_DST/lib/libc++_shared.so" ]; then
  if [ -f "$SCRIPT_DIR/prebuilt/libc++_shared.so" ]; then
    cp "$SCRIPT_DIR/prebuilt/libc++_shared.so" "$ASSETS_DST/lib/libc++_shared.so"
    echo "### HERMES: WARN libc++ 没拉下来，改用仓库内预置副本"
  else
    echo "### HERMES: ERROR 既没拉到 libc++ 也没有预置副本"
    exit 1
  fi
fi

sort -u "$RAW" > "$MAN"
rm -f "$RAW"

echo "### HERMES: 库文件 $(ls "$ASSETS_DST/lib" | grep -v '^links.txt$' | wc -l) 个，软链接清单 $(wc -l < "$MAN") 条"
echo "### HERMES: links.txt 内容："
cat "$MAN"
echo "### HERMES: 库总共 $(du -sh "$ASSETS_DST/lib" | cut -f1)"

# --- 根证书：安卓的根证书库 Node/OpenSSL 读不到，必须自备一份 ---
if [ -f "$SCRIPT_DIR/prebuilt/cacert.pem" ]; then
  cp "$SCRIPT_DIR/prebuilt/cacert.pem" "$ASSETS_DST/cacert.pem"
  echo "### HERMES: CA 证书 $(grep -c 'BEGIN CERTIFICATE' "$ASSETS_DST/cacert.pem") 张"
else
  echo "### HERMES: WARN 没有 prebuilt/cacert.pem，HTTPS 会失败"
fi

# --- 硬校验：node 需要的每个库都得能找到，否则直接失败 ---
if ! python3 "$SCRIPT_DIR/verify-elf-libs.py" "$JNI_DST/libnodebin.so" "$ASSETS_DST/lib"; then
  echo "### HERMES: ERROR 依赖库不全，构建中止"
  exit 1
fi
echo "### HERMES: termux node ready"
