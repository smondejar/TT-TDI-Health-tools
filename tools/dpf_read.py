#!/usr/bin/env python3
"""Read VW DPF values once (UDS ReadDataByIdentifier, read-only).

    .venv\\Scripts\\python tools\\dpf_read.py COM4

Identifiers and formulas from github.com/blizniukp/WIFI_kit_32_dpf (MIT),
tested there on an Audi A4 B8 2.0 TDI: check each against OBDeleven before
trusting it on another engine. Default diagnostic session; nothing written.
"""
import os
import sys
import time

import serial

def signed16(v):
    """The soot masses are signed: the car answered FDE4 (-5.40 g) engine off."""
    return v - 65536 if v >= 32768 else v


# did: (name, number of data bytes, decode, unit)
VALUES = [
    ("114F", "soot mass calculated", 2, lambda v: signed16(v) / 100.0, "g"),
    ("114E", "soot mass measured", 2, lambda v: signed16(v) / 100.0, "g"),
    ("178C", "oil ash residue", 2, lambda v: v / 10.0, "g"),
    ("1156", "distance since last regeneration", 4, lambda v: v / 1000.0, "km"),
    ("115E", "time since last regeneration", 4, lambda v: v / 60.0, "min"),
    ("11B2", "temperature before DPF", 2, lambda v: (v - 2731) / 10.0, "C"),
    ("10F9", "temperature after DPF", 2, lambda v: (v - 2731) / 10.0, "C"),
]


def send(port, command, timeout=6.0):
    port.reset_input_buffer()
    port.write((command + "\r").encode("ascii"))
    data, end = b"", time.time() + timeout
    while time.time() < end and b">" not in data:
        data += port.read(256)
    return data.decode("ascii", "replace").replace(">", "").strip()


def payload(reply):
    """The response bytes as one hex string, single or multi frame."""
    lines = [l.strip() for l in reply.replace("\r", "\n").split("\n") if l.strip()]
    if any(":" in l for l in lines):
        lines = [l.split(":", 1)[1] for l in lines if ":" in l]
    return "".join(lines).replace(" ", "").upper()


def main():
    port = serial.Serial(sys.argv[1], 38400, timeout=0.2, write_timeout=3)
    time.sleep(1.0)
    for cmd in ("ATZ", "ATE0", "ATL0", "ATH0", "ATS1", "ATSP6"):
        send(port, cmd)
    out = ["voltage " + send(port, "ATRV")]
    # Order matters on this adapter: contact the engine first (standard OBD),
    # then set the physical addressing; the other way round answers NODATA.
    send(port, "0100", 12.0)
    for cmd in ("ATSH7E0", "ATCRA7E8", "ATFCSH7E0", "ATFCSD300000", "ATFCSM1", "ATAL"):
        send(port, cmd)
    send(port, "22F187", 10.0)
    for did, name, size, decode, unit in VALUES:
        raw = payload(send(port, "22" + did, 10.0))
        marker = "62" + did
        if marker in raw:
            chunk = raw.split(marker, 1)[1][:size * 2]
            value = "%.2f %s" % (decode(int(chunk, 16)), unit) if len(chunk) == size * 2 else "short"
            out.append("22%s %-34s %-16s raw %s" % (did, name, value, chunk))
        else:
            out.append("22%s %-34s no value: %s" % (did, name, raw[:24]))
    send(port, "ATD")
    port.close()
    print("\n".join(out))
    with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "dpf_result.txt"), "a", encoding="utf-8") as f:
        f.write(time.strftime("== %Y-%m-%d %H:%M\n") + "\n".join(out) + "\n")


if __name__ == "__main__":
    main()
