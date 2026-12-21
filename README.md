# OpenBBS

Open source firmware and configuration tool for the Bafang BBS02 and BBSHD mid-drive motor controllers.

OpenBBS is a fork of [bbs-fw](https://github.com/danielnilsson9/bbs-fw) by Daniel Nilsson. It started from the bbs-fw development branch after release 1.5.0 and focuses on making the firmware dependable on the BBS02. All of the original functionality is kept; credit for the design and nearly all of the code belongs to the bbs-fw project.

OpenBBS is maintained by Alex Janecek and was developed with assistance from Claude (Anthropic).

⚠️ Warning: The firmware should NOT be flashed or configured while the eBike battery is charging!

**Download:** [Releases](../../releases)  
**Install:** [Flashing OpenBBS](docs/Flashing.md)  
**Configure:** [OpenBBS Tool](docs/Config-Tool.md)

## Status and tested hardware

OpenBBS is developed and tested by one person on his own bikes. Treat it as experimental and ride carefully after flashing.

| Hardware | Status |
|---|---|
| BBS02B, MCU STC15F2K60S2 | **Tested.** Two BBS02B controllers, one stock and one with upgraded MOSFETs (the MCU type was read from the upgraded one), with throttle, gear sensor, brake sensors and a speed sensor with two magnets |
| BBS02B, MCU IAP15F2K61S2 | Not tested |
| BBSHD | **Not tested.** The firmware builds and a firmware file is provided, but none of the OpenBBS changes have been run on a BBSHD |
| TSDZ2 | Not tested, no firmware file provided. Builds from source |
| Display | Tested with the Bafang SW102T |
| Android app | Tested on an Amazon Fire tablet, Fire OS 7 (Android 9) |

## How OpenBBS differs from bbs-fw

OpenBBS has its own version numbering (starting at 1.0.0) and its own settings format. **OpenBBS firmware must be configured with OpenBBS Tool.** The bbs-fw config tool does not work with it, and OpenBBS Tool cannot write settings to bbs-fw firmware.

OpenBBS Tool can still *read* settings from a controller running bbs-fw, so you can carry your configuration across:

1. Connect OpenBBS Tool to the controller while it still runs bbs-fw, choose Flash > Read, then File > Save As.
2. Flash the OpenBBS firmware. This resets the controller to default settings.
3. Connect again, choose File > Open, then Flash > Write. Power cycle the controller.

See [Flashing OpenBBS](docs/Flashing.md) for the full procedure.

### Firmware changes

* **Shift sensor input is filtered.** bbs-fw reads the pin unfiltered, so electrical noise is taken for gear shifts and power cuts in and out. This was seen on a BBS02B controller with upgraded MOSFETs. The filter time is a setting (1-25 ms, default 10 ms).
* **Brake input is filtered** (2 ms).
* **Throttle signal is averaged** over a few samples instead of using single readings.
* **Speed is read correctly with several magnets.** The minimum time between speed pulses now scales with the configured number of signals per wheel rotation. With a fixed 50 ms the speed was read too low at speed with more than one magnet.
* **Settings are checked by the firmware.** A configuration with values that would make the firmware misbehave is refused: max current above the controller limit, zero current ramp, low voltage cutoff at or above max battery voltage, throttle end above 4500 mV or less than 500 mV above throttle start, and similar.
* **Commands to the motor control MCU are resent** if they are not acknowledged.
* **Speed sensor error (21h) is shown on the display** when the motor has been powered for 15 seconds without a speed signal. Power is not cut.
* **A race in the serial transmit code is fixed**, which could send bytes out of order.
* **Drivetrain pretension** (from the bbs-fw development branch) has a configurable current (1-10% of max current, bbs-fw uses a fixed 1%), is not applied on disabled assist levels such as level 0, releases with some hysteresis below the cutoff speed, and no longer counts as pedaling for the global throttle speed limit.
* **Diagnostics without the event log.** Building with `SHIFT_DIAG=1` shows shift sensor input statistics in the display's range field, for setups where the display and programming cable share a port.
* The firmware builds on macOS as well as Linux and Windows.

### Configuration tool changes

* The current limit follows the connected controller. Opening a configuration file no longer lifts the limit, and the controller type is saved in configuration files.
* The temperature sensor list only offers sensors the controller has. On a BBS02, selecting only the motor sensor used to turn off thermal protection.
* Validation matches the firmware's checks, including the throttle voltage range and battery voltages.
* Communication errors show a message instead of closing the tool.
* Reset Configuration and Reset Voltage Calibration ask for confirmation.
* After writing, the tool reminds you to power cycle the controller. Several settings are only applied at startup.

## Building

**Firmware** needs [SDCC](https://sdcc.sourceforge.net/) and make:

```
cd src/firmware
make all TARGET_CONTROLLER=BBS02
```

`TARGET_CONTROLLER` is one of `BBS02`, `BBSHD` or `TSDZ2`. The result is `bbs-fw.hex`, see [Flashing OpenBBS](docs/Flashing.md). Released firmware files are built with SDCC 4.6.0.

**OpenBBS Tool** is a Windows application and needs the .NET SDK. It can be built on Windows, or on macOS and Linux with:

```
dotnet publish src/tool/bbs-fw-tool.csproj -c Release -p:EnableWindowsTargeting=true
```

Running it requires the .NET 6 Desktop Runtime on Windows.

**OpenBBS Tool for Android** is in `src/android` and needs the Android SDK and JDK 17 or 21. Open the folder in Android Studio, or build with:

```
cd src/android
./gradlew assembleDebug
```

## Credits and license

OpenBBS is released under the GPL License, Version 3, the same license as bbs-fw. See [LICENSE](LICENSE).

* bbs-fw, Copyright (C) Daniel Nilsson. If you find this work useful, consider supporting the original project with a [donation](https://www.paypal.com/donate/?business=LVAYFCMQYN8F4&no_recurring=0&item_name=BBSHD-FW&currency_code=USD) to its author.
* OpenBBS modifications, Copyright (C) Alex Janecek, 2026, developed with assistance from Claude (Anthropic).

Please report problems with OpenBBS to this project, not to bbs-fw.

## Known Issues
* ⚠️ bbs-fw lists itself as unstable on BBS02 controllers. OpenBBS fixes the causes found so far (see above) but has only been run on two BBS02B controllers.
* Not tested on BBSHD or TSDZ2, see [Status and tested hardware](#status-and-tested-hardware).
* Pretension current can only be set in whole percent of max current, this is a limit of the motor control protocol.

## Features inherited from bbs-fw

* ✅ A bit more power without hardware modifications! (max 33A). 
* ✅ No upper voltage limit in software, can by default run up to 63V (maximum rating of components).
* ✅ Support lower voltage cutoff for use with e.g. 36V battery.
* ✅ Smooth Throttle/PAS override.
* ✅ Optional separate set of street legal & offroad assist levels which can be toggled by a key combination.
* ✅ Support setting road speed limit per assist level.
* ✅ Support setting cadence limit per assist level.
* ✅ Support cruise assist levels (i.e. motor power without pedal or throttle input).
* ✅ Thermal limiting gradual ramp down.
* ✅ Low voltage gradual ramp down.
* ✅ Voltage calibration for accurate LVC and low voltage ramp down.
* ✅ Display motor/controller temperature on standard display.
* ✅ Use of speed sensor is optional.

![Config Tool](https://github.com/user-attachments/assets/1534c303-b25f-4fa4-8b37-5b74ade4a800)

## Supported Hardware

### BBSHD

Revision | MCU          | Released    | Comment
-------- | ------------ | ----------- | --------------------
V1.4     | STC15W4K56S4 | ~2017       | V1.3 printed on PCB, sticker with 1.4.
V1.5     | IAP15W4K61S4 | ~2019       | V1.4 printed on PCB, sticker with 1.5.

### BBS02B
There are compatibility issues reported, this firmware is suspected to be incompatible with older BBS02 controllers.
If you have a newer BBS02B you are probably fine, if you have an older controller it might not be a good idea to flash this firmware.

Revision | MCU          | Released    | Comment
-------- | ------------ | ----------- | --------------------
V1.?     | STC15F2K60S2 |             | Supported from BBS-FW version 1.1
V1.?     | IAP15F2K61S2 |             | Supported from BBS-FW version 1.1

BBS02A - No idea, not tested, not recommended to try unless you have an already bricked controller.

### TSDZ2
Compatible with TSDZ2A/B using the STM microcontroller (which is nearly all off them).

### Displays and Controller 

Only displays with the Bafang display protocol can work. 

Also the controllers need to be those, that are officially designed by Bafang, respectively Tongshen. 

Some shops sell kits with their own controller.

## Legal
* Installing this firmware will void your warranty.
* The authors cannot be held responsible for any damage or injuries caused by the use of this firmware, use at your own risk.
