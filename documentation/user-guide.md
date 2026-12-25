# User guide

## Connecting over USB

1. Connect lines A and B of the converter to the bus. Labelling differs between
   manufacturers; if nothing answers, try swapping them.
2. Plug the converter into the tablet, with an OTG adapter if needed.
3. On **Devices** select or add the device. Address, speed, parity and stop bits must match it.
4. Press **Connect** and allow access to the converter.

## Connecting over the network (Modbus TCP)

1. Connect the tablet to the same Wi-Fi as the network converter.
2. In **Settings**, section **Connection**, choose Network and enter the address and port,
   for example `192.168.4.10` and `8899`.
3. On **Devices** select or add the device. Its address is the Unit ID. Speed and parity are set in
   the converter; the values in the device are not used.
4. Press **Connect**.

The converter must speak Modbus TCP. One that only passes serial bytes through does not work.

**Try without a device** connects a simulated device. The top bar then shows SIMULATION.

## Communication

The **Command** tab prepares and sends commands, the **Line** tab controls the log. The log is always
visible next to them, in portrait below them.

**Form**: choose what to do, the start address and how many registers, bytes or
values. Modbus transfers whole registers of 2 bytes, so 5 bytes are read as 3 registers and
the first 5 bytes are used. Turn on "Numbered from 1" when
the first register is 1 or 40001 (Base Addr 1 in QModMaster); otherwise the first one is 0.
A register has 2 bytes and is always written whole.

**By hand (HEX)**: type or paste the command. A missing CRC is added, a correct one is
kept, a wrong one is reported.

**Add CRC** applies to both ways. When it is off, nothing is added and the
answer is shown as bytes without checking. A network connection never uses a CRC.

The bytes to be sent are always shown above **Send**. Writing asks for confirmation. A read
without an answer is repeated as set in the device; a write is never repeated.

**Save as macro** saves the current command under a name. **Macro to send** chooses a saved macro and
**Run** sends it; the log shows it as it goes.

## Log

Each line shows the time, SENT, RECEIVED or ERROR, the bytes and their meaning, also for macros.
Over the network the first 6 bytes are the network header. The
newest line is at the bottom and the log follows it, unless you scroll up. The bar on the right can be
dragged. The screen keeps the last 2000 records. "Record the communication" turns the recording on and off.

**Logs** in the menu, or the button **Logs** of a device, shows the recorded logs. A new one is started by the first
message after the recording is turned on, another device is chosen, the app is started, or **Start a new log** is
pressed. An opened log can be printed (or saved as PDF in the print window), e-mailed, shared with another app, or
saved as a copy. Logs of a deleted device, and logs older than version 1.8, are under **All devices**.

A log is a CSV file with these columns:

| Column | Meaning |
|---|---|
| `timestamp` | Local time, `yyyy-MM-dd HH:mm:ss.SSS` |
| `direction` | `TX`, `RX` or `ERR` |
| `mode` | Function, for example `FC03`; `SIM` marks the simulation, `TCP` the network |
| `payload` | Bytes in HEX |
| `detail` | Error, slave, address, count, values |

## Macros

Each device can have its own macros, and there are macros for all devices. The **Macros** screen shows both
groups; choose the device at the top. A macro for all devices uses the address of the selected device (`@`).

1. Press **New macro** in the group it should belong to and enter a name.
   **Who is the macro for** offers all devices and can be changed later.
2. **Fill in a form** for one command: what to do, the start address, how many and the value type.
   **Write commands** allows more commands, see [macro language](macro-language.md).
3. Choose how many times to repeat it and how often.
4. Press **Run**. A macro that writes asks for confirmation. STOP at the top ends it.

Macros run only while the app is on the screen.

## Values

Opens by itself when a macro runs. It shows the last reading, a chart, statistics and a table.
Touch the chart to see exact values; touch a name under it to hide a line. A failed read is a gap
in the chart and a word in the table, never a zero. Every run is saved to a CSV file, which can be
shared or e-mailed; the chart can be shared as a picture.

## Photos and documents of a device

When you add or edit a device, you can take or choose **photos** and choose **documents** (PDF or plain text),
as many as you need, and write a note to each. The **Note** field above them belongs to the whole device.
Everything is copied to the app, so the originals can be deleted. The list of devices shows the first photo
small; touch it to see all of them enlarged. **Documents** opens a document or their list. Zoom photos and
PDF pages with two fingers, move with one.

## Special addresses

- **0**: all devices at once. Only for writing; no device confirms it.
- **254**: with some manufacturers a device answers here whatever its own address is. Connect only one device.
  **Test the connection** then shows its own address, if the device answers with it.
- **248 to 255**: reserved in the Modbus standard, use them only if the manual of the device says so.

## Finding a device

On **Devices**, **Test the connection** asks the selected device for one register. **Search for devices**
tries addresses 1 to 247 with the speed and parity of the selected device; over the network it waits for each as long
as the timeout of the device says. Only reads are sent.

## E-mail

Choose once in **Settings**, section **E-mail**, how to send and to whom. **Send by e-mail** at logs and values then
uses it. The mail app of the tablet, for example Gmail, opens a prepared message with the file; check it and send
it there. A server (SMTP) sends the file at once. **Share** offers all other apps.

## About

**About** in the menu shows the version of the app and of the database, and where the database,
photos, documents and recordings are stored.

## Data and backup

In **Settings**: the location of the files, export to a folder of your choice (also a USB stick or
SD card), deleting old recordings, and a complete backup.

**Save backup** writes everything to one ZIP file: devices with photos and documents, macros, recordings,
measured values and settings. Copy it to another tablet and use **Restore backup** there. Restoring
replaces devices, macros and settings and disconnects the converter; recordings are only added. The file
is checked first, a damaged one changes nothing. Uninstalling the app deletes its data, so save a
backup first.

The SMTP password is encrypted by the tablet and is not part of the backup. Use an app password.
