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


if __name__ == "__main__":
    patch_flock(sys.argv[1])
    patch_require_builtin(sys.argv[1])
