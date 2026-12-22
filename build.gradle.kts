// File: ModbusStudio/build.gradle.kts
plugins {
    // AGP 9 has Kotlin built in; the compose plugin version must match the Kotlin version AGP brings
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
}
