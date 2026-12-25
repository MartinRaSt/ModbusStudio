// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/StudioJson.kt
package cz.radvansky.modbusstudio.storage

import cz.radvansky.modbusstudio.model.Attachment
import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.model.MacroDefinition
import cz.radvansky.modbusstudio.model.SmtpConfig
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
            put("attachments", JSONArray().apply { d.attachments.forEach { put(JSONObject().put("file", it.file).put("note", it.note)) } })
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
        ignoreEcho = if (strict) o.getBoolean("ignoreEcho") else o.optBoolean("ignoreEcho", false),
        attachments = attachments(o)
    )
}

/** Version 1.5 had one photo and one PDF, older ones nothing. */
private fun attachments(o: JSONObject): List<Attachment> {
    if (!o.has("attachments")) return listOf(Attachment(o.optString("photo", "")), Attachment(o.optString("pdf", ""), o.optString("pdfName", ""))).filter { it.file.isNotEmpty() }
    val items = o.getJSONArray("attachments")
    return List(items.length()) { i -> items.getJSONObject(i).let { Attachment(it.getString("file"), it.getString("note")) } }
}

fun logsToJson(items: List<LogInfo>) = JSONArray().apply {
    items.forEach { put(JSONObject().put("file", it.file).put("deviceId", it.deviceId ?: JSONObject.NULL).put("deviceName", it.deviceName).put("started", it.started)) }
}

fun logsFromJson(arr: JSONArray): List<LogInfo> = List(arr.length()) { i ->
    arr.getJSONObject(i).let { LogInfo(it.getString("file"), if (it.isNull("deviceId")) null else it.getString("deviceId"), it.getString("deviceName"), it.getLong("started")) }
}

/** Without the folder for exports, which is a permission valid only in this tablet. */
fun settingsToJson(s: AppSettings) = JSONObject().apply {
    put("textSize", s.textSize.name); put("theme", s.theme.name); put("recordToFile", s.recordToFile)
    put("network", s.network); put("networkHost", s.networkHost); put("networkPort", s.networkPort)
}

fun settingsFromJson(o: JSONObject) = AppSettings(
    textSize = TextSize.valueOf(o.getString("textSize")), theme = ThemeMode.valueOf(o.getString("theme")), recordToFile = o.getBoolean("recordToFile"),
    network = o.getBoolean("network"), networkHost = o.getString("networkHost"),
    networkPort = o.getInt("networkPort").also { require(it in 0..65535) }
)

/** Without the password. */
fun smtpToJson(cfg: SmtpConfig) = JSONObject().apply {
    put("host", cfg.host); put("port", cfg.port); put("username", cfg.username); put("fromAddress", cfg.fromAddress)
    put("toAddress", cfg.toAddress); put("useStartTls", cfg.useStartTls); put("direct", cfg.direct)
}

fun smtpFromJson(o: JSONObject, password: String = "") = SmtpConfig(
    host = o.optString("host", ""), port = o.optInt("port", 587), username = o.optString("username", ""), password = password,
    fromAddress = o.optString("fromAddress", ""), toAddress = o.optString("toAddress", ""), useStartTls = o.optBoolean("useStartTls", true),
    // Before version 1.9 a filled in server was the only way
    direct = o.optBoolean("direct", o.optString("host", "").isNotBlank())
)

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
