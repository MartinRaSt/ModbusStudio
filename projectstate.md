# Project state

Goal: a complete Android tablet application for working with Modbus over a
USB to RS485 converter.

## Done (2026-12-23)

- The project builds: manifest file name, XML headers, AndroidX setting and three
  Kotlin compile errors fixed, Gradle wrapper added
- Builds with the JDK of Android Studio 2026.2.2 (AGP 9.5.3, Gradle 9.6.0);
  minimum Android version is 10
- Scripts for updating from and pushing to GitHub
- Unit tests for CRC, frame building, word order and expressions
- README and documentation

## Next

Design of the complete app: [2026-12-23](documentation/2026-12-23-complete-app-design.md), waiting for approval.

1. Connect the USB port to the UI: permission, driver selection, connect, disconnect
2. Run terminal commands and macros, show responses in the terminal
3. Validate every response: CRC, exception, slave ID, function
4. Edit and delete devices and macros, including parity, stop bits and word order
5. Commands for FC 02, 05 and 0F
6. Encrypted storage of the SMTP password
7. Test on a tablet with a real converter and device
