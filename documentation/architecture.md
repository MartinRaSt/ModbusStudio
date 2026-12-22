# Architecture

Single-module Android application, package `cz.radvansky.modbusstudio`.

```
MainActivity -> StudioScreen -> StudioViewModel -> StudioRepository (JSON, CSV)
                                               -> MailExporter (share sheet, SMTP)

Not connected yet:
ExtendedMacroRunner -> ModbusCodec, ValueConverter   (frames, values)
                    -> UsbRs485Client                (serial port)
                    -> StudioRepository              (log)
```

- `protocol` has no Android dependencies and is covered by JVM unit tests.
- `UsbRs485Client.transceive` sends one request and collects the response until the
  line is silent (4, 10 or 35 ms depending on the baud rate) or 600 ms pass.
- `StudioRepository` stores `devices.json`, `macros.json` and `smtp.json` in the
  app's private storage. Fields are mapped by hand in the load and save functions.
- A macro with `deviceId == null` is global.

## Known limitations

- Nothing creates `UsbRs485Client` or `ExtendedMacroRunner`, and the app does not
  request USB permission.
- FC 02, 05 and 0F have frame builders but no macro command.
- `READ_COIL` and `WRITE_REG_VAL` do not reject a bad CRC or a Modbus exception.
  Responses are not checked against the slave ID and function of the request.
- An expression fails if the value is printed with a negative exponent, such as
  `1.0E-5`.
- `FLOAT64` ignores the word order.
- The SMTP password is stored unencrypted and `allowBackup` is enabled.
