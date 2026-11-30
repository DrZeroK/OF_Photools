#!/usr/bin/env python3
"""Parse a btsnoop HCI log and dump LE advertising related HCI traffic.

Usage: python3 parse_btsnoop.py <file> [--full]
"""
import struct
import sys

OPCODES = {
    0x2006: "LE_Set_Advertising_Parameters",
    0x2007: "LE_Read_Advertising_Data",
    0x2008: "LE_Set_Advertising_Data",
    0x2009: "LE_Set_Scan_Response_Data",
    0x200A: "LE_Set_Advertising_Enable",
    0x200B: "LE_Set_Scan_Parameters",
    0x200C: "LE_Set_Scan_Enable",
    0x2016: "LE_Read_Remote_Version",
    0x201D: "LE_Set_Data_Length",
    0x2027: "LE_Read_Maximum_Data_Length",
    0x2036: "LE_Set_Extended_Advertising_Data",
    0x2039: "LE_Set_Extended_Advertising_Enable",
    0x0C03: "Reset",
    0x0C01: "Set_Event_Mask",
    0x1001: "Read_Local_Version",
    0x1002: "Read_Local_Supported_Commands",
    0x1009: "Read_BD_ADDR",
    0x0C14: "Read_Local_Name",
}


def records(data):
    pos = 16  # skip btsnoop file header
    while pos + 24 <= len(data):
        orig, incl, flags, drops, ts = struct.unpack_from(">IIIIQ", data, pos)
        pos += 24
        pkt = data[pos:pos + incl]
        pos += incl
        yield ts, flags, pkt


def main(path):
    data = open(path, "rb").read()
    seen = set()
    for idx, (ts, flags, pkt) in enumerate(records(data)):
        if not pkt:
            continue
        kind = pkt[0]
        if kind == 0x01 and len(pkt) >= 4:  # HCI command
            opcode = int.from_bytes(pkt[1:3], "little")
            plen = pkt[3]
            params = pkt[4:4 + plen]
            name = OPCODES.get(opcode)
            if opcode == 0x2008 and len(params) >= 2:
                adv_len = params[1]
                adv = params[2:2 + adv_len]
                key = adv.hex()
                print(f"[{idx}] LE_Set_Advertising_Data len={adv_len}")
                print(f"    {adv.hex(' ').upper()}")
                seen.add(key)
            elif opcode == 0x2006 and len(params) >= 15:
                interval = int.from_bytes(params[0:2], "little")
                print(f"[{idx}] LE_Set_Advertising_Parameters interval={interval * 0.625:.2f}ms type={params[2]:#04x}")
            elif opcode in (0x200A, 0x2009) and name:
                print(f"[{idx}] {name} {params.hex(' ').upper()}")
            elif opcode in (0x2036,) and name:
                print(f"[{idx}] {name} len={plen}")
                print(f"    {params.hex(' ').upper()}")
    print(f"\nunique advertising payloads: {len(seen)}")


if __name__ == "__main__":
    main(sys.argv[1])
