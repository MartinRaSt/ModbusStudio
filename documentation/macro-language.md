# Macro language

A macro is a text with one command per line. Empty lines and lines starting with `#` are
skipped. Upper and lower case do not matter. The form in the app writes these lines for you.

The whole script is checked before the run, so a mistake stops the macro before anything is
sent. `id` is a slave ID from 0 to 255, or `@` for the address of the selected device.
ID 0 means all devices: only writes are allowed and `OK` then means sent, not confirmed. At ID 254 an answer from any
address is accepted.
Addresses are sent as written, from 0, decimal or hexadecimal (`0x0FA0`). A register numbered from 1,
as with Base Addr 1 in QModMaster, is written here one lower; the form converts it for you.

## Commands

| Command | Function | Meaning |
|---|---|---|
| `READ_COIL id address count` | 01 | Read coils |
| `READ_DI id address count` | 02 | Read discrete inputs |
| `READ_HR id address registers [type] [BYTES n] [CALC expression]` | 03 | Read holding registers |
| `READ_IR id address registers [type] [BYTES n] [CALC expression]` | 04 | Read input registers |
| `WRITE_COIL id address ON\|OFF` | 05 | Write one coil |
| `WRITE_COILS id address 1 0 1` | 15 | Write several coils |
| `WRITE_REG_VAL id address type value` | 06 or 16 | Write a value; 06 for one 16-bit number, otherwise 16 |
| `WRITE_REGS id address type value ...` | 16 | Write one or more values, always with function 16 |
| `SEND_HEX bytes` | any | Send the bytes and add the CRC, for example `SEND_HEX 01 06 00 0A 00 05`. The first byte is the device address |
| `SEND_EXACT bytes` | any | Send exactly these bytes, no CRC, the answer is not checked |
| `DELAY ms` | | Wait, at most 86400000 ms |

`BYTES n` uses only the first n bytes of the answer. `READ_HR @ 100 3 HEX BYTES 5` reads 3
registers (6 bytes) and shows 5 bytes.

## Types

| Type | Registers per value |
|---|---|
| `UINT16` (default), `INT16` | 1 |
| `UINT32`, `INT32`, `FLOAT32` | 2 |
| `FLOAT64` | 4 |
| `ASCII`, `HEX` | text, not shown in the chart |

A read of more registers returns all whole values, each as its own line in the chart. Values
longer than one register use the word order of the device: `ABCD` (big endian), `CDAB`
(little endian byte swap, registers reversed), `BADC` (big endian byte swap), `DCBA` (little endian).

## Calculation and the last value

`CALC` calculates with the value read, `x`, using `+ - * /`, parentheses and decimal numbers.

`$last` in a write is the last number read in the same cycle, after the calculation. When that
read failed, nothing is written and the line reports an error.

## Repetition

The number of repetitions (or until STOP) and the interval are set in the macro, not in the
script. The interval is measured from start to start. When a cycle takes longer, the next one
starts immediately; cycles never overlap. A failed command does not end the run, a lost
connection does.

## Example

```
# Signed temperature in hundredths of a degree, copied to register 300
READ_HR @ 100 1 INT16 CALC x / 100
DELAY 200
WRITE_REG_VAL @ 300 FLOAT32 $last
```
