# Design: complete Modbus application for a tablet

Status: approved by the author on 2026-12-23, with the read range section added on request.

## Goal

An Android 10+ tablet application that lets a person, including an older one with
weaker eyesight, talk to Modbus RTU devices over a USB to RS485 converter, see every
byte sent and received, run device macros repeatedly and view the values in a chart.

Requested by the author: device macros with repetition, chart in a separate tab,
hexadecimal log of sent and received bytes, automatic CRC or a complete frame typed
from documentation, About with version, data location, log export, switching the log
on and off, large text, buttons and labels. Everything else here is a proposal.

## Readability

- Body text 20 sp, values 28 sp or larger, headings 28 sp; Android font scaling is respected
- Buttons at least 64 dp high, always with a text label, never an icon alone
- Text size setting: large (default), larger, largest; light and dark high contrast theme
- State is never shown by colour alone: sent, received and error also have a word and an arrow
- Czech UI on a Czech tablet, English otherwise (`values` and `values-cs`)
- Plain error messages with advice, for example "The device did not answer. Check the
  wiring, address and speed."

## Screens

A navigation bar with large labelled items is on the left. The top bar always shows the
connection state, the selected device, Connect or Disconnect, and STOP during a run.

1. **Devices**: add, edit, delete; address, speed, parity, stop bits, word order, response
   timeout, retries, ignore echo (some converters return the sent bytes). Connection test
   and a bus scan for addresses 1 to 247.
2. **Macros**: list with a large Run button; create, edit, copy, delete.
3. **Communication**: command entry and the communication log.
4. **Values**: chart and table.
5. **Settings**: text size, theme, log, data location, e-mail, backup, About.

## Communication

Two ways to send a command:

- **Form**: function (01-06, 0F, 10), read range or value to write. The frame is built by the app.
- **HEX**: bytes typed or pasted, with or without spaces. If the last two bytes are a valid
  CRC, the frame is sent unchanged; otherwise the CRC is appended. A switch "send exactly
  as typed" disables this for non-standard devices.

### Read range

The form for a reading function, in Communication and in macros, asks for:

- **Start address**, decimal or hexadecimal (`0x0FA0`), sent exactly as typed. A switch
  "address from documentation (40001)" converts the 1-based notation: 00001 coils, 10001
  discrete inputs, 30001 input registers, 40001 holding registers.
- **Count and unit**. Functions 01 and 02 count bits. Functions 03 and 04 offer words
  (registers), bytes, or values of the selected type.

The app converts the unit to what Modbus sends and shows it in words, for example
"5 bytes = 3 registers, addresses 100 to 102, first 5 bytes used". The limits are 2000 bits
and 125 registers per request, and the range must end at address 65535 or lower. A range
outside the limits is refused with an explanation, never shortened.

The exact bytes to be sent, with the CRC marked, are shown before sending.

The log shows time, direction, bytes in HEX and an explanation (function, values, CRC
correct or wrong, exception meaning). It keeps the last 2000 lines on screen, with pause,
clear, copy and an errors-only filter. The switch "Record to file" turns the CSV log on
and off; the screen always shows the communication.

## Macros

The script stays the only stored form. A form creates and edits simple macros by generating
a script line, so there is one interpreter. Additions to the language:

- `@` as the slave ID means the address of the selected device
- `BYTES n` uses only the first n bytes of the response, for example
  `READ_HR @ 100 3 HEX BYTES 5` reads 3 registers (6 bytes) and returns 5 bytes
- a numeric read of several registers returns all values, each as its own series
- commands for functions 02, 05 and 0F

Repetition belongs to the macro: count (or until stopped) and interval in ms. If a cycle
takes longer than the interval, the next one starts immediately and cycles never overlap.
A macro that writes asks for confirmation once before the run. The screen stays on during
a run; running in the background is not supported.

## Values

Each run stores time, series name, value and state. The chart is drawn with Compose Canvas,
without a new library: up to 8 series, colour-blind safe colours with distinct line styles,
last 100 points or everything, tap for the exact value. Below it are last, minimum, maximum,
average and error count, and a table. A failed read is a gap in the chart, never a zero.
Values are exported to CSV and the chart to PNG.

## Data and export

Working data stay in the app's storage. In Settings the user picks a folder through the
Android folder picker; "Export" copies logs and values there. Share and e-mail remain. The
current location and size of the data are shown. Devices and macros can be backed up to one
JSON file and restored. The SMTP password is encrypted with Android Keystore and is never
part of a backup.

## About

Version name and code, Git commit, Android version, project page, libraries and licences.

## Simulation

A simulated device can be selected instead of USB to learn and test the app without hardware.
It is never used automatically, the top bar shows SIMULATION and all its records are marked.

## Structure

- `protocol`: codec, response validation, frame explanation, HEX parser (pure Kotlin)
- `transport`: interface `ModbusTransport` with a USB and a simulated implementation
- `macro`: script parser and runner, independent of Android
- `session`: the only owner of the connection; one request at a time on the bus
- `storage`, `mail`, `ui` with one file per screen

Every response is checked for length, CRC, slave ID, function and exception. Unplugging the
converter ends the run with a message. Existing saved devices and macros stay readable.

## Verification

JVM tests for the protocol, HEX and CRC rules, script, repetition and simulated errors; build
and lint; start and basic flow on an Android emulator at the largest text size. Real USB
communication can only be verified by the author with a converter and a device.

## Order of work

1. New look, connection, Communication screen, log, simulation, About
2. Macros with the form and repetition, Values with the chart
3. Export and data location, backup, bus scan, encrypted password
