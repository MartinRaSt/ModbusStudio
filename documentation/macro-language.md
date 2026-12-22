# Macro language

A macro is a text script with one command per line. Empty lines and lines starting
with `#` are skipped. Command names are not case sensitive. All numbers are decimal,
and addresses are sent exactly as written, starting from 0 (no 40001 style offset).

The interpreter is `ExtendedMacroRunner`. It is not connected to the UI yet.

## Commands

| Command | Function | Meaning |
|---|---|---|
| `DELAY ms` | | Wait for the given time |
| `READ_COIL id address count` | FC 01 | Read coils and print the raw response |
| `READ_HR id address count [type] [CALC expression]` | FC 03 | Read holding registers |
| `READ_IR id address count [type] [CALC expression]` | FC 04 | Read input registers |
| `WRITE_REG_VAL id address type value` | FC 06 or 10 | Write a value; FC 06 for one register, FC 10 for more |

If a line fails, the error is logged and the script continues with the next line.
Unknown commands are reported and skipped.

## Types

| Type | Registers | Note |
|---|---|---|
| `UINT16`, `INT16` | 1 | `UINT16` is the default for reading |
| `UINT32`, `INT32`, `FLOAT32` | 2 | Use the word order of the device |
| `FLOAT64` | 4 | Always big endian, the word order is ignored |
| `ASCII` | any | When writing, the value cannot contain spaces |
| `HEX` | any | Reading only |

A numeric read returns one value, even if more registers were requested. An unknown
type is treated as `UINT16` without an error.

Word orders for 32-bit values: `ABCD` (big endian), `CDAB` (swapped words),
`BADC` (swapped bytes), `DCBA` (little endian).

## Expressions and variables

`CALC` applies an expression to the value read, which is available as `x`. It
supports `+ - * /`, parentheses and decimal numbers.

The last numeric result is stored in the variable `last` and can be written with
`$last`. A variable that was never set has the value 0.

## Example

```
# Signed temperature in hundredths of a degree
READ_HR 5 100 1 INT16 CALC x / 100
DELAY 200
WRITE_REG_VAL 5 300 FLOAT32 $last
```
