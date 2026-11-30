#!/usr/bin/env python3
"""从 btsnoop HCI 日志中提取 INKEE GCSync 的 BLE 广播负载。

用法:
    python3 gcsync_sniff.py <btsnoop.log> [--marks marks.txt] [--raw]

输出每一条 LE Set Extended Advertising Data（0x2037）的：
    时间(设备时钟,秒)  handle  seq  manufacturer payload(hex)
并与 --marks 给出的操作时间点对齐，标出每条包发生在哪个动作之后。
"""
import datetime
import struct
import sys

BTSNOOP_MAGIC = b"btsnoop\x00"
OP_EXT_ADV_DATA = 0x2037
OP_EXT_ADV_PARAMS = 0x2036
OP_EXT_ADV_ENABLE = 0x2039
OP_SET_RANDOM_ADDR = 0x2035


def records(data):
    pos = 16
    while pos + 24 <= len(data):
        orig, incl, flags, drops, ts = struct.unpack_from(">IIIIQ", data, pos)
        pos += 24
        pkt = data[pos:pos + incl]
        pos += incl
        yield ts, flags, pkt


def ad_structures(data):
    """把 AD 结构拆成 [(type, value)]"""
    out, i = [], 0
    while i < len(data):
        ln = data[i]
        if ln == 0 or i + 1 + ln > len(data):
            break
        out.append((data[i + 1], data[i + 2:i + 1 + ln]))
        i += 1 + ln
    return out


def unshift(buf):
    """若负载是按位右移 1 bit 编码的，这里还原。"""
    out = bytearray(len(buf))
    for i, b in enumerate(buf):
        prev = buf[i - 1] if i else 0
        out[i] = ((b << 1) | (prev >> 7)) & 0xFF
    return bytes(out)


def load_marks(path):
    marks = []
    for line in open(path, encoding="utf-8", errors="ignore"):
        parts = line.split()
        if len(parts) == 2:
            try:
                marks.append((float(parts[1]), parts[0]))
            except ValueError:
                pass
    marks.sort()
    return marks


def main():
    path = sys.argv[1]
    marks_path = None
    raw = "--raw" in sys.argv
    if "--marks" in sys.argv:
        marks_path = sys.argv[sys.argv.index("--marks") + 1]
    marks = load_marks(marks_path) if marks_path else []

    data = open(path, "rb").read()
    rows = []
    for ts, flags, pkt in records(data):
        if not pkt or pkt[0] != 0x01 or len(pkt) < 5:
            continue
        op = int.from_bytes(pkt[1:3], "little")
        if op != OP_EXT_ADV_DATA:
            continue
        prm = pkt[4:4 + pkt[3]]
        if len(prm) < 4:
            continue
        handle, operation, _frag = prm[0], prm[1], prm[2]
        adv = prm[4:4 + prm[3]]
        ad = ad_structures(adv)
        mfg = None
        for t, v in ad:
            if t == 0xFF and len(v) >= 2 and v[0] == 0x4E and v[1] == 0x00:
                mfg = v[2:]
        if mfg is None:
            continue
        sec = ts / 1e6
        rows.append((sec, handle, operation, mfg, adv))

    if not rows:
        print("没有找到 0x004E 厂商广播数据")
        return

    t0 = rows[0][0]
    print(f"共 {len(rows)} 条广播数据，首条时间 {datetime.datetime.fromtimestamp(t0)}")
    print()
    prev = None
    for sec, handle, operation, mfg, adv in rows:
        label = ""
        for msec, name in marks:
            if msec <= sec:
                label = name
            else:
                break
        seq = mfg[4] if len(mfg) > 4 else None
        dup = "" if mfg != prev else "  (重复)"
        print(f"{sec:14.3f} +{sec - t0:7.3f}s h{handle} op{operation:02X} "
              f"seq={seq if seq is None else f'{seq:02X}'} {mfg.hex(' ').upper()}{dup}  <{label}>")
        if raw:
            print(f"                 adv={adv.hex(' ').upper()}")
            print(f"                 unshift={unshift(mfg).hex(' ').upper()}")
        prev = mfg


if __name__ == "__main__":
    main()
