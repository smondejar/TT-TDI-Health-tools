#!/usr/bin/env python3
"""One read of the VW DPF values plus the standard air/EGR readings (read-only).

    .venv\Scripts\python tools\live.py COM4
"""
import os
import sys
import time

import serial

from dpf_read import VALUES, payload, send


def std(port, pid):
    raw = payload(send(port, "01%02X" % pid, 8.0))
    marker = "41%02X" % pid
    if marker not in raw:
        return None
    return bytes.fromhex(raw.split(marker, 1)[1][:(len(raw.split(marker, 1)[1]) // 2) * 2])


def main():
    port = serial.Serial(sys.argv[1], 38400, timeout=0.2, write_timeout=3)
    time.sleep(1.0)
    for cmd in ("ATZ", "ATE0", "ATL0", "ATH0", "ATS1", "ATSP6"):
        send(port, cmd)
    out = ["voltage " + send(port, "ATRV")]
    send(port, "0100", 12.0)
    d = std(port, 0x0C)
    out.append("engine speed %s rpm" % ("?" if d is None else (d[0] * 256 + d[1]) // 4))
    d = std(port, 0x10)
    out.append("air mass %s g/s" % ("?" if d is None else (d[0] * 256 + d[1]) / 100.0))
    d = std(port, 0x0B)
    out.append("intake pressure %s kPa" % ("?" if d is None else d[0]))
    d = std(port, 0x49)
    out.append("accelerator %s %%" % ("?" if d is None else round(d[0] * 100 / 255)))
    d = std(port, 0x4C)
    out.append("commanded throttle %s %%" % ("?" if d is None else round(d[0] * 100 / 255)))
    d = std(port, 0x69)
    if d and len(d) >= 7:
        pct = lambda v: round(v * 100 / 255.0, 1)
        err = lambda v: round((v - 128) * 100 / 128.0, 1)
        out.append("EGR A commanded %s %% actual %s %% error %s" % (pct(d[1]), pct(d[2]), err(d[3])))
        out.append("EGR B commanded %s %% actual %s %% error %s" % (pct(d[4]), pct(d[5]), err(d[6])))
        out.append("(raw 69 %s)" % d.hex(" "))
    d = std(port, 0x8B)
    out.append("regeneration raw %s" % ("?" if d is None else d.hex(" ")))
    for cmd in ("ATSH7E0", "ATCRA7E8", "ATFCSH7E0", "ATFCSD300000", "ATFCSM1", "ATAL"):
        send(port, cmd)
    send(port, "22F187", 10.0)
    for did, name, size, decode, unit in VALUES:
        raw = payload(send(port, "22" + did, 10.0))
        chunk = raw.split("62" + did, 1)[1][:size * 2] if "62" + did in raw else ""
        out.append("%-34s %s" % (name, "%.2f %s" % (decode(int(chunk, 16)), unit) if len(chunk) == size * 2 else "no value"))
    send(port, "ATD")
    port.close()
    print("\n".join(out))
    with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "live_result.txt"), "a", encoding="utf-8") as f:
        f.write(time.strftime("== %Y-%m-%d %H:%M:%S\n") + "\n".join(out) + "\n")


if __name__ == "__main__":
    main()
