#!/usr/bin/env python3
"""
生成 Ledger 自更新用的块级差分包（与 UpdateClient.applyPatch 严格对应）。

用法：
    python make_patch.py <old.apk> <new.apk> <oldVersionCode> <output.patch>

示例：
    python make_patch.py app-release-old.apk app-release.apk 2 patch-2.bin

生成后在 GitHub Release 里把 patch-2.bin 作为 asset 上传（文件名必须是
patch-<旧versionCode>.bin），客户端会自动匹配当前版本并优先使用增量更新；
若差分包不存在或合成校验失败，客户端会自动回退到全量 APK 下载。

差分包格式：
    magic(8)  = b"LDGRPAT1"
    oldCode   = int32 LE
    newCode   = int32 LE      （仅记录，客户端不强制校验）
    newSize   = int64 LE
    newSha256 = 64 字节 ASCII hex
    指令流（直到文件末尾），每条首字节：
        0 = COPY: oldOffset(int64 LE) + length(int32 LE)
        1 = DATA: length(int32 LE) + length 字节原始数据

算法：把新 APK 按固定块大小切块，用「内容哈希」在旧 APK 的等长块里查找，
命中则发 COPY（引用旧 APK 偏移），未命中发 DATA。块对齐、查找 O(1)。
"""

import sys
import struct
import hashlib
from collections import defaultdict

BLOCK = 4096
MAGIC = b"LDGRPAT1"


def read_blocks(data: bytes, block: int):
    """返回 [(offset, bytes)]，按固定块大小切分。"""
    return [(i, data[i:i + block]) for i in range(0, len(data), block)]


def build_index(old_data: bytes, block: int):
    """旧 APK 块内容哈希 -> 偏移列表（可能有重复块）。"""
    index = defaultdict(list)
    for off, chunk in read_blocks(old_data, block):
        if len(chunk) == block:  # 只索引完整块，尾块不索引
            index[hashlib.sha256(chunk).digest()].append(off)
    return index


def make_patch(old_path: str, new_path: str, old_code: int, out_path: str):
    with open(old_path, "rb") as f:
        old = f.read()
    with open(new_path, "rb") as f:
        new = f.read()

    if not old:
        raise SystemExit("旧 APK 为空")
    if not new:
        raise SystemExit("新 APK 为空")

    index = build_index(old, BLOCK)
    new_size = len(new)
    new_sha = hashlib.sha256(new).hexdigest()

    instructions = bytearray()
    copy_bytes = 0
    data_bytes = 0
    used_offsets = set()

    for off, chunk in read_blocks(new, BLOCK):
        h = hashlib.sha256(chunk).digest()
        candidates = index.get(h)
        matched = None
        if candidates:
            # 优先选尚未使用的旧块偏移，避免同一旧块被重复引用
            for cand in candidates:
                if cand not in used_offsets:
                    matched = cand
                    break
            if matched is None:
                matched = candidates[0]
        if matched is not None:
            instructions.append(0)
            instructions += struct.pack("<qi", matched, len(chunk))
            used_offsets.add(matched)
            copy_bytes += len(chunk)
        else:
            instructions.append(1)
            instructions += struct.pack("<i", len(chunk))
            instructions += chunk
            data_bytes += len(chunk)

    header = bytearray()
    header += MAGIC
    header += struct.pack("<i", old_code)
    header += struct.pack("<i", 0)  # newCode 占位，客户端不校验
    header += struct.pack("<q", new_size)
    header += new_sha.encode("ascii")

    with open(out_path, "wb") as f:
        f.write(header)
        f.write(instructions)

    patch_size = len(header) + len(instructions)
    ratio = (1 - patch_size / new_size) * 100 if new_size else 0
    print(f"旧 APK      : {len(old):,} 字节")
    print(f"新 APK      : {new_size:,} 字节")
    print(f"差分包      : {patch_size:,} 字节  (节省 {ratio:.1f}%)")
    print(f"  复用旧块  : {copy_bytes:,} 字节")
    print(f"  新增数据  : {data_bytes:,} 字节")
    print(f"输出        : {out_path}")


def main():
    if len(sys.argv) != 5:
        print(__doc__)
        raise SystemExit(1)
    make_patch(sys.argv[1], sys.argv[2], int(sys.argv[3]), sys.argv[4])


if __name__ == "__main__":
    main()
