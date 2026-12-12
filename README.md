# BoschData

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="https://gist.githubusercontent.com/anpaiss/78cf5eb76ad50594402b9778008a00a8/raw/BoschData-card-dark.svg">
  <img alt="downloads and latest release" src="https://gist.githubusercontent.com/anpaiss/78cf5eb76ad50594402b9778008a00a8/raw/BoschData-card-light.svg">
</picture>

Your Bosch Smart System e-bike on the Hammerhead Karoo, over Bluetooth, through
the Bosch **Live Data Interface**, the interface Bosch published in May 2026 for
accessories.

For a link that comes back by itself every time you switch the bike on, you
need a small extra board, a [BEStie](https://github.com/bestie-org/BEStie): the
board stays paired with the bike and the Karoo reads the board. Without it the
Karoo can pair with the bike directly, but the link lasts only until the bike or
the Karoo's Bluetooth is switched off (see [Why the board](#why-the-board)).

## What's new in the next version (not released yet)

- **Miles and mph**: Bike speed and Odometer follow the Karoo's profile when it is set to imperial, and switch at once when you change it.
- **Fix**: a dropped and restored connection to the Karoo no longer doubles the work in the background.

## Beta for testers: 1.1.1-beta1

A test build, still being debugged: **use it only if you have the problem in
[Known issue](#known-issue-fields-turn-red-when-the-ride-starts)** (the Karoo
switches Bluetooth off at START and the fields turn red).

- **What it changes:** BoschData asks the Karoo to keep Bluetooth on while it
  is linked to the bike (`RequestBluetooth` in the Karoo extension API, as
  Hammerhead suggested in [issue #2](https://github.com/anpaiss/BoschData/issues/2)),
  and gives it back when you switch BoschData off. If it works, a paired
  Bluetooth sensor is no longer needed to keep the link alive during a ride.
- **Why a beta:** on my Karoo Bluetooth never goes off at START, so I cannot
  check it myself. Tested so far: it installs, the request is made, nothing
  else changes.
- **Install:** download `BoschData.apk` from the
  [1.1.1-beta1 pre-release](https://github.com/anpaiss/BoschData/releases/tag/v1.1.1-beta1)
  and install it over 1.1 (`adb install -r BoschData.apk`): same signature,
  so your settings and pairing stay. The Karoo does not offer it as an update:
  it stays on 1.1 unless you install the beta yourself.
- **Tell me how it goes** in issue #2: a ride with no Bluetooth sensor paired,
  and whether the Bike link field stays green after START.

## What's new in 1.1

- **Bike link**, a new field with the state of the link to the bike. Tap it on
  the ride page for what to do.
- **Orange for a warning, red for an error.** A bike just switched off turns
  the fields orange, not red.
- **When the Karoo turns Bluetooth off at START**, BoschData now says so: BT
  OFF on the Bike link field and an alert once per ride. This is the Karoo's
  doing, not BoschData's or the board's: see
  [Known issue](#known-issue-fields-turn-red-when-the-ride-starts) for the fix.

## What you get

**Eight data fields**, to put on any ride page:

| Field | Shows |
|---|---|
| Bike battery | The battery % exactly as the bike displays it ("charging" when plugged in) |
| Rider power (Bosch) | Your watts, from the Bosch torque sensor |
| Bike speed (Bosch) | Wheel speed, km/h |
| Cadence (Bosch) | Your cadence, rpm |
| Bike odometer | Total km of the bike |
| Bike light | Light ON/OFF and the ambient brightness the bike measures |
| BEStie battery | The board's own battery %, orange below 20 %: time to charge it |
| Bike link | The state of the link: LINKED, BIKE OFF, NO BOARD, BT OFF, NO PERM. **Tap it** for what to do (search the board again, turn Bluetooth back on, grant the permission) |

Colors: green while the data arrive, **orange** for a warning (the bike is just
switched off, the board battery is low), **red** for an error (board not found,
Bluetooth off, permission missing). Without data the fields show `--` with the
reason or the last value below it.

**A virtual sensor, "Bosch eBike".** BoschData also offers the bike to the
Karoo as a sensor: your rider power (on by default), and optionally cadence and
speed. Nothing new to put on the bike: the sensor is made by the app from the
data the board receives. Pair it once in the Karoo **Sensors → + → Extensions**
(the fourth icon, the puzzle piece: it is not under Bluetooth or ANT+) and pick
**Bosch eBike**. The Karoo then treats it like a power meter: the FIT file of
every ride gets **your** watts only, the motor's assist is not counted, so
Strava, TSS and NP reflect your own effort. Checked on a real ride against the
Bosch Flow app (21/11/2026, 19 km, 764 m climbing): 92 W average and 399 W max
on both.

**The battery in the FIT file.** The battery % is written in every ride file
as the developer field `bosch_battery`, so every ride gives you its discharge
curve point by point (on by default, switch in the app).

**For other extensions.** The fields are streams any Karoo extension can read;
[boschRange](https://github.com/anpaiss/BetterETA/tree/master/boschrange)
takes the battery from `bike_battery` to predict the charge at the end of the
route without asking you anything.

## Requirements

- Karoo 3 (the Karoo 2 cannot act as a Bluetooth accessory).
- A Bosch Smart System bike with the Live Data Interface: control unit
  firmware v19 (May 2026) or later, drive units CX Gen4, CX Gen5, SX. Check
  in the Bosch Flow app that your bike offers adding a new device (Italian app: "Aggiungi nuovo dispositivo").
- For the automatic link: a BEStie board, an nRF52840 board (tested: Adafruit
  Feather nRF52840 Express with a 500 mAh LiPo) flashed with the Karoo build of
  the BEStie firmware: [my fork](https://github.com/anpaiss/BEStie), GPL-3, of
  [bestie-org/BEStie](https://github.com/bestie-org/BEStie), which adds a small
  BoschData service the Karoo reads. Firmware files on the
  [firmware release](https://github.com/anpaiss/BEStie/releases/latest).
  **Step-by-step guide**, from the parts to buy to the board on the bike:
  [Build the board](https://lagorai.bike/extensions/boschdata/board/) (copy in
  [docs/BOARD.md](docs/BOARD.md)).

## Install

1. Download `BoschData.apk` from the [latest release](https://github.com/anpaiss/BoschData/releases/latest)
   and sideload it from the Hammerhead companion app, or install it from the
   Karoo extensions library once it is listed there.
2. Open BoschData on the Karoo and press **GRANT BLUETOOTH** if the line "Bike:"
   says the permission is missing.
3. Pair, once.
   - **With the board** (box "Through the BEStie board" ticked, the default),
     built and flashed as in [the guide](https://lagorai.bike/extensions/boschdata/board/):
     power the board, switch the bike on, in the Bosch Flow app add a new device to the bike
     (Italian app: **Aggiungi nuovo dispositivo**) and pick "BEStie". The Karoo finds the board by itself; from then on
     the bike reconnects to the board whenever it is switched on.
   - **Direct link** (box unticked): switch the bike on, tap **PAIR BIKE** on
     the Karoo, then in Flow add a new device (Italian app: **Aggiungi nuovo dispositivo**) → "Karoo BT Audio"
     (that is the Karoo). Repeat after every Bluetooth restart.
4. Put the fields you want on your ride pages. For the sensor: Karoo
   **Sensors → add sensor**, choose BoschData → Bosch eBike.

## Tested

- Garage, 10 November 2026: 752 messages from the bike, none lost; data on the
  Karoo 3 s after switching the bike on; bike off and on again, the board
  reconnected it alone in 2–4 s.
- First real ride, 15 November 2026: board linked for 42 minutes, 10,175
  messages from the bike, 0 dropped, no reconnection needed; bike battery
  100 → 90 % in the FIT file every 5 s; the bike odometer moved about 6 km,
  the same as Bosch Flow. Board battery 96 → 95 %.
- Reported by a user on the Hammerhead forum, 20 November 2026: working on a
  2023 CX and a 2026 SX.
- Not available: the assist mode. The current Bosch firmware does not send it
  over the Live Data Interface.

## Known issue: fields turn red when the ride starts

If the fields are green before the ride and all turn red, BESTIE BATTERY
included, as soon as you press START, the cause is neither BoschData nor the
board: it is the Karoo itself. On a Karoo with no Bluetooth LE device paired,
Hammerhead's own sensor service (`io.hammerhead.sensorservice`) switches
Android Bluetooth off when recording starts and back on when it stops. Without
Bluetooth no extension can talk to the board. The Karoo's own sensors keep
working because they use a separate radio.

**Fix:** pair any Bluetooth LE sensor in the Karoo's **Sensors** menu (a heart
rate strap, for example) and keep it in the ride profile. Bluetooth then stays
on during the ride.

When it happens, BoschData tells you: the Bike link field shows **BT OFF by
Karoo**, a "Bluetooth off" alert appears once per ride, and a tap on the field
offers TURN BLUETOOTH ON. Whether the Karoo then leaves it on is up to the
Karoo: the lasting fix is the paired sensor. Found with a user in
[issue #1](https://github.com/anpaiss/BoschData/issues/1), 22 November 2026.

To check it with adb, during a recording:
`adb shell "dumpsys bluetooth_manager | grep -A20 'Enable log'"` shows
`Disabled due to APPLICATION_REQUEST by io.hammerhead.sensorservice`, and
`adb shell "dumpsys bluetooth_manager | grep -A6 'Bonded devices'"` shows an
empty list.

## How it works

The bike is the one that scans and connects: a Live Data Interface accessory
advertises, the bike it was paired with finds it, connects, and the accessory
subscribes to the bike's live data (speed, cadence, rider power, battery,
odometer, light and a few status flags, about once a second). The link is
read-only: nothing is ever written to the bike.

With the board, the board is that accessory and passes the data on to the
Karoo, together with its own status and log, through a small Bluetooth service.
Without it, the Karoo itself is the accessory; it appears in Flow as "Karoo BT
Audio" (the name of the Karoo's Bluetooth adapter, which an app cannot change).
Bluetooth stays on only while BoschData is ON in the app.

### Why the board

The bike reconnects only to the exact Bluetooth address it saw when it was
paired. Android gives the Karoo a new private address every time advertising
restarts and about every 15 minutes, and an app cannot ask for a fixed one. So a
direct link works for one session per pairing. The board has a fixed address
and is always where the bike expects it.

## Privacy

No network, no account, no data leaves the Karoo. A log of the link lives in
`/sdcard/Android/data/com.anpaiss.boschdata/files/bosch_data.log` on the device.

## Sibling extensions

- [boschRange](https://github.com/anpaiss/BetterETA/tree/master/boschrange): battery at the end of the route, from the route profile and your riding
- [BetterETA](https://github.com/anpaiss/BetterETA): arrival time that learns how you ride
- [PoiAhead](https://github.com/anpaiss/PoiAhead), [BigFields](https://github.com/anpaiss/BigFields), [AutoLoopKaroo](https://github.com/anpaiss/AutoLoopKaroo), [KarooAxsRatio](https://github.com/anpaiss/KarooAxsRatio)

## License

MIT, see [LICENSE](LICENSE).

Built with [karoo-ext](https://github.com/hammerheadnav/karoo-ext) by Hammerhead, licensed under the Apache License 2.0.

BoschData is an independent project, not affiliated with or endorsed by Bosch, SRAM or Hammerhead. "Bosch" and "Smart System" are trademarks of Robert Bosch GmbH. Hammerhead and Karoo are trademarks of SRAM, LLC.

If you build on this code, or on its ideas, a mention is much appreciated: a link to this repository is enough.
