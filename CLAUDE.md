# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Android tablet app (Kotlin, Jetpack Compose) for Modbus RTU over a USB to RS485 converter.

## Commands

`JAVA_HOME` must point to JDK 17+ (Android Studio's `jbr` works) and `ANDROID_HOME` to the SDK; the default `java` on the author's machine is Java 8. In Git Bash use `./gradlew`.

```
gradlew.bat :app:assembleDebug
gradlew.bat :app:lintDebug
gradlew.bat :app:testDebugUnitTest
gradlew.bat :app:testDebugUnitTest --tests "*ProtocolTest.float32RoundTripsInEveryWordOrder"
```

Must build in Android Studio 2026.2.2, whose bundled JDK is 25 (needs Gradle 9.1+), and run on tablets with Android 10+ (`minSdk` 29). AGP 9 has Kotlin built in: do not add the `org.jetbrains.kotlin.android` plugin, and keep the compose plugin at the Kotlin version AGP brings.

## Architecture

- UI path: `StudioScreen` -> `StudioViewModel` -> `StudioRepository` / `MailExporter`. State is Compose `mutableStateOf` in the ViewModel, not Flow.
- Communication path: `ExtendedMacroRunner` -> `ModbusCodec` + `ValueConverter` -> `UsbRs485Client`, logging through `StudioRepository`. **Nothing instantiates this path yet**: the terminal's "Queue" button only logs, and USB permission is never requested.
- `protocol/` is free of Android dependencies; keep it so, it is what the JVM tests cover.
- Adding a field to a model in `Models.kt` also requires changing both its load and save function in `StudioRepository` (hand-written JSON).
- A new macro command goes into the `when` in `ExtendedMacroRunner.run` and into `documentation/macro-language.md`.
- Files start with a `// File:` path comment. In XML it must come after the `<?xml ?>` declaration, otherwise the build fails.

Known limitations are in `documentation/architecture.md`, planned work in `projectstate.md`. Update them, and the status table in `README.md`, when behaviour changes.
