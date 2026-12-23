# User guide

## Connecting

1. Connect lines A and B of the converter to the bus. Labelling differs between
   manufacturers; if nothing answers, try swapping them.
2. Plug the converter into the tablet, with an OTG adapter if needed.
3. On **Devices** select or add the device. Address, speed, parity and stop bits must match it.
4. Press **Connect** and allow access to the converter.

**Try without a device** connects a simulated device. The top bar then shows SIMULATION.

## Communication

**Fill in a form**: choose what to do, the start address and how many registers, bytes or
values. Modbus transfers whole registers of 2 bytes, so 5 bytes are read as 3 registers and
the first 5 bytes are used. Turn on "The address is from documentation" for the 40001 notation.

**Type bytes (HEX)**: type or paste the command. A missing CRC is added, a correct one is
kept, a wrong one is reported. "Send exactly as typed" turns this off, and the answer is then
shown without checking.

The bytes to be sent are always shown above **Send**. Writing asks for confirmation. A read
without an answer is repeated as set in the device; a write is never repeated.

## Log

Each line shows the time, SENT, RECEIVED or ERROR, the bytes and their meaning. The screen
keeps the last 2000 records. "Record the communication to a file" turns the CSV file on and off.
Files are shared or e-mailed from **Settings**.

| Column | Meaning |
|---|---|
| `timestamp` | Local time, `yyyy-MM-dd HH:mm:ss.SSS` |
| `direction` | `TX`, `RX` or `ERR` |
| `mode` | Function, for example `FC03`; `SIM` marks the simulation |
| `payload` | Bytes in HEX |
| `detail` | Error, slave, address, count, values |

## Macros

1. On **Macros** press **New macro** and enter a name.
2. **Fill in a form** for one command: what to do, the start address, how many and the value type.
   **Write commands** allows more commands, see [macro language](macro-language.md).
3. Choose how many times to repeat it and how often, and whether it belongs only to this device.
4. Press **Run**. A macro that writes asks for confirmation. STOP at the top ends it.

Macros run only while the app is on the screen.

## Values

Opens by itself when a macro runs. It shows the last reading, a chart, statistics and a table.
Touch the chart to see exact values; touch a name under it to hide a line. A failed read is a gap
in the chart and a word in the table, never a zero. Every run is saved to a CSV file, which can be
shared or e-mailed; the chart can be shared as a picture.

## Finding a device

On **Devices**, **Test the connection** asks the selected device for one register. **Search for devices**
tries addresses 1 to 247 with the speed and parity of the selected device. Only reads are sent.

## Data and backup

In **Settings**: the location of the files, export to a folder of your choice (also a USB stick or
SD card), deleting old recordings, and backup of devices and macros to one file. Restoring
replaces the current devices and macros. Uninstalling the app deletes its files, so export first.

The SMTP password is encrypted by the tablet and is not part of the backup. Use an app password.
