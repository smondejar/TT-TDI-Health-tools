# TT Diagnostics: DPF, EGR and carbon health in the phone app

Status: awaiting approval. Date: 2026-12-04.

## Intent
The aim is to know the health of the DPF and EGR system, and to use whatever
OBD offers to judge carbon build-up. 2.0 TDI EA288, ECU 04L906021ED. The brief
names engine code CUNA; this is not yet confirmed from the car's data sticker.

## Goals
- DPF and EGR health scores with the reasons and next steps, on the phone.
- A carbon "trend": has the engine's breathing changed since we started measuring?
- History that builds itself from normal driving.
- A short health summary on the car screen.

## Non-goals
Writing, clearing codes, coding or forcing a regeneration. Typed or uploaded
input. Internet access or cloud storage. Other cars.

## Anti-goals
- A confident number with nothing behind it. Missing data shows "not measured".
- Claiming to measure carbon. It is an estimate of change, and says so.
- Alarms from a single odd sample.

## Approaches
1. App records, laptop page analyses: easy to tune rules, but needs file copying.
2. **Everything in the phone app (chosen by the owner):** health where the data
   is; each rule change needs a new install.
3. Laptop page fed by other apps' exports: manual, may lack the VW readings.

## Constraints
- Read-only: OBD modes 01, 03, 07 and UDS 22 only.
- ELM327 v1.5 clone: slow, one request at a time.
- Android Auto: media-type grid of pictures, sideloaded.
- No Gradle or libraries; framework classes, built by `obd/build/build.sh`.
- Rules are pure Java with computer-run tests.

## What is read
| Group | Items | How often |
|---|---|---|
| Fast | rpm, air mass, intake pressure, accelerator, EGR asked/actual (0169) | every round |
| Slow | soot calc/measured, ash, distance and time since regen, DPF temps, coolant, intake temp, ambient pressure, exhaust temps, regen status, distance since codes cleared (0131) | about every 30 s |
| Once per connection | stored and pending fault codes (modes 03, 07) | start |

Not available yet: filter differential pressure, requested air mass, requested
boost. Their VW identifiers are unknown; they show "not measured".
Coolant, intake temp, 0131, fault codes and 0B have not been read live by the
app and need a check on the car.

## Recording
- A foreground service with a notification, so it keeps going while Android Auto
  shows maps or music. It starts when the app is opened on the phone or the car
  screen and stops when the adapter disconnects or the owner taps Stop.
  Starting by itself when the car starts is a later step.
- One CSV file per drive in the app's private storage, plus a small summary per
  drive. "Share" exports them. Oldest drive files are removed beyond 200 MB;
  summaries are kept.

## Regeneration history
Position of a regeneration = (0131 distance) - (distance since regen). A new
position means a regeneration happened; the difference between positions is the
interval. Reliable only if the app runs on most drives: a regeneration that comes
and goes unseen makes an interval look longer. Clearing codes restarts 0131, and
the history starts a new series.

## Scores (starting values from the brief; not verified against VW data)
Colours: green 80-100, amber 50-79, red 0-49. Straight lines between points.

**DPF = the lowest of the available parts**
- Soot calculated: <=10 g 100, 24 g 80, 40 g 50, >=50 g 0.
- Ash, share of 80 g: 0% 100, 50% 90, 80% 60, 100% 0.
- Regen interval (median of last 5, needs 2): >=350 km 100, 200 km 70, <=100 km 30.
- A stored P2002, P2463 or P242F caps the score at 40.

Measured soot is shown but not scored (it reads -5.4 g at idle).

**EGR (valve movement only, not flow)**
- Samples count when warm (coolant >= 80 C) and the asked position has been
  steady for 5 s.
- Share of samples with asked/actual more than 5 points apart:
  0% 100, 5% 80, 20% 50, >=50% 0. Needs 5 minutes of counted samples.
- A stored P0401 or P0402 caps the score at 40.

**Intake carbon trend (estimated; no percentage)**
- Compares like with like on a warm engine: air mass per intake stroke at idle at
  similar EGR positions, and intake pressure at similar rpm and accelerator.
- The first 10 warm drives form the baseline: "Learning (3/10)".
- Then: "Stable" (within 5%), "Drifting" (5-10%), "Check" (over 10%, over three
  drives in a row). These limits are guesses to be tuned.
- It can only show change from the baseline, not how much carbon is there now.
- P0299 or P0401 add a note to check the intake.

**Overall** = the lower of DPF and EGR. Carbon is left out.

## Regeneration alert (added 2026-12-04, approved)
- "Possible" regeneration: PID 8B byte B bit 0 for 10 s, or 550 C before the
  filter for 60 s, engine running. Finished: no flag and under 450 C for 120 s.
  Limits are guesses until a real regeneration has been recorded.
- Phone notification, spoken sentence (music turned down), car tile and phone
  banner. Works only while recording.

## Screens
- Phone: **Health** page (DPF and EGR round gauges, carbon trend, the reasons for
  the lowest score and what to do next) and **Live** page (as built). A History
  list of drives and regenerations, with Share.
- Car: eight tiles: DPF health, EGR health, Intake trend, Soot; Oil ash, Since
  regeneration, EGR A, EGR B.

From the brief, left out: manual sliders, file upload and the preset scenarios
(the scenarios become tests of the rules).

## Order of work
0. Test the current app on the phone and car (not yet done).
1. New readings, recording, export.
2. DPF and EGR scores, Health page, car tiles.
3. Carbon trend. Needs the real drives from stage 1 to tune.

## Left to the builder
Screen spacing, file column names, how steady-state is detected beyond the above.

## Breathing test (added 2026-12-05, approved; replaces the idle comparison above)
- Armed on the phone while parked. One hard pull, 3rd gear, 2000-3500 rpm.
- Counts only: coolant >= 80 C, pedal reading >= 60, both EGR valves <= 3 %,
  intake pressure below 255 kPa (the end of PID 0B's scale). Needs 3 readings.
- Result: air per intake stroke as a share of what pressure and temperature
  allow (charge cooler temperature if the engine gives it). Compared with the
  first result in the same gear. No score and no limits yet.
- Spoken result either way, with the reason when nothing was captured.
- Unproven: whether the EGR shuts and the pressure stays on scale in such a pull.

## Carbon score (added 2026-12-05, approved)
- 0-100, higher is better. Rates driving habits; does not measure carbon. Not
  part of "Overall". Replaces "Intake drives" on the car screen.
- Last 30 drives of 2 minutes or more; needs 3 of them and 30 minutes.
- Weighted: time with coolant < 80 C (40), drives never reaching 80 C (30),
  idling (20), regeneration spacing when known (10). All limits are estimates.
