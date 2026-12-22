# User guide

This guide describes the current version. Communication with a device is not
available from the UI yet; see [project state](../projectstate.md).

## Hardware connection

1. Connect the converter to the tablet's USB port, using an OTG adapter if needed.
2. Connect the A and B lines of the converter to the A and B lines of the bus.
   Labelling differs between manufacturers; if there is no response, try swapping them.
3. The baud rate, parity and stop bits of the profile must match the device.

## Devices & Macros

- **Add device**: enter a name, slave ID and baud rate. New profiles use no parity,
  1 stop bit and word order ABCD; the UI cannot change these values yet.
- Tap a device to select it. The selection determines which macros are listed.
- **Save macro**: enter a name and a script. *Device only* ties the macro to the
  selected device, *Global* makes it visible for all devices.

The first start creates two example devices and three example macros. One example,
"Write double 12.345", contains a write command. Check its slave ID and address
before using it with real equipment.

## Terminal

**Queue** writes the command to the log and to the list on the screen. It does not
send anything. **New CSV** starts a new log file.

## Logs & Mail

- **Share client** opens the Android share sheet with the file attached.
- **Direct SMTP** sends the file through the configured mail server. The connection
  uses STARTTLS on port 587 by default.

The SMTP password is stored unencrypted in the app's private storage and may be
included in Android backups. Use an app-specific password.

## Log format

Logs are stored in the app's external files directory under `logs/`, as
`modbus_yyyyMMdd_HHmmss.csv`. The separator is a semicolon.

| Column | Meaning |
|---|---|
| `timestamp` | Local time, `yyyy-MM-dd HH:mm:ss.SSS` |
| `direction` | `TX`, `RX` or `ERR` |
| `mode` | Command or function, for example `FC01` or `READ_HR/INT16` |
| `payload` | Frame in hexadecimal, or the text of the command or error |
| `detail` | Address, decoded value and other details |
