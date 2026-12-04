# TT TDI Health tools

An Android phone and Android Auto app that shows the health of the diesel
particulate filter (DPF) and EGR system of a 2.0 TDI (EA288), using a cheap
ELM327 Bluetooth OBD adapter. Plus the laptop scripts used to work it out.

> **Hobby project, tried on one car** (2016 Audi TT, 2.0 TDI, engine computer
> 04L906021ED, manual). Not affiliated with Audi or Volkswagen. The score and
> warning limits are estimates, not manufacturer figures. Do not base repairs on
> them alone, and do not look at the phone while driving.

## Made with AI

**The code and documentation here were written by an AI (Anthropic's Claude,
through Claude Code).** The car's owner directed the work and did the testing on
the car. Do not assume that a developer has reviewed it: read it and check it
yourself before you run it.

## It only reads
The app and scripts use OBD modes 01, 03 and 07 and UDS ReadDataByIdentifier
(0x22), plus the adapter's own voltage reading. Nothing is written, coded or
cleared. The app has no internet permission.

## Features
- **Live:** soot (calculated and measured), oil ash, distance and time since
  regeneration, filter temperatures, EGR asked and actual, air mass.
- **Health:** DPF and EGR scores with reasons and what to do; regeneration
  spacing; stored and pending fault codes.
- **Engine:** battery voltage, boost, warm-up state, exhaust cool-down hint.
- **Regeneration alert:** notification and spoken message for a *possible*
  active regeneration.
- **Recording:** one CSV per drive, exported as a zip.
- **Car screen:** two tabs of tiles in Android Auto; choice of background.

## What has been tried
| | State (v0.9) |
|---|---|
| Readings, recording, export | Worked on the car (v0.5) |
| Soot, ash, regeneration distance and time | Matched OBDeleven |
| Car tiles and spoken test alert | Seen and heard on the car (v0.5 to v0.6) |
| Engine tab, background choice, candidate recording | Computer tests only |
| Regeneration alert | Never yet seen a real regeneration |
| EGR score | Needs a longer warm drive than tried so far |
| Intake carbon trend | Not built: only counts warm drives |
| Filter differential pressure, oil temperature | Addresses not identified yet |

## Install
1. Download the APK from **Releases** and install it (Android 12 or later).
2. Pair the adapter with the phone. Its Bluetooth name must contain `OBD`.
3. Ignition on, open the app, allow Bluetooth and notifications.
4. For the car screen: in Android Auto's settings, tap the version about ten
   times, then in the developer settings allow **Unknown sources**.

Take the adapter out when the car is parked for long.

## Build
Linux or WSL with Docker:

    bash build/build.sh

The first run downloads the Android command-line tools (this accepts the Android
SDK licence), runs the tests, creates your own signing key and writes
`out/tt-diagnostics-<version>.apk`. A build signed with your key will not
install over the released one.

## Layout
- `app/` the app (Java, Android framework only, no libraries)
- `test/` tests that run on a computer, using replies recorded from the car
- `tools/` Python (pyserial) scripts: `probe.py` checks what a car answers,
  `live.py` prints readings, `scan.py` searches for data addresses
- `docs/design.md` how recording and scoring are meant to work

## Credits
VW data addresses and formulas for soot, ash, regeneration and filter
temperatures come from
[blizniukp/WIFI_kit_32_dpf](https://github.com/blizniukp/WIFI_kit_32_dpf) (MIT).

## Licence
MIT, see [LICENSE](LICENSE). Notice for the borrowed readings:
[THIRD_PARTY.md](THIRD_PARTY.md).
