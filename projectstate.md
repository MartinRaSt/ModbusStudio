# Project state

Goal: a complete Android tablet application for working with Modbus over a
USB to RS485 converter. Design: [2026-12-23](documentation/2026-12-23-complete-app-design.md).

## Done (2026-12-23)

- Project builds with Android Studio 2026.2.2 for Android 10 and newer
- Phase 1: new look, connection, commands from a form and in HEX, log, simulation, About
- Signed release (`build_release.bat`), scripts for GitHub

## To verify on hardware (author)

- USB permission: allow, refuse
- Each converter type at 9600 and at the highest speed used. If a converter is silent or
  blocks the bus, suspect RTS: it is permanently on
- Pulling the cable while idle and during a command: one message, then a clean reconnect
- STOP during a request followed at once by another request

## Next

1. Phase 2: repetition of macros, form for macros, device address `@`, `BYTES`, chart
2. Phase 3: data folder, backup, bus scan, encrypted SMTP password
