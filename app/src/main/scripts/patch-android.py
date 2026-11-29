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


if __name__ == "__main__":
    patch_flock(sys.argv[1])
