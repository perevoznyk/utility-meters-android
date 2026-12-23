package eu.belgium.perevoznyk.utility.meters.core

import java.time.LocalDate

/** date;day;night;solar;injection;gas;water;replaced   (replaced: meter:initial[:oldFinal]|...) */
object Csv {
    fun write(readings: List<Reading>): String = buildString {
        append("date;").append(Meter.entries.joinToString(";") { it.key }).append(";replaced\r\n")
        for (r in readings.sortedBy { it.date }) {
            append(r.date)
            Meter.entries.forEach { m -> append(';'); r.values[m]?.let { append(num(it)) } }
            append(';')
            append(r.replaced.entries.joinToString("|") { (m, x) ->
                "${m.key}:${num(x.initial)}" + (x.oldFinal?.let { ":${num(it)}" } ?: "")
            })
            append("\r\n")
        }
    }

    private fun num(v: Double) = if (v == Math.rint(v)) v.toLong().toString() else v.toString()

    /** Throws IllegalArgumentException with the line number on bad input. */
    fun read(text: String): List<Reading> {
        val lines = text.removePrefix("\uFEFF").lines().filter { it.isNotBlank() }
        require(lines.isNotEmpty()) { "The file is empty" }
        val sep = listOf(';', '\t', ',').first { it in lines[0] }
        val head = lines[0].split(sep).map { it.trim().lowercase() }
        require("date" in head) { "No 'date' column" }
        return lines.drop(1).mapIndexed { i, line ->
            try {
                val c = line.split(sep).map { it.trim() }
                fun cell(name: String) = head.indexOf(name).let { c.getOrNull(it) }.orEmpty()
                val values = Meter.entries.mapNotNull { m ->
                    cell(m.key).takeIf { it.isNotEmpty() }?.let { m to it.replace(',', '.').toDouble() }
                }.toMap()
                val replaced = cell("replaced").split('|').filter { it.isNotBlank() }.associate {
                    val p = it.split(':')
                    Meter.of(p[0])!! to Replacement(p[1].toDouble(), p.getOrNull(2)?.toDouble())
                }
                Reading(LocalDate.parse(cell("date")), values, replaced)
            } catch (e: Exception) {
                throw IllegalArgumentException("Line ${i + 2} cannot be read")
            }
        }
    }
}
