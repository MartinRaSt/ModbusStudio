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
- `StudioRepository` stores JSON files atomically; new fields need a default in the load function.
  `Backup.kt` checks a backup completely before it replaces anything.
- Macros stop when the app goes to the background (`MainActivity.onStop`), because Android may
  freeze it and continue much later.

## Known limitations

- Network converters that only pass RTU bytes through a TCP port are not supported, only Modbus TCP.
- On a tablet with mobile data Android may not use a Wi-Fi without internet for the connection.
- An answer that arrives after the timeout, during a retry, can be taken for the answer to the
  retry. Modbus RTU has no request number; Modbus TCP has one and is not affected.
- Macros do not run in the background.
- The screen keeps at most 5000 cycles, fewer with many values per cycle; the chart draws 8 lines.
- The SMTP password is encrypted with a key of the tablet, so it cannot be moved to another one.
