# User guide

## Connecting

1. Connect lines A and B of the converter to the bus. Labelling differs between
   manufacturers; if nothing answers, try swapping them.
2. Plug the converter into the tablet, with an OTG adapter if needed.
3. On **Devices** select or add the device. Address, speed, parity and stop bits must match it.
4. Press **Connect** and allow access to the converter.

**Try without a device** connects a simulated device. The top bar then shows SIMULATION.

## Communication

**Fill in a form**: choose what to do, the start address and how many registers, bytes or
values. Modbus transfers whole registers of 2 bytes, so 5 bytes are read as 3 registers and
the first 5 bytes are used. Turn on "The address is from documentation" for the 40001 notation.

**Type bytes (HEX)**: type or paste the command. A missing CRC is added, a correct one is
kept, a wrong one is reported. "Send exactly as typed" turns this off, and the answer is then
shown without checking.

The bytes to be sent are always shown above **Send**. Writing asks for confirmation. A read
without an answer is repeated as set in the device; a write is never repeated.

## Log

Each line shows the time, SENT, RECEIVED or ERROR, the bytes and their meaning. The screen
keeps the last 2000 records. "Record the communication to a file" turns the CSV file on and off.
Files are shared or e-mailed from **Settings**.

| Column | Meaning |
|---|---|
| `timestamp` | Local time, `yyyy-MM-dd HH:mm:ss.SSS` |
| `direction` | `TX`, `RX` or `ERR` |
| `mode` | Function, for example `FC03`; `SIM` marks the simulation |
| `payload` | Bytes in HEX |
| `detail` | Error, slave, address, count, values |

## Macros

A macro is a list of commands, see [macro language](macro-language.md). Press **Run**; STOP at
the top ends it.

The SMTP password is stored unencrypted in the app's private storage, excluded from Android
backups. Use an app password.
