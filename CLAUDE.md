# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Android tablet app (Kotlin, Jetpack Compose) for Modbus RTU over a USB to RS485 converter.

## Commands

`JAVA_HOME` must point to JDK 17+ (Android Studio's `jbr` works) and `ANDROID_HOME` to the SDK; the default `java` on the author's machine is Java 8. In Git Bash use `./gradlew`.

```
gradlew.bat :app:assembleDebug
gradlew.bat :app:lintDebug
build_release.bat                      (tests, signed APK and AAB into release/)
gradlew.bat :app:testDebugUnitTest
gradlew.bat :app:testDebugUnitTest --tests "*ProtocolTest.float32RoundTripsInEveryWordOrder"
```

Must build in Android Studio 2026.2.2, whose bundled JDK is 25 (needs Gradle 9.1+), and run on tablets with Android 10+ (`minSdk` 29). AGP 9 has Kotlin built in: do not add the `org.jetbrains.kotlin.android` plugin, and keep the compose plugin at the Kotlin version AGP brings.

## Architecture

- Layers and data flow: `documentation/architecture.md`. All communication goes through `ModbusSession.exchange`; never call a transport directly.
- `protocol/` and `session/` are free of Android dependencies; keep them so, they are what the JVM tests cover.
- Errors are enums (`InputError`, `ModbusError`) translated in the UI. User texts exist in both `values/` and `values-cs/`; users are older people, so plain words, and the shared large controls from `ui/Components.kt`.
- Never repeat a write automatically, never truncate a value, never show a failed read as a number.
- Adding a field to a device or macro in `Models.kt` also requires: a new item at the end of `MIGRATIONS` and the read and write functions in `StudioDatabase.kt`, and the JSON functions in `StudioJson.kt` with a default, so that older backups can be restored. Never edit a released migration.
- After changing the storage run `gradlew.bat :app:connectedDebugAndroidTest` (needs a tablet, uses only the debug app).
- The version code is the number of git commits. The signing key is outside the repository (`documentation/release.md`); never copy it in.
- Files start with a `// File:` path comment. In XML it must come after the `<?xml ?>` declaration, otherwise the build fails.

Known limitations are in `documentation/architecture.md`, planned work in `projectstate.md`. Update them, and the status table in `README.md`, when behaviour changes.
