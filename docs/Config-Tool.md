# OpenBBS Tool

OpenBBS Tool configures a controller running OpenBBS firmware. It is a Windows program, download `OpenBBSTool.exe` from the [releases](../../releases). It needs the [.NET 8 Desktop Runtime](https://dotnet.microsoft.com/download/dotnet/8.0) (x64); Windows offers to download it if it is missing.

The program is not signed, so Windows may show a "Windows protected your PC" warning the first time. Choose **More info**, then **Run anyway**.

OpenBBS firmware must be configured with OpenBBS Tool. The bbs-fw config tool does not work with it. OpenBBS Tool can read settings from bbs-fw firmware but cannot write to it.

![OpenBBS Tool for Windows, System tab](images/windows-system.png)

## Connecting

1. Power off the controller.
2. Unplug the display and connect the programming cable in its place.
3. Select the cable's COM port and click **Connect**.
4. Power on the controller.

The tool shows the controller type and firmware, for example "OpenBBS 1.2.0".

![Connection tab, connected to a BBS02 running OpenBBS 1.2.0](images/windows-connection.png)

* **Flash > Read** loads the settings stored in the controller.
* **Flash > Write** stores the settings shown in the tool. **Power the controller off and on afterwards**, several settings are only applied at startup.
* **Flash > Reset** restores default settings in the controller.
* **File > Save As / Open** keeps settings in a file.

The display and the programming cable use the same connector, so the event log can only be used with the display unplugged.

The **Assist Levels** tab holds the settings of each assist level:

![Assist Levels tab](images/windows-assist-levels.png)

The **Event Log** tab shows what the firmware reports while it runs:

![Event Log tab](images/windows-event-log.png)

## Android

OpenBBS Tool is also available as an Android app, for tablets and phones with a USB port that supports USB host mode (OTG). It has the same screens and settings as the Windows program, and settings files can be exchanged between the two.

| Connection | System | Assist Levels | Event Log |
|---|---|---|---|
| <img src="images/android-connection.png" alt="Android app, Connection tab" width="200"> | <img src="images/android-system.png" alt="Android app, System tab" width="200"> | <img src="images/android-assist-levels.png" alt="Android app, Assist Levels tab" width="200"> | <img src="images/android-event-log.png" alt="Android app, Event Log tab" width="200"> |

You need a USB OTG adapter to plug the programming cable into the device. To find out whether a device supports the cable before installing, try a serial terminal app such as Serial USB Terminal, if it lists the cable the device will work.

1. Download the `.apk` file from the [releases](../../releases) and open it on the device. Android asks you to allow installing apps from that source.
2. Power off the controller, unplug the display and connect the programming cable in its place.
3. Plug the cable into the device. Allow the app to use the USB adapter when asked.
4. Press **Connect**, then power on the controller.

**Read** and **Write** are in the top bar. Open, Save As, Reset and units are in the menu at the top right.

Tested on an Amazon Fire tablet with Fire OS 7 (Android 9). Android 7 or later is required.

## Settings

Most settings are the same as in bbs-fw and are described in the [bbs-fw configuration guide](https://github.com/danielnilsson9/bbs-fw/wiki/Configuration-Tool). The differences in OpenBBS:

### Limits

The firmware refuses settings outside these limits, and the tool reports them before writing.

| Setting | Limit |
|---|---|
| Max Current | 30 A on BBS02, 33 A on BBSHD |
| Low Voltage Cutoff | Must be lower than Max Battery Voltage |
| Throttle End | At most 4500 mV, and at least 500 mV above Throttle Start |
| Temperature Sensor | Only sensors the controller has. The BBS02 has no motor sensor |

### Shift Sensor Filter Time (ms)

Time the shift sensor signal must be present before it counts as a gear shift, 1 to 25 ms, default 10. This keeps electrical noise from being taken for shifts. If power cuts in and out with the shift sensor enabled, increase it.

### Signals (per rotation)

Number of magnets on the wheel for the speed sensor. OpenBBS reads speed correctly with several magnets. More magnets make the speed reading respond faster at low speed.

### Pretension Chain, Pretension Mode, Pretension Speed Cutoff, Pretension Current (%)

Pretension keeps the motor turning at a low current while you coast, so the drivetrain is already taut when you pedal or use the throttle again. It is off by default and needs the speed sensor.

* **Pretension Mode** selects when it is applied:
  * **Coasting** (default): whenever you coast above the cutoff speed.
  * **Backpedal**: only after you pedal backwards about a quarter turn while above the cutoff speed. It then stays on until you brake, pedal forwards again or slow down below the cutoff speed. After that it stays off until the next backpedal.
* It is only applied above the **Pretension Speed Cutoff** and releases a little below it. It is never applied at standstill, also with the cutoff set to 0.
* **Pretension Current** is 1 to 10 percent of Max Current, default 3. The motor only accepts whole percent steps. Too low and nothing happens, too high and the bike is pushed along while coasting. Start low and go up one step at a time.
* Braking cancels it. In Coasting mode it comes back half a second after the brake is released if the bike is still above the cutoff speed. In Backpedal mode it stays off, and a backpedal is ignored while braking and for half a second after.
* It is not applied on disabled assist levels such as level 0.
* On a Cruise level it is applied while cruise is disengaged. In Backpedal mode, pedaling backwards half a turn both disengages cruise and starts pretension.

While pretension is active the bike slows down less when you stop pedaling. Use the brakes as usual.

### Speed sensor error (21h)

With the speed sensor enabled, the display shows error 21 if the motor has been powered for 15 seconds without any signal from the speed sensor. Power is not cut. The error clears when a signal is seen. If you ride without a speed sensor, untick **Speed Sensor**.
