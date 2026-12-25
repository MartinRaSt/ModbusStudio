# Architecture

Single-module Android application, package `cz.radvansky.modbusstudio`.

```
StudioScreen (Devices, Macros, Values, Communication, Settings) -> StudioViewModel
StudioViewModel -> ModbusSession -> ModbusTransport: UsbTransport, TcpTransport or SimulatedTransport
                -> MacroRunner -> ModbusSession
                -> StudioRepository, SettingsStore, MailExporter
```

- `protocol` is pure Kotlin. `Command.kt` turns user input into frames and reports
  `InputException`; `Response.kt` checks answers and reports `ModbusException`. Both carry an
  enum, the UI translates it.
- `ModbusSession` is the only owner of the connection. It allows one request at a time, repeats
  only reads and reports every frame to the log.
- `UsbTransport` reads continuously in the background, because short read timeouts of the USB
  library lose bytes. An answer ends when its length and CRC match, or after silence.
  Timing rules are in `SerialTiming.kt`.
- `TcpTransport` speaks Modbus TCP. Everything above it works with RTU frames; it swaps the CRC for the
  network header and back. `onWire` gives the log the bytes that really travelled. The connection is
  set once for the whole app (`AppSettings`), not per device.
- `UsbConnector` finds the converter and asks for permission.
- `UsbTransport` also waits for the late answer of an unanswered request before it asks the same
  slave for something else. `UsbTransportTest` runs it over a fake port.
- `MacroScript.kt` parses the whole script before anything is sent. `MacroRunner` runs the cycles,
  `ValueRun` holds the samples for the Values screen; the CSV file gets every cycle.
- Devices and macros are in SQLite (`StudioDatabase.kt`). A change of the tables is a new item in
  `MIGRATIONS`; Android runs all missing items in one transaction, after a copy of the database was made
  (`studio.db.v1` and so on). A damaged database is never deleted. Version 1.5 took the data over from
  `devices.json` and `macros.json`, which stay in place.
- Photos and documents are in `files/attachments`, the table `attachments` holds their names and notes. A file never
  changes; files no device uses are deleted at start when they are more than a day old.
- Recorded logs are CSV files; the table `logs` tells the device and the start of each. The first message after the
  recording was turned on, the device was changed or the app started creates a new one.
- A backup is a ZIP: `attachments/`, `logs/`, `values/` and, last, `backup.json` with devices, macros and
  settings. `StudioRepository.openBackup` unpacks and checks all of it before anything is replaced.
  Older backups, a JSON file only, can be restored too.
- Macros stop when the app goes to the background (`MainActivity.onStop`), because Android may
  freeze it and continue much later.

## Known limitations

- PDF files locked with a password and texts over 1 MB are refused.
- A backup can have at most 2 GB.
- Network converters that only pass RTU bytes through a TCP port are not supported, only Modbus TCP.
- On a tablet with mobile data Android may not use a Wi-Fi without internet for the connection.
- An answer that arrives after the timeout, during a retry, can be taken for the answer to the
  retry. Modbus RTU has no request number; Modbus TCP has one and is not affected.
- Macros do not run in the background.
- The screen keeps at most 5000 cycles, fewer with many values per cycle; the chart draws 8 lines.
- The SMTP password is encrypted with a key of the tablet, so it cannot be moved to another one.
