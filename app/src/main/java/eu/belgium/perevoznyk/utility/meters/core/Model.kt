package eu.belgium.perevoznyk.utility.meters.core

import java.time.LocalDate

/** generation = true means "more is good" (solar yield, injection). */
enum class Meter(val key: String, val title: String, val unit: String, val generation: Boolean = false) {
    DAY("day", "Day", "kWh"),
    NIGHT("night", "Night", "kWh"),
    SOLAR("solar", "Solar yield", "kWh", true),
    INJECTION("injection", "Injection", "kWh", true),
    GAS("gas", "Gas", "m³"),
    WATER("water", "Water", "m³");

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
}

/** A meter was swapped before this reading: the new one started at [initial]. */
data class Replacement(val initial: Double = 0.0, val oldFinal: Double? = null)

data class Reading(
    val date: LocalDate,
    val values: Map<Meter, Double>,
    val replaced: Map<Meter, Replacement> = emptyMap(),
)

data class Settings(
    val reminderOn: Boolean = true,
    val reminderDay: Int = 1,
    val reminderHour: Int = 19,
    val reminderMinute: Int = 0,
    val warnPercent: Int = 30,
    // First month of the bill period, per supplier. 3 = readings of 1 March to 1 March.
    val startElectricity: Int = 3,
    val startGas: Int = 3,
    val startWater: Int = 10,
    val gasKwhPerM3: Double = 11.42,
    // Readings list: true shows usage large and the reading small.
    val usageFirst: Boolean = false,
) {
    fun startMonth(m: Meter): Int = when (m) {
        Meter.GAS -> startGas
        Meter.WATER -> startWater
        else -> startElectricity
    }
}

fun fmt(value: Double?): String = when (val v = value?.let { Math.round(it * 10) / 10.0 }) {
    null -> "–"
    else -> if (v == Math.rint(v)) v.toLong().toString() else String.format(java.util.Locale.US, "%.1f", v)
}
