// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/model/Models.kt
package cz.radvansky.modbusstudio.model

enum class WordOrder { ABCD, CDAB, BADC, DCBA }
enum class ValueType { HEX, ASCII, UINT16, INT16, UINT32, INT32, FLOAT32, FLOAT64 }

data class DeviceProfile(
    val id: String,
    val slaveId: Int,
    val name: String,
    val baudRate: Int = 9600,
    val parity: Int = 0,
    val stopBits: Int = 1,
    val wordOrder: WordOrder = WordOrder.ABCD,
    val note: String = ""
)

data class MacroDefinition(
    val id: String,
    val name: String,
    val deviceId: String? = null,
    val script: String,
    val verified: Boolean = false
)

data class SmtpConfig(
    val host: String = "",
    val port: Int = 587,
    val username: String = "",
    val password: String = "",
    val fromAddress: String = "",
    val toAddress: String = "",
    val useStartTls: Boolean = true
)

data class LogEntry(
    val timestamp: String,
    val direction: String,
    val mode: String,
    val payload: String,
    val detail: String
)