// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/StudioJson.kt
package cz.radvansky.modbusstudio.storage

import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.model.MacroDefinition
import cz.radvansky.modbusstudio.model.WordOrder
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

fun devicesToJson(items: List<DeviceProfile>) = JSONArray().apply {
    items.forEach { d ->
        put(JSONObject().apply {
            put("id", d.id); put("slaveId", d.slaveId); put("name", d.name)
            put("baudRate", d.baudRate); put("parity", d.parity); put("stopBits", d.stopBits)
            put("wordOrder", d.wordOrder.name); put("note", d.note)
            put("timeoutMs", d.timeoutMs); put("retries", d.retries); put("ignoreEcho", d.ignoreEcho)
        })
    }
}

/** [strict] refuses missing and damaged fields; otherwise they get defaults, so files of older versions stay readable. */
fun devicesFromJson(arr: JSONArray, strict: Boolean = false): List<DeviceProfile> = List(arr.length()) { i ->
    val o = arr.getJSONObject(i)
    DeviceProfile(
        id = o.text("id", null, strict),
        slaveId = o.int("slaveId", 1, strict),
        name = o.text("name", null, strict),
        baudRate = o.int("baudRate", 9600, strict),
        parity = o.int("parity", 0, strict),
        stopBits = o.int("stopBits", 1, strict),
        wordOrder = WordOrder.valueOf(o.text("wordOrder", "ABCD", strict)),
        note = o.text("note", "", strict),
        timeoutMs = o.int("timeoutMs", 1000, strict),
        retries = o.int("retries", 1, strict),
        ignoreEcho = if (strict) o.getBoolean("ignoreEcho") else o.optBoolean("ignoreEcho", false)
    )
}

fun macrosToJson(items: List<MacroDefinition>) = JSONArray().apply {
    items.forEach { m ->
        put(JSONObject().apply {
            put("id", m.id); put("name", m.name)
            put("deviceId", m.deviceId ?: JSONObject.NULL)
            put("script", m.script); put("repeat", m.repeat); put("intervalMs", m.intervalMs)
        })
    }
}

fun macrosFromJson(arr: JSONArray, strict: Boolean = false): List<MacroDefinition> = List(arr.length()) { i ->
    val o = arr.getJSONObject(i)
    if (strict && !o.has("deviceId")) throw JSONException("deviceId")
    MacroDefinition(
        id = o.text("id", null, strict),
        name = o.text("name", null, strict),
        deviceId = if (o.isNull("deviceId")) null else o.text("deviceId", null, strict),
        script = o.text("script", null, strict),
        repeat = o.int("repeat", 1, strict),
        intervalMs = if (strict) o.int("intervalMs", 1000, true).toLong() else o.optLong("intervalMs", 1000)
    )
}

private fun JSONObject.text(name: String, default: String?, strict: Boolean): String = when {
    strict -> get(name) as? String ?: throw JSONException(name)
    default == null -> getString(name)
    else -> optString(name, default)
}

private fun JSONObject.int(name: String, default: Int, strict: Boolean): Int {
    if (!strict) return optInt(name, default)
    // getInt() would silently cut off decimals and high digits
    val number = getDouble(name)
    return number.toInt().also { if (it.toDouble() != number) throw JSONException(name) }
}
