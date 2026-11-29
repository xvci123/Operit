#!/usr/bin/env python3
"""DSHA 包瘦身：把安卓上永远用不到的东西从 stage 目录里删掉。

删的都是“不会被执行”的东西：
  * sourcemap / 类型声明 / TS 源码 / 文档 / 测试
  * 其它平台（linux-x64、darwin、win32…）的预编译二进制
  * 语音合成用的 sherpa-onnx-linux-x64（33MB 的 Linux 可执行文件）
运行时一行 JS 都不少，纯粹去重复和无用文件。

用法: prune-dsh.py <stage/dsh 目录>
"""
import os
import re
import sys

DROP_DIR_PARTS = {
    "test", "tests", "__tests__", "__mocks__", "docs", "doc",
    "example", "examples", "benchmark", "benchmarks",
    ".github", ".git", ".circleci", ".vscode",
}
DROP_EXT = (
    ".map", ".d.ts", ".d.mts", ".d.cts", ".ts", ".mts", ".cts",
    ".md", ".markdown", ".flow", ".tgz", ".pdb", ".obj", ".cc", ".h",
)
# 整个包都是 Linux 可执行文件的，直接不要
DROP_PKG_PARTS = ("sherpa-onnx-linux-x64", "onnxruntime-linux-x64")
OTHER_PLATFORM = re.compile(
    r"(linux-x64|linux-arm64|linux-armv7|linux-arm|linuxmusl|darwin|macos|win32|windows|"
    r"freebsd|openbsd|sunos|android-x64|x64-unknown|musl-arm|win-arm64)",
    re.I,
)
BIN_EXT = (".node", ".so", ".dylib", ".dll", ".a", ".lib", ".exe", ".dll.node")


def keep(rel: str) -> bool:
    low = rel.replace(os.sep, "/").lower()
    base = low.rsplit("/", 1)[-1]
    parts = low.split("/")

    if any(p in DROP_DIR_PARTS for p in parts[:-1]):
        return False
    if low.endswith(DROP_EXT):
        return False
    if base.startswith(("license", "licence", "changelog", "readme", "authors", "notice", "history")):
        return False
    if any(b in low for b in DROP_PKG_PARTS):
        return False
    # node-pty / koffi 这类预编译目录：只要安卓的
    if "prebuilds/" in low:
        i = parts.index("prebuilds")
        plat = parts[i + 1] if i + 1 < len(parts) else ""
        if not plat.startswith("android"):
            return False
    # 其它平台的二进制
    if low.endswith(BIN_EXT) and OTHER_PLATFORM.search(low):
        return False
    return True


def main() -> int:
    if len(sys.argv) < 2:
        print("### HERMES: prune-dsh.py 需要目录参数")
        return 2
    root = sys.argv[1]
    before = after = 0
    removed = kept = 0
    for dirpath, _dirs, files in os.walk(root, topdown=True):
        rel_dir = os.path.relpath(dirpath, root)
        for f in files:
            full = os.path.join(dirpath, f)
            rel = f if rel_dir == "." else os.path.join(rel_dir, f)
            try:
                size = os.path.getsize(full)
            except OSError:
                continue
            before += size
            if keep(rel):
                after += size
                kept += 1
            else:
                try:
                    os.remove(full)
                    removed += 1
                except OSError:
                    after += size
                    kept += 1
    # 清掉空目录
    for dirpath, _dirs, files in os.walk(root, topdown=False):
        if os.path.abspath(dirpath) == os.path.abspath(root):
            continue
        try:
            if not os.listdir(dirpath):
                os.rmdir(dirpath)
        except OSError:
            pass
    print(
        "### HERMES: 瘦身 保留 %d 个 %.1fMB，删除 %d 个，省下 %.1fMB"
        % (kept, after / 1e6, removed, (before - after) / 1e6)
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
