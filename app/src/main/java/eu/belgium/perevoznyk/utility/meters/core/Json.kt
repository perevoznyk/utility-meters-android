package eu.belgium.perevoznyk.utility.meters.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Full backup: settings and all readings. */
object Backup {
    fun write(readings: List<Reading>, s: Settings): String {
        val arr = JSONArray()
        for (r in readings.sortedBy { it.date }) {
            val o = JSONObject().put("date", r.date.toString())
            r.values.forEach { (m, v) -> o.put(m.key, v) }
            if (r.replaced.isNotEmpty()) {
                val rep = JSONObject()
                r.replaced.forEach { (m, x) ->
                    rep.put(m.key, JSONObject().put("initial", x.initial).apply { x.oldFinal?.let { put("oldFinal", it) } })
                }
                o.put("replaced", rep)
            }
            arr.put(o)
        }
        val set = JSONObject()
            .put("reminderOn", s.reminderOn).put("reminderDay", s.reminderDay)
            .put("reminderHour", s.reminderHour).put("reminderMinute", s.reminderMinute)
            .put("warnPercent", s.warnPercent).put("startElectricity", s.startElectricity).put("startGas", s.startGas)
            .put("startWater", s.startWater).put("gasKwhPerM3", s.gasKwhPerM3)
            .put("usageFirst", s.usageFirst)
        return JSONObject().put("app", "utility-meters").put("version", 1)
            .put("settings", set).put("readings", arr).toString(1)
    }

    fun read(text: String): Pair<List<Reading>, Settings> {
        val root = JSONObject(text.removePrefix("\uFEFF"))
        require(root.optString("app") == "utility-meters") { "Not a Utility Meters backup" }
        val arr = root.getJSONArray("readings")
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val values = Meter.entries.filter { o.has(it.key) }.associateWith { o.getDouble(it.key) }
            val rep = o.optJSONObject("replaced")
            val replaced = Meter.entries.filter { rep?.has(it.key) == true }.associateWith {
                val x = rep!!.getJSONObject(it.key)
                Replacement(x.optDouble("initial", 0.0), if (x.has("oldFinal")) x.getDouble("oldFinal") else null)
            }
            Reading(LocalDate.parse(o.getString("date")), values, replaced)
        }
        val s = root.optJSONObject("settings") ?: JSONObject()
        val d = Settings()
        return list to Settings(
            s.optBoolean("reminderOn", d.reminderOn),
            s.optInt("reminderDay", d.reminderDay).coerceIn(1, 31),
            s.optInt("reminderHour", d.reminderHour).coerceIn(0, 23),
            s.optInt("reminderMinute", d.reminderMinute).coerceIn(0, 59),
            s.optInt("warnPercent", d.warnPercent).coerceIn(5, 500),
            s.optInt("startElectricity", d.startElectricity).coerceIn(1, 12),
            s.optInt("startGas", d.startGas).coerceIn(1, 12),
            s.optInt("startWater", d.startWater).coerceIn(1, 12),
            s.optDouble("gasKwhPerM3", d.gasKwhPerM3).coerceIn(8.0, 14.0),
            s.optBoolean("usageFirst", d.usageFirst),
        )
    }
}
