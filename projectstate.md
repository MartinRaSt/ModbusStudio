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

## To verify on hardware (author)

- USB permission: allow, refuse
- Each converter type at 9600 and at the highest speed used. If a converter is silent or
  blocks the bus, suspect RTS: it is permanently on
- Pulling the cable while idle and during a command: one message, then a clean reconnect
- A slow device with a short timeout: a late answer must not be shown for another address
- STOP during a request followed at once by another request

## Next

1. Test on hardware, see above
2. Test sending e-mail with a real mail server
