#!/usr/bin/env python3
"""安卓补丁：把 DSHA 里缺的原生能力换成等价 JS（在打包阶段应用）。

1) node-addon-system/lib/flock.js —— 安卓没有 flock，单进程直接放行
2) node-addon-require-builtin —— 由 pack-dsh.sh 生成的 JS 替身负责
"""
import sys
import os


def patch_flock(stage: str) -> None:
    p = os.path.join(
        stage, "dsh/node_modules/@deepseek-ai/node-addon-system/lib/flock.js"
    )
    if not os.path.exists(p):
        print("### HERMES: flock.js 不存在，跳过")
        return
    s = open(p, encoding="utf-8").read()
    anchor = "    if (platform !== 'linux' && platform !== 'darwin') {"
    if "android 单进程" in s:
        print("### HERMES: flock 已打过补丁")
        return
    if anchor not in s:
        print("### HERMES: WARN flock 锚点没找到")
        return
    ins = (
        "    if (platform === 'android') {\n"
        "        // android 单进程：没有 flock，直接放行（不做跨进程互斥）\n"
        "        binding = { tryLock(_fd, cb) { cb(0); } };\n"
        "        return binding;\n"
        "    }\n"
    )
    open(p, "w", encoding="utf-8").write(s.replace(anchor, ins + anchor, 1))
    print("### HERMES: flock 安卓分支已打")




REQUIRE_BUILTIN_JS = """'use strict';
// Hermes: 安卓上没有原生绑定，这里直接给出等价实现，绕开 node-addon-native-custom-loader
const nodeModule = require('node:module');
const BUILTINS = new Set(nodeModule.builtinModules || []);
function normalize(id) {
  return typeof id === 'string' && id.startsWith('node:') ? id.slice(5) : id;
}
function isAllowedInternalId(moduleId) {
  const id = normalize(moduleId);
  if (typeof id !== 'string' || id.length === 0) return false;
  // Node 内部模块（internal/...）在 --expose-internals 下可直接 require
  if (id.startsWith('internal/')) return true;
  return BUILTINS.has(id);
}
function requireBuiltin(moduleId) {
  const id = normalize(moduleId);
  if (!isAllowedInternalId(id)) throw new Error('refusing to require non-builtin id: ' + moduleId);
  return require(id);
}
function getBindingInfo() {
  return { mode: 'hermes-js', backend: 'napi', abi: 'napi-v9' };
}
function getNativeBindingInfo() { return getBindingInfo(); }
module.exports = { requireBuiltin, isAllowedInternalId, getBindingInfo, getNativeBindingInfo };
module.exports.default = module.exports;
"""


def patch_require_builtin(stage: str) -> None:
    """把 require-builtin 换成纯 JS 实现，彻底不依赖原生加载器。"""
    p = os.path.join(stage, "dsh/node_modules/node-addon-require-builtin/lib/index.js")
    if not os.path.exists(p):
        print("### HERMES: require-builtin 不存在，跳过")
        return
    open(p, "w", encoding="utf-8").write(REQUIRE_BUILTIN_JS)
    print("### HERMES: require-builtin 已换成纯 JS 实现")


def patch_session_hardlink(stage: str) -> None:
    """安卓上 Selinux 拒绝硬链接（EACCES），会话落盘因此失败。

    DSHA 用「临时文件 + link()」保证原子发布；这里在 link 被拒时改用 rename()，
    同一目录下 rename 同样是原子的，语义等价。
    """
    p = os.path.join(
        stage, "dsh/node_modules/@deepseek-ai/dsh-session-persistence-jsonl/lib/index.js"
    )
    if not os.path.exists(p):
        print("### HERMES: session-persistence 不存在，跳过")
        return
    s = open(p, encoding="utf-8").read()
    if "Hermes/Android" in s:
        print("### HERMES: 会话落盘补丁已打过")
        return
    changed = 0

    # 1) import 里补上 rename
    old_import = 'import { link, lstat, mkdir, mkdtemp, open, readFile, readdir, realpath, rm, stat, truncate } from "node:fs/promises";'
    new_import = 'import { link, lstat, mkdir, mkdtemp, open, readFile, readdir, realpath, rename, rm, stat, truncate } from "node:fs/promises";'
    if old_import in s:
        s = s.replace(old_import, new_import, 1)
        changed += 1

    # 2) 建会话日志时的 link → rename 兜底
    old2 = """		let linked = false;
		try {
			await link(tmp, finalPath);
			linked = true;
		} finally {"""
    new2 = """		let linked = false;
		try {
			await link(tmp, finalPath);
			linked = true;
		} catch (hermesLinkErr) {
			// Hermes/Android: 硬链接被拒（EACCES），改用 rename（同目录原子）
			await rename(tmp, finalPath);
			linked = true;
		} finally {"""
    if old2 in s:
        s = s.replace(old2, new2, 1)
        changed += 1

    # 3) 发布 current 指针时的 link → rename 兜底
    old3 = """	try {
		await internals.fs.link(staged, currentPath);
	} catch (error) {
		/* v8 ignore else -- a non-collision filesystem error propagates unchanged. */
		if (isEEXIST(error)) return false;
		/* v8 ignore next -- the filesystem error is already complete. */
		throw error;
	}"""
    new3 = """	try {
		await internals.fs.link(staged, currentPath);
	} catch (error) {
		if (isEEXIST(error)) return false;
		// Hermes/Android: 硬链接被拒时改用 rename（同目录原子）
		try {
			await internals.fs.rename(staged, currentPath);
		} catch (hermesErr2) {
			if (isEEXIST(hermesErr2)) return false;
			throw hermesErr2;
		}
	}"""
    if old3 in s:
        s = s.replace(old3, new3, 1)
        changed += 1

    if changed == 0:
        print("### HERMES: WARN 会话落盘补丁一处锚点都没命中")
        return
    open(p, "w", encoding="utf-8").write(s)
    print("### HERMES: 会话落盘补丁已打（%d 处）" % changed)


def patch_android_shell(stage: str) -> None:
    """把写死的 "bash" 换成可配置的 shell（安卓上用 /system/bin/sh）。

    安卓 10+ 不允许执行 App 私有目录里的文件（execve EACCES），
    所以"给私有目录放个 bash 入口"这条路走不通，只能直接指到系统里的 sh。
    """
    targets = [
        "dsh/node_modules/@deepseek-ai/dsh-bash-local/lib/index.js",
        "dsh/node_modules/@deepseek-ai/dsh-bash-sandbox/lib/index.js",
    ]
    done = 0
    for rel in targets:
        p = os.path.join(stage, rel)
        if not os.path.exists(p):
            print("### HERMES: 没有 %s（跳过）" % rel)
            continue
        s = open(p, encoding="utf-8").read()
        if "DSH_SHELL" in s:
            print("### HERMES: %s 已打过 shell 补丁" % rel)
            continue
        old = '\t\t\t"bash",\n'
        new = '\t\t\t(process.env.DSH_SHELL || "bash"),\n'
        if old in s:
            s = s.replace(old, new, 1)
            open(p, "w", encoding="utf-8").write(s)
            done += 1
    print("### HERMES: 安卓 shell 补丁已打（%d 处，命令走 DSH_SHELL）" % done)


if __name__ == "__main__":
    patch_flock(sys.argv[1])
    patch_require_builtin(sys.argv[1])
    patch_session_hardlink(sys.argv[1])
    patch_android_shell(sys.argv[1])
