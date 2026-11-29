#!/usr/bin/env python3
"""DSHA 包瘦身：把安卓上永远用不到的东西从 stage 目录里删掉。

删的都是"不会被执行"的东西：
  * sourcemap / 类型声明 / TS 源码 / 测试 / 文档 / 示例 / 其它平台预编译二进制

⚠️ 踩过的坑：不能按目录名"看起来像文档"就删。
   `yaml` 这个库有个 `dist/doc/` 目录，里面是真实代码（directives.js），
   早期把它当文档删了 → 运行时 `Cannot find module '../doc/directives.js'`，
   整包起不来。所以这里只删"测试类目录"，并且在删完之后**自动核对**
   所有 JS 里的相对引用，发现自己删掉了别人 require 的文件就报错退出。

用法: prune-dsh.py <stage/dsh 目录>
"""
import os
import re
import sys

# 只删这些目录（确认过是测试/CI 用，不会被 require）
DROP_DIR_PARTS = {
    "test", "tests", "__tests__", "__mocks__",
    "docs", "benchmark", "benchmarks",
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
BIN_EXT = (".node", ".so", ".dylib", ".dll", ".a", ".lib", ".exe")

JS_EXT = (".js", ".mjs", ".cjs")
DOC_NAME = re.compile(r"^(licen[cs]e|changelog|readme|authors|notice|history)([._-].*)?$", re.I)
REQ_PATTERNS = (
    re.compile(r"""require\(\s*['"](\.[^'"]+)['"]\s*\)"""),
    re.compile(r"""from\s+['"](\.[^'"]+)['"]"""),
    re.compile(r"""import\(\s*['"](\.[^'"]+)['"]\s*\)"""),
)


def keep(rel: str) -> bool:
    low = rel.replace(os.sep, "/").lower()
    base = low.rsplit("/", 1)[-1]
    parts = low.split("/")

    if any(p in DROP_DIR_PARTS for p in parts[:-1]):
        return False
    if low.endswith(DROP_EXT):
        return False
    # 只删"说明类"文件，而且不能是代码文件：
    # 早期版本用 startswith 判断，把 history.js / notice.js 这种真实代码误删了
    if DOC_NAME.match(base) and not base.endswith((".js", ".mjs", ".cjs", ".json", ".node", ".wasm")):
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


def resolve_candidates(root: str, from_file: str, spec: str):
    """把 './x' 这种相对引用解析成可能的绝对路径候选。"""
    base = os.path.dirname(from_file)
    target = os.path.normpath(os.path.join(base, spec))
    cands = [target]
    for ext in (".js", ".mjs", ".cjs", ".json", ".node"):
        cands.append(target + ext)
    for index in ("index.js", "index.mjs", "index.cjs", "index.json"):
        cands.append(os.path.join(target, index))
    return cands


def verify_relative_requires(root: str, deleted: set):
    """核对：剩下的 JS 里有没有引用被我们删掉的文件。"""
    errors = []
    warnings = 0
    checked = 0
    for dirpath, _dirs, files in os.walk(root):
        for f in files:
            if not f.endswith(JS_EXT):
                continue
            full = os.path.join(dirpath, f)
            try:
                with open(full, encoding="utf-8", errors="ignore") as fh:
                    code = fh.read()
            except OSError:
                continue
            if "./" not in code and ".." not in code:
                continue
            specs = set()
            for pat in REQ_PATTERNS:
                specs.update(pat.findall(code))
            rel_src = os.path.relpath(full, root).replace(os.sep, "/")
            # 整个包就是给别的平台的（如 @koromix/koffi-linux-x64），里面的引用不用管
            if OTHER_PLATFORM.search(rel_src):
                continue
            for spec in specs:
                # 类型声明引用（JSDoc 里的 import('../../types/x.d.ts')）运行时不需要
                if os.path.splitext(spec)[0].endswith(".d") or spec.endswith((".d.ts", ".d.mts", ".d.cts")):
                    continue
                if spec.endswith(BIN_EXT):
                    continue
                checked += 1
                cands = resolve_candidates(root, full, spec)
                if any(os.path.exists(c) for c in cands):
                    continue
                # 没解析到：是被我们删的，还是本来就缺？
                hit = None
                for c in cands:
                    rel = os.path.relpath(c, root).replace(os.sep, "/")
                    if rel in deleted:
                        hit = rel
                        break
                if hit:
                    errors.append((os.path.relpath(full, root), spec, hit))
                else:
                    warnings += 1
    return checked, errors, warnings


def main() -> int:
    if len(sys.argv) < 2:
        print("### HERMES: prune-dsh.py 需要目录参数")
        return 2
    root = sys.argv[1]
    before = after = 0
    removed = kept = 0
    deleted = set()

    for dirpath, _dirs, files in os.walk(root, topdown=True):
        rel_dir = os.path.relpath(dirpath, root)
        for f in files:
            full = os.path.join(dirpath, f)
            rel = f if rel_dir == "." else os.path.join(rel_dir, f)
            rel = rel.replace(os.sep, "/")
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
                    deleted.add(rel)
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

    checked, errors, warnings = verify_relative_requires(root, deleted)
    print(
        "### HERMES: 引用自检 查了 %d 处相对引用：误删 %d 处，本就缺 %d 处"
        % (checked, len(errors), warnings)
    )
    for src, spec, victim in errors[:20]:
        print("### HERMES:   !! %s 引用 %s（被删掉的是 %s）" % (src, spec, victim))
    if errors:
        print("### HERMES: ERROR 瘦身删到了有用的文件，构建中止（把对应规则放宽）")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
