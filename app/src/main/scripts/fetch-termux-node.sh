#!/bin/bash
# 取 Termux 的 Android 原生 Node（aarch64）及其依赖库
# 用法: fetch-termux-node.sh <jniLibs输出目录> <assets输出目录>
#
# 体积纪律（重要）：安卓安装包里放不了软链接，而 Termux 的库大量是
# libicudata.so -> .so.79 -> .so.79.1 这种链式快捷方式。以前用 cp -L
# 每个名字都拷一份真实内容，同一个 33MB 的 ICU 数据被塞了三遍。
# 现在只拷真实文件一份，其余名字写进 links.txt，第一次启动时再建软链接。
set -e
JNI_DST="$1"; ASSETS_DST="$2"
BASE="https://mirrors.tuna.tsinghua.edu.cn/termux/apt/termux-main/pool/main"
WORK="$(mktemp -d)"
mkdir -p "$JNI_DST" "$ASSETS_DST/lib"

pick() {  # pick <pool-subdir> <pkg-prefix>
  local url="$BASE/$1/"
  curl -sL --max-time 30 "$url" | grep -oE "${2}[^\"/]*_aarch64\\.deb" | sort -u | tail -1
}

fetch() { # fetch <pool-subdir> <pkg-prefix>
  local sub="$1" pre="$2" name
  name=$(pick "$sub" "$pre")
  if [ -z "$name" ]; then echo "### HERMES: WARN no package for $pre"; return 0; fi
  echo "### HERMES: fetch $name"
  curl -sL -o "$WORK/$name" "$BASE/$sub/$name"
  dpkg-deb -x "$WORK/$name" "$WORK/x"
}

fetch n/nodejs nodejs
fetch z/zlib zlib
fetch c/c-ares c-ares
fetch libs/libsqlite libsqlite

fetch libf/libffi libffi
fetch o/openssl openssl
fetch libi/libicu libicu
fetch libc/libc++ libc++
fetch l/libandroid-support libandroid-support


NODE="$(find "$WORK/x" -path '*bin/node' -type f | head -1)"
if [ -z "$NODE" ]; then echo "### HERMES: ERROR node binary not found"; exit 1; fi
cp "$NODE" "$JNI_DST/libnodebin.so"
chmod +x "$JNI_DST/libnodebin.so"
echo "### HERMES: node $(stat -c%s "$JNI_DST/libnodebin.so") bytes"

# --- 依赖库：真实文件只存一份，别的名字记进 links.txt ---
rm -rf "$ASSETS_DST/lib"
mkdir -p "$ASSETS_DST/lib"
MAN="$ASSETS_DST/lib/links.txt"
RAW="$WORK/links.raw"
: > "$RAW"

# 注意这里故意不加 -L：要看到“名字”（软链接自己的路径），再 readlink -f 找真身
find "$WORK/x" -path '*usr/lib*' 2>/dev/null | while read -r f; do
  [ -e "$f" ] || continue
  real=$(readlink -f "$f" 2>/dev/null) || continue
  [ -f "$real" ] || continue
  name=$(basename "$f")
  base=$(basename "$real")
  case "$base" in
    *.cmake|Makefile.inc|*.pc|*.la) continue ;;   # 构建用的杂项，不进包
  esac
  if [ ! -f "$ASSETS_DST/lib/$base" ]; then
    cp -L "$real" "$ASSETS_DST/lib/$base"
  fi
  if [ "$name" != "$base" ]; then
    printf '%s\t%s\n' "$name" "$base" >> "$RAW"
  fi
done

# 兜底：包里只给了带版本号的文件（如 libz.so.1.4）而没有快捷方式时，
# 按“运行时真正会去要的名字”补一条映射，绝不复制第二份内容。
for need in libz.so.1 libcares.so libsqlite3.so libffi.so libssl.so.3 libcrypto.so.3; do
  if [ ! -f "$ASSETS_DST/lib/$need" ]; then
    cand=$(ls "$ASSETS_DST/lib" 2>/dev/null | grep -E "^${need}(\.|$)" | head -1)
    if [ -n "$cand" ] && [ "$cand" != "$need" ]; then
      printf '%s\t%s\n' "$need" "$cand" >> "$RAW"
    fi
  fi
done

sort -u "$RAW" > "$MAN"
rm -f "$RAW"

echo "### HERMES: 库文件 $(ls "$ASSETS_DST/lib" | grep -v '^links.txt$' | wc -l) 个，软链接清单 $(wc -l < "$MAN") 条"
echo "### HERMES: links.txt 内容："
cat "$MAN"
echo "### HERMES: 库总共 $(du -sh "$ASSETS_DST/lib" | cut -f1)"
echo "### HERMES: termux node ready"
