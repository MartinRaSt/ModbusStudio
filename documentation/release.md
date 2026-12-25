# Release and updates

To build and install on a tablet connected by USB, run `install_to_tablet.bat`. The data in the
tablet stay.

Run `build_release.bat`. It runs the unit tests and creates in `release/`:

- `ModbusStudio-<version>.apk` for direct installation on a tablet
- `ModbusStudio-<version>.aab` for Google Play

The version name is set in `app/build.gradle.kts`. The version code is the number of git
commits, so commit before building; a newer release then installs over the older one and
keeps the data.

## Signing key

The key and its password are outside the repository and must never be committed:

- `%USERPROFILE%\.android\modbusstudio\release.jks`
- `%USERPROFILE%\.android\modbusstudio\signing.properties`

**Back up both files to a safe place.** Without them no update can be installed over an
already installed application; users would have to uninstall it and lose their data. To
build on another computer, copy both files to the same folder and correct the path in
`signing.properties`.

A debug build from Android Studio is a separate application (`.debug`) with its own data, so
both can be installed at the same time.
