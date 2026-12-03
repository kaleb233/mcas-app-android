#!/usr/bin/env python3
"""Checks what standalone mode needs inside a built APK (R8 and packaging can drop or misplace it).

Usage: python3 scripts/check_apk.py <apk> [migrations dir]
(default migrations dir: backend/core/src/main/resources/db/migration)

- every SQL migration of core is in the APK under db/migration/ (core's runner reads them as Java resources);
- the bundled SQLite (libsqliteJni.so) is there for each ABI the app ships;
- native libraries stored uncompressed start on a 16 KB boundary, and the 64-bit ones are built for 16 KB pages
  (Android 15 phones with 16 KB pages; Google Play asks for it).
"""
import struct
import sys
import zipfile
from pathlib import Path

ABIS = ["arm64-v8a", "armeabi-v7a", "x86_64"]
SQLITE = "libsqliteJni.so"
PAGE = 16 * 1024
PT_LOAD = 1


def data_offset(apk: zipfile.ZipFile, info: zipfile.ZipInfo) -> int:
    """Where the entry's bytes start: after its local header, whose extra field may differ from the central one."""
    fp = apk.fp
    fp.seek(info.header_offset)
    header = fp.read(30)
    name_length, extra_length = struct.unpack("<HH", header[26:30])
    return info.header_offset + 30 + name_length + extra_length


def load_alignments(elf: bytes) -> list[int]:
    """p_align of each PT_LOAD segment of an ELF file."""
    if elf[:4] != b"\x7fELF":
        raise ValueError("not an ELF file")
    is64 = elf[4] == 2
    endian = "<" if elf[5] == 1 else ">"
    if is64:
        phoff, = struct.unpack_from(endian + "Q", elf, 0x20)
        phentsize, phnum = struct.unpack_from(endian + "HH", elf, 0x36)
    else:
        phoff, = struct.unpack_from(endian + "I", elf, 0x1C)
        phentsize, phnum = struct.unpack_from(endian + "HH", elf, 0x2A)
    alignments = []
    for i in range(phnum):
        offset = phoff + i * phentsize
        p_type, = struct.unpack_from(endian + "I", elf, offset)
        if p_type != PT_LOAD:
            continue
        if is64:
            p_align, = struct.unpack_from(endian + "Q", elf, offset + 48)
        else:
            p_align, = struct.unpack_from(endian + "I", elf, offset + 28)
        alignments.append(p_align)
    return alignments


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    apk_path = Path(sys.argv[1])
    migrations = Path(sys.argv[2] if len(sys.argv) > 2 else "backend/core/src/main/resources/db/migration")
    problems = []

    expected = sorted(p.name for p in migrations.glob("V*.sql"))
    if not expected:
        problems.append(f"no migrations found in {migrations}")

    with zipfile.ZipFile(apk_path) as apk:
        names = set(apk.namelist())
        for name in expected:
            if f"db/migration/{name}" not in names:
                problems.append(f"missing migration db/migration/{name}")
        for abi in ABIS:
            if f"lib/{abi}/{SQLITE}" not in names:
                problems.append(f"missing lib/{abi}/{SQLITE}")
        for info in apk.infolist():
            if not (info.filename.startswith("lib/") and info.filename.endswith(".so")):
                continue
            abi = info.filename.split("/")[1]
            if abi not in ABIS:
                problems.append(f"unexpected ABI: {info.filename}")
            if info.compress_type == zipfile.ZIP_STORED and data_offset(apk, info) % PAGE != 0:
                problems.append(f"{info.filename} is not aligned to 16 KB in the APK")
            if abi in ("arm64-v8a", "x86_64"):
                alignments = load_alignments(apk.read(info))
                if not alignments or min(alignments) < PAGE:
                    problems.append(f"{info.filename} is not built for 16 KB pages (LOAD alignment {alignments})")

    if problems:
        print(f"{apk_path}: {len(problems)} problem(s)")
        for problem in problems:
            print("  -", problem)
        return 1
    print(f"{apk_path}: {len(expected)} migrations, SQLite for {', '.join(ABIS)}, native libraries ready for 16 KB pages")
    return 0


if __name__ == "__main__":
    sys.exit(main())
