#!/usr/bin/env python3
"""Read-only capability test for an ELM327-type OBD adapter (2.0 TDI).

    .venv\\Scripts\\python tools\\probe.py            list serial ports
    .venv\\Scripts\\python tools\\probe.py COM5       run the test on that port

Ignition on. Sends only adapter settings, standard OBD "show current data"
(mode 01) requests and UDS ReadDataByIdentifier (22) in the default session:
nothing is written, cleared or coded. The VIN is not stored. Output is also
saved next to this file as probe_result.txt.
"""
import os
import sys
import time

import serial
from serial.tools import list_ports

OUT = []

# Standard mode 01 PIDs that matter for DPF and EGR (SAE J1979).
WANTED = {
    0x0C: "engine speed", 0x10: "air mass (MAF)", 0x2C: "commanded EGR", 0x2D: "EGR error",
    0x49: "accelerator position", 0x4C: "commanded throttle", 0x69: "EGR commanded/actual",
    0x6A: "intake air flap commanded/actual", 0x6B: "EGR temperature", 0x78: "exhaust gas temperature",
    0x7A: "DPF differential pressure", 0x7C: "DPF temperature", 0x8B: "aftertreatment/regeneration status",
}


def say(text=""):
    print(text)
    OUT.append(text)


def send(port, command, timeout=6.0):
    """One command, returns the reply lines (the adapter ends with '>')."""
    port.reset_input_buffer()
    port.write((command + "\r").encode("ascii"))
    data = b""
    end = time.time() + timeout
    while time.time() < end and b">" not in data:
        data += port.read(256)
    text = data.decode("ascii", "replace").replace(">", "")
    return [line.strip() for line in text.replace("\r", "\n").split("\n") if line.strip()]


def supported_pids(port):
    found = set()
    for base in range(0x00, 0xA1, 0x20):
        lines = send(port, "01%02X" % base)
        mask = 0
        for line in lines:
            hexa = line.replace(" ", "")
            marker = "41%02X" % base
            if marker in hexa:
                chunk = hexa.split(marker, 1)[1][:8]
                if len(chunk) == 8:
                    mask |= int(chunk, 16)
        if not mask:
            break
        found.update(base + i + 1 for i in range(32) if mask & (1 << (31 - i)))
        if not mask & 1:
            break
    return found


def main():
    if len(sys.argv) < 2:
        for p in list_ports.comports():
            print(p.device, "-", p.description, "-", p.hwid[:60])
        print("\nRun again with the adapter's port, e.g. probe.py COM5")
        return
    port = serial.Serial(sys.argv[1], 38400, timeout=0.2, write_timeout=3)
    time.sleep(1.0)
    say("== adapter")
    for cmd in ("ATZ", "ATE0", "ATL0", "ATH0", "ATS1", "ATSP6", "ATI", "AT@1", "STI", "ATRV"):
        say("%-6s %s" % (cmd, " | ".join(send(port, cmd))))
    say("== engine computer, standard OBD")
    say("0100   " + " | ".join(send(port, "0100", 12.0)))
    say("ATDP   " + " | ".join(send(port, "ATDP")))
    found = supported_pids(port)
    say("supported: " + " ".join("%02X" % p for p in sorted(found)))
    for pid, name in sorted(WANTED.items()):
        if pid in found:
            say("  yes %02X %-36s %s" % (pid, name, " | ".join(send(port, "01%02X" % pid))))
        else:
            say("  no  %02X %s" % (pid, name))
    say("== VW-specific requests (UDS, engine address 7E0)")
    for cmd in ("ATSH7E0", "ATCRA7E8", "ATFCSH7E0", "ATFCSD300000", "ATFCSM1", "ATAL"):
        say("%-14s %s" % (cmd, " | ".join(send(port, cmd))))
    for did, name in (("F187", "part number"), ("F189", "software version"), ("F19E", "diagnostic file name"),
                      ("F190", "VIN (multi-frame test)")):
        lines = send(port, "22" + did, 10.0)
        if did == "F190":
            joined = " ".join(lines).replace(" ", "")
            say("22F190 %-24s %s" % (name, "answered, %d characters, not stored" % len(joined)
                                      if "62F190" in joined else " | ".join(lines)[:60]))
        else:
            say("22%s %-24s %s" % (did, name, " | ".join(lines)))
    send(port, "ATD")
    port.close()
    with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "probe_result.txt"), "w",
              encoding="utf-8") as f:
        f.write("\n".join(OUT) + "\n")
    print("\nsaved tools/probe_result.txt")


if __name__ == "__main__":
    main()
