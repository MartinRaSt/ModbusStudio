# Architecture

Single-module Android application, package `cz.radvansky.modbusstudio`.

```
StudioScreen (Devices, Macros, Communication, Settings) -> StudioViewModel
StudioViewModel -> ModbusSession -> ModbusTransport: UsbTransport or SimulatedTransport
                -> ExtendedMacroRunner -> ModbusSession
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
- `UsbConnector` finds the converter and asks for permission.
- `StudioRepository` stores JSON files atomically; new fields need a default in the load function.

## Known limitations

- An answer that arrives after the timeout, during a retry, can be taken for the answer to the
  retry. Modbus RTU has no request number.
- Macro lines name the slave ID; only the serial settings come from the selected device.
- Macros do not support functions 02, 05 and 15, and `FLOAT64` ignores the word order.
- The SMTP password is stored unencrypted.
