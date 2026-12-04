r"""Read-only search for VW data addresses in the engine computer (UDS 22).

    .venv\Scripts\python.exe tools\scan.py COM4 scan     finds every address that answers
                                                       (ignition on, engine may be off)
    .venv\Scripts\python.exe tools\scan.py COM4 idle     reads the short values at idle
    .venv\Scripts\python.exe tools\scan.py COM4 revved   reads them again, shows what changed

Sends only ReadDataByIdentifier. Results stay in tools\scan_found.txt; an
interrupted scan carries on where it stopped.
"""
import os
import sys
import time

import serial

from dpf_read import payload, send

HERE = os.path.dirname(os.path.abspath(__file__))
FOUND = os.path.join(HERE, "scan_found.txt")
IDLE = os.path.join(HERE, "scan_idle.txt")
RANGES = [(0x1000, 0x2000), (0x2000, 0x3000), (0x3000, 0x4000)]
KNOWN = 0x114F      # soot mass: answers whenever the engine computer is awake
LOW_VOLTS = 11.7


def connect(name):
    port = serial.Serial(name, 38400, timeout=0.2, write_timeout=3)
    time.sleep(1.0)
    for cmd in ("ATZ", "ATE0", "ATL0", "ATH0", "ATS1", "ATSP6"):
        send(port, cmd, 6)
    # the engine computer must be contacted before addressing it
    if "41 00" not in send(port, "0100", 12):
        sys.exit("The engine computer is not answering. Ignition on?")
    for cmd in ("ATSH7E0", "ATCRA7E8", "ATFCSH7E0", "ATFCSD300000", "ATFCSM1", "ATAL"):
        send(port, cmd, 3)
    return port


def read(port, did, suffix=""):
    """The data bytes as hex, or None if the address does not exist."""
    reply = payload(send(port, "22%04X%s" % (did, suffix), 5))
    marker = "62%04X" % did
    at = reply.find(marker)
    return reply[at + len(marker):] if at >= 0 else None


def fast_suffix(port):
    """"1" tells the adapter to stop waiting after one reply frame, if it understands that."""
    send(port, "ATAT2", 3)
    return "1" if read(port, KNOWN, "1") else ""


def volts(port):
    try:
        return float(send(port, "ATRV", 3).rstrip("V"))
    except ValueError:
        return None


def load():
    found, done = {}, set()
    if os.path.exists(FOUND):
        with open(FOUND) as f:
            for line in f:
                parts = line.split()
                if len(parts) == 2 and parts[0] == "upto":
                    done.add(int(parts[1], 16))
                elif len(parts) == 2:
                    found[int(parts[0], 16)] = parts[1]
    return found, done


def hints(data):
    """What a value could mean, judged against the OBDeleven references."""
    out = []
    if data and len(data) == 4:
        v = int(data, 16)
        if 25 <= (v - 2731) / 10 <= 100:
            out.append("temp? %.1f C" % ((v - 2731) / 10))
        if 940 <= v <= 1060:
            out.append("sensor mV? %d" % v)
    return ", ".join(out)


def scan(port):
    found, done = load()
    suffix = fast_suffix(port)      # long values may be cut short: enough to know they exist
    print("Quick mode %s" % ("on" if suffix else "not supported"), flush=True)
    start = time.time()
    with open(FOUND, "a") as f:
        for low, high in RANGES:
            for block in range(low, high, 0x100):
                if block in done:
                    continue
                for did in range(block, block + 0x100):
                    data = read(port, did, suffix)
                    if data:
                        found[did] = data
                        print("%04X %s" % (did, data), file=f)
                # never mark a block as searched if the car stopped answering
                if not read(port, KNOWN, suffix):
                    sys.exit("The engine computer stopped answering (ignition off?). Run again to carry on.")
                print("upto %X" % block, file=f)
                f.flush()
                print("%04X done, %d found, %.1f min" % (block + 0xFF, len(found), (time.time() - start) / 60),
                      flush=True)
                battery = volts(port)
                if battery is not None and battery < LOW_VOLTS:
                    sys.exit("Stopping: battery at %.1f V. Charge it or run the engine, then run again." % battery)
    print("Finished: %d addresses answer." % len(found))


def short_values(port):
    """Reads every address whose value is at most four bytes."""
    found, _ = load()
    wanted = [did for did, data in sorted(found.items()) if len(data) <= 8]
    print("Reading %d addresses..." % len(wanted), flush=True)
    suffix = fast_suffix(port)
    values = {}
    for did in wanted:
        data = read(port, did, suffix)
        if data:
            values[did] = data
    return values


def idle(port):
    values = short_values(port)
    with open(IDLE, "w") as f:
        for did, data in values.items():
            print("%04X %s" % (did, data), file=f)
    print("Saved %d values at idle." % len(values))
    for did, data in values.items():
        if hints(data):
            print("%04X  %-8s %s" % (did, data, hints(data)))


def revved(port):
    with open(IDLE) as f:
        before = {int(a, 16): b for a, b in (line.split() for line in f)}
    for did, now in short_values(port).items():
        old = before.get(did)
        if old and old != now:
            print("%04X  %-8s -> %-8s %s | %s" % (did, old, now, hints(old), hints(now)))


if __name__ == "__main__":
    modes = {"scan": scan, "idle": idle, "revved": revved}
    if len(sys.argv) != 3 or sys.argv[2] not in modes:
        sys.exit(__doc__)
    link = connect(sys.argv[1])
    try:
        modes[sys.argv[2]](link)
    finally:
        link.close()
