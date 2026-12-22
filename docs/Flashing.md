# Flashing OpenBBS (BBS02 and BBSHD)

This guide covers putting the OpenBBS firmware on a Bafang BBS02 or BBSHD controller. The procedure is the same as for [bbs-fw](https://github.com/danielnilsson9/bbs-fw/wiki/Flash-Firmware-(BBS02-&-BBSHD)), which this guide is based on.

## Read this first

* **You can brick your controller.** A wrong setting in the programming software can leave the controller unable to be programmed again. Follow the settings below exactly.
* **You cannot get the original Bafang firmware back** unless you have a copy of it for your controller. It cannot be read out of the controller. You can always flash bbs-fw or another OpenBBS version later.
* **Never flash or configure while the battery is charging.**
* Flashing will void your warranty. Check what is legal where you ride before raising power or speed limits.
* Coming from the original Bafang firmware or bbs-fw, the controller starts on default settings after flashing. Updating from an older OpenBBS version keeps your settings. If the controller runs bbs-fw or OpenBBS, save your settings first in either case, see [Keeping your settings](#keeping-your-settings).

### Is my controller supported?

OpenBBS runs on the same controllers as bbs-fw. The chip on the controller decides, and the programming software tells you which one you have in step 6 below.

| Controller | Chip (MCU) | Status |
|---|---|---|
| BBS02B | STC15F2K60S2 | **Tested** |
| BBS02B | IAP15F2K61S2 | Supported by bbs-fw, not tested with OpenBBS |
| BBSHD (revision 1.4) | STC15W4K56S4 | Supported by bbs-fw, **not tested with OpenBBS** |
| BBSHD (revision 1.5) | IAP15W4K61S4 | Supported by bbs-fw, **not tested with OpenBBS** |

If the software reports any other chip, do not continue. Older BBS02 controllers and the BBS02A are known to be incompatible with bbs-fw and therefore with OpenBBS.

## What you need

* A Windows computer.
* A Bafang programming cable (USB to the controller's display connector).
* The STC-ISP programming software from STC, the maker of the chip. bbs-fw recommends version 6.88 and advises against updating to newer versions.
* The firmware file for your controller from the [OpenBBS releases](../../releases):
  * `openbbs-<version>-bbs02.hex` for the BBS02
  * `openbbs-<version>-bbshd-UNTESTED.hex` for the BBSHD

## Flashing

1. Unplug the display from the controller and plug the programming cable in its place. Connect the cable to the computer.
2. Start STC-ISP.
3. Select the programming cable's COM port.
4. Power off the controller (switch off or disconnect the battery).
5. Click **Check MCU**.
6. Power on the controller. The log should show the chip type and end with "Complete!". If nothing happens, power off and try again from step 5.
7. Check the chip type against the table above. **Stop here if it is not listed.**
8. Select that chip under **MCU Type** and set the options:

   | Option | Setting |
   |---|---|
   | Min Baud | 2400 |
   | Max Baud | 57600 |
   | Select system clock source (internal) | Checked |
   | **Input IRC frequency** | **20.000 MHz** |
   | **Next time can program only when P3.2 & P3.3 are low** | **Unchecked** |
   | RESET pin used as I/O port | Checked |
   | Enable Low-Voltage reset | Checked |
   | Hardware enable WDT after power-on-reset | Unchecked |
   | Erase all EEPROM data next time program code | Unchecked |

   The two options in bold matter most. A wrong IRC frequency makes the firmware run at the wrong speed, and it will not work. Leaving the P3.2 & P3.3 option checked can lock you out of programming the controller again.

   The exact list of options depends on the chip. The bbs-fw guide has a [screenshot of the settings](https://github.com/danielnilsson9/bbs-fw/wiki/Flash-Firmware-(BBS02-&-BBSHD)) for a BBSHD controller; leave options not mentioned here as they are shown there.
9. Click **Open Code File** and select the `.hex` file.
10. Power off the controller.
11. Click **Download/Program**.
12. Power on the controller. Programming starts and takes a few seconds.

If it fails, power off and repeat from step 10. It often takes more than one attempt.

When it is done, unplug the programming cable. Before riding, connect [OpenBBS Tool](Config-Tool.md) and check the settings. Unless you updated from another OpenBBS version, the controller is on default settings.

On Linux and macOS, [stcgal](https://github.com/grigorig/stcgal) can be used in place of STC-ISP. This has not been tried with OpenBBS.

## Keeping your settings

When you update from an older OpenBBS version, the firmware keeps the stored settings. Settings which are new in the version you flash start on their default value. This needs **Erase all EEPROM data next time program code** to be unchecked as in the table above, and stored settings which the new version does not accept are replaced by defaults. Save your settings to a file before flashing so you can restore them if that happens.

Coming from bbs-fw the stored settings are not kept, but OpenBBS Tool can read them from the controller before you flash, so you do not have to enter them again.

1. **Before flashing**, connect OpenBBS Tool to the controller, choose **Flash > Read**, then **File > Save As**.
2. Flash OpenBBS as described above.
3. Connect OpenBBS Tool again, choose **File > Open**, check the settings, then **Flash > Write**.
4. Power the controller off and on.

OpenBBS checks settings more strictly than bbs-fw. If the tool reports a value outside its limits after opening your file, correct it and write again.

Settings from the original Bafang firmware cannot be carried over.

## Going back to bbs-fw

Flash a bbs-fw release the same way. bbs-fw cannot read OpenBBS settings, so the controller starts from bbs-fw defaults and must be configured with the bbs-fw config tool.
