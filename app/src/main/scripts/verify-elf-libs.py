#!/usr/bin/env python3
"""校验 node 可执行文件（以及它带的每个 .so）的动态依赖是否都能找到。

用法: verify-elf-libs.py <可执行文件> <库目录>

库目录里的“名字”可以是真实文件，也可以出现在 links.txt 的映射里
（安卓安装包塞不进软链接，运行时才建）。

有缺失就退出码 1。宁可让构建失败，也不要在手机上装一个开不了机的包。
"""
import os
import struct
import sys


def elf_needed(path):
    """返回 ELF 的直接依赖库名列表；不是 ELF 就返回 None。"""
    with open(path, "rb") as f:
        data = f.read()
    if len(data) < 64 or data[:4] != b"\x7fELF":
        return None
    if data[4] != 2:  # 只要 64 位
        return None
    endian = "<" if data[5] == 1 else ">"
    e_phoff = struct.unpack_from(endian + "Q", data, 0x20)[0]
    e_phentsize = struct.unpack_from(endian + "H", data, 0x36)[0]
    e_phnum = struct.unpack_from(endian + "H", data, 0x38)[0]

    loads = []
    dyn = None
    for i in range(e_phnum):
        off = e_phoff + i * e_phentsize
        p_type = struct.unpack_from(endian + "I", data, off)[0]
        p_offset = struct.unpack_from(endian + "Q", data, off + 0x08)[0]
        p_vaddr = struct.unpack_from(endian + "Q", data, off + 0x10)[0]
        p_filesz = struct.unpack_from(endian + "Q", data, off + 0x20)[0]
        if p_type == 1:      # PT_LOAD
            loads.append((p_vaddr, p_offset, p_filesz))
        elif p_type == 2:    # PT_DYNAMIC
            dyn = (p_offset, p_filesz)
    if not dyn:
        return None

    def vaddr_to_off(v):
        for va, off, size in loads:
            if va <= v < va + size:
                return off + (v - va)
        return None

    dyn_off, dyn_size = dyn
    needed_offsets = []
    strtab_vaddr = None
    for i in range(dyn_size // 16):
        tag, val = struct.unpack_from(endian + "QQ", data, dyn_off + i * 16)
        if tag == 0:
            break
        if tag == 1:
            needed_offsets.append(val)
        elif tag == 5:
            strtab_vaddr = val
    if strtab_vaddr is None:
        return []
    base = vaddr_to_off(strtab_vaddr)
    if base is None:
        return []
    names = []
    for n in needed_offsets:
        start = base + n
        end = data.find(b"\x00", start)
        if end < 0:
            continue
        names.append(data[start:end].decode("utf-8", "replace"))
    return names


def main():
    if len(sys.argv) < 3:
        print("### HERMES: verify-elf-libs.py 需要 <可执行文件> <库目录>")
        return 2
    exe, libdir = sys.argv[1], sys.argv[2]

    available = set()
    for n in os.listdir(libdir):
        available.add(n)
    manifest = os.path.join(libdir, "links.txt")
    if os.path.exists(manifest):
        with open(manifest, encoding="utf-8") as f:
            for line in f:
                parts = line.strip().split("\t")
                if len(parts) == 2:
                    available.add(parts[0])

    # 系统自带的不算缺失（安卓运行时提供）
    system_ok = {
        "libc.so", "libm.so", "libdl.so", "liblog.so", "libstdc++.so",
        "libandroid.so", "libz.so", "libc++_shared.so",
    }
    # 但 libc++_shared 必须我们自己提供（不是系统库）
    system_ok.discard("libc++_shared.so")

    checked = {}
    missing = {}

    def walk(path, who, seen):
        if path in seen:
            return
        seen.add(path)
        needed = elf_needed(path)
        if needed is None:
            return
        for n in needed:
            checked[n] = checked.get(n, 0) + 1
            if n in available:
                target = os.path.join(libdir, n)
                if os.path.exists(target):
                    walk(target, n, seen)
                continue
            if n in system_ok:
                continue
            missing.setdefault(n, set()).add(who)

    walk(exe, os.path.basename(exe), set())

    print("### HERMES: 依赖检查 需要 %d 个，库目录提供 %d 个名字" % (len(checked), len(available)))
    for n in sorted(checked):
        flag = "OK " if (n in available or n in system_ok) else "缺 "
        print("### HERMES:   %s %s" % (flag, n))
    if missing:
        print("### HERMES: ERROR 缺少依赖库：")
        for n, who in sorted(missing.items()):
            print("### HERMES:   %s  （被 %s 需要）" % (n, ", ".join(sorted(who))))
        return 1
    print("### HERMES: 依赖齐全")
    return 0


if __name__ == "__main__":
    sys.exit(main())
