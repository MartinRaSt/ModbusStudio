# RS485 Modbus Studio

Android tablet application for working with Modbus devices over a USB to RS485
converter connected through USB OTG, or over the network with Modbus TCP. Written in Kotlin with Jetpack Compose.

> **Status: in development.** All functions below work with the built-in
> simulated device. Communication over a real USB converter is implemented and
> checked against the source of the USB library, but **not yet tested on hardware**.

## Features

| Feature | Status |
|---|---|
| Large text and buttons, light and dark theme, Czech and English | Done |
| Devices: address, 300 to 1,000,000 bps, parity, stop bits, word order, timeout, retries, echo | Done |
| Commands from a form: functions 01-06, 15, 16, start address, count in registers, bytes or values | Done |
| Commands typed in HEX, CRC checked or added automatically, can be turned off | Done |
| Modbus TCP over Wi-Fi | Done, not tested with a real converter |
| Communication log with sent and received bytes, recording to CSV, list of logs of a device, print, save, share and e-mail | Done, e-mail and printing on paper not tested |
| Simulated device for trying the app without hardware | Done |
| Macros per device: form or script, repetition with an interval, calculations | Done |
| Values: chart, statistics, table, CSV and picture | Done |
| Connection test and search for devices on the bus | Done |
| Photos and documents (PDF, text) of a device, with notes | Done |
| Export to a chosen folder, deleting old recordings, complete backup to one file | Done |

## Requirements

- A tablet with Android 10 (API 29) or newer, with USB host (OTG) support
- A USB to RS485 converter supported by
  [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android). The app
  registers for the USB vendor IDs of FTDI (1027), Silicon Labs (4292),
  QinHeng CH34x (6790) and Prolific (1659).

## Build

Open the project folder in Android Studio 2026.2.2 or newer, wait for the Gradle sync
and press Run. The project uses Android Gradle Plugin 9.5.3 and Gradle 9.6.0.

To build from the command line, set `ANDROID_HOME` to an Android SDK with platform 35
and `JAVA_HOME` to JDK 17 or newer (Android Studio's `jbr` folder works).

```
gradlew.bat :app:assembleDebug         build the APK
gradlew.bat :app:testDebugUnitTest     run unit tests
gradlew.bat :app:connectedDebugAndroidTest   test the database on a connected tablet
gradlew.bat :app:installDebug          install on a connected tablet
```

On Linux and macOS use `./gradlew`. The APK is written to
`app/build/outputs/apk/debug/app-debug.apk`. For a signed release run `build_release.bat`,
to also install it on a connected tablet run `install_to_tablet.bat`.

## Synchronization with GitHub (Windows)

- `update_from_github.bat` downloads the latest code. It stops if that would
  overwrite local changes.
- `commit_and_push.bat` lists all changes, asks for a commit message, commits
  everything and pushes it. An empty message cancels.

## Documentation

- [User guide](documentation/user-guide.md): screens, connection, log format
- [Macro language](documentation/macro-language.md): commands, types, expressions
- [Architecture](documentation/architecture.md): layers, data flow, known limitations
- [Release and updates](documentation/release.md): signed APK and AAB, signing key
- [Project state](projectstate.md): what is done and what comes next
