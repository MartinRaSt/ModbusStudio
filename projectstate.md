# Project state

Goal: a complete Android tablet application for working with Modbus over a
USB to RS485 converter. Design: [2026-12-23](documentation/2026-12-23-complete-app-design.md).

## Done (2026-12-23)

- Project builds with Android Studio 2026.2.2 for Android 10 and newer
- Phase 1: new look, connection, commands from a form and in HEX, log, simulation, About
- Phase 2: macro form, repetition, device address `@`, `BYTES`, screen Values with a chart
- Phase 3: export folder, backup, deleting old recordings, bus scan, encrypted SMTP password
- Independent review of the communication core, 14 findings fixed
- Signed release (`build_release.bat`), scripts for GitHub

## Done (2026-12-25)

- Version 1.10: addresses 0 (all devices, only writing) and 248 to 255; at 254 a device may answer with its own address
- Version 1.9: e-mail through the mail app of the tablet next to SMTP, text size as in the tablet
- Version 1.8: list of recorded logs of each device with view, print, e-mail, share and save; database version 3
- Version 1.7: macros grouped by device and for all devices, more standard speeds, endian names of word orders
- Version 1.6: any number of photos and documents (PDF, text) of a device with notes, database version 2
- Version 1.5: SQLite database with migrations, photo and PDF of a device, complete backup
- Version 1.4: log always visible, tabs Command and Line, macro from the current command, `SEND_HEX`
- Version 1.3: Modbus TCP, numbering from 1, switch for the CRC, network bytes in the log

## To verify on hardware (author)

- Modbus TCP with the real converter (192.168.4.10:8899): read, write, search for devices
- USB permission: allow, refuse
- Each converter type at 9600 and at the highest speed used. If a converter is silent or
  blocks the bus, suspect RTS: it is permanently on
- Pulling the cable while idle and during a command: one message, then a clean reconnect
- A slow device with a short timeout: a late answer must not be shown for another address
- Address 254 on a device that supports it, and a write to address 0
- STOP during a request followed at once by another request

## Next

1. Test on hardware, see above
2. Test sending e-mail with a real mail server
