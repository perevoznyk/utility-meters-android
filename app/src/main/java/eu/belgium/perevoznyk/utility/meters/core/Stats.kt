package eu.belgium.perevoznyk.utility.meters.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.roundToInt

data class Usage(val month: YearMonth, val value: Double, val estimated: Boolean)

/**
 * Consumption of one reading against the previous one; null for the first (baseline) reading.
 * Replacement: (old final - previous, if known) + (new value - new initial).
 */
fun delta(previous: Double?, value: Double, r: Replacement?): Double? = when {
    r != null -> (value - r.initial) +
        (if (r.oldFinal != null && previous != null) r.oldFinal - previous else 0.0)
    previous != null -> value - previous
    else -> null
}

/**
 * Consumption per calendar month. A reading taken in the first half of a month belongs to the
 * month before it. Gaps longer than 45 days are spread evenly and marked as estimated.
 */
fun monthlyUsage(readings: List<Reading>, meter: Meter): TreeMap<YearMonth, Usage> {
    val out = TreeMap<YearMonth, Usage>()
    var prev: Double? = null
    var prevDate: LocalDate? = null
    for (r in readings.sortedBy { it.date }) {
        val v = r.values[meter] ?: continue
        val d = delta(prev, v, r.replaced[meter])
        val from = prevDate
        prev = v
        prevDate = r.date
        if (d == null || d < 0) continue   // baseline, or an unexplained drop
        val days = if (from == null) 30L else ChronoUnit.DAYS.between(from, r.date)
        val n = if (days > 45) (days / 30.44).roundToInt() else 1
        val last = YearMonth.from(r.date.minusDays(15))
        for (i in 0 until n) {
            val m = last.minusMonths(i.toLong())
            val old = out[m]
            out[m] = Usage(m, (old?.value ?: 0.0) + d / n, n > 1 || old?.estimated == true)
        }
    }
    return out
}

data class Summary(val min: Double, val avg: Double, val max: Double)

fun summary(v: Collection<Double>): Summary? {
    val used = v.filter { abs(it) >= 0.05 }
    return if (used.isEmpty()) null else Summary(used.min(), used.average(), used.max())
}

data class MonthStats(
    val current: Usage,
    val previous: Double?,
    val lastYear: Double?,
    val all: Summary,
    val sameMonth: Summary?,      // same calendar month in OTHER years
)

fun monthStats(usage: Map<YearMonth, Usage>, month: YearMonth): MonthStats? {
    val cur = usage[month] ?: return null
    return MonthStats(
        cur,
        usage[month.minusMonths(1)]?.value,
        usage[month.minusYears(1)]?.value,
        summary(usage.values.map { it.value }) ?: Summary(0.0, 0.0, 0.0),
        summary(usage.values.filter { it.month.monthValue == month.monthValue && it.month != month }.map { it.value }),
    )
}

/** Big = beyond the threshold percentage and at least 2 units, so tiny meters do not cry wolf. */
fun isBig(current: Double, reference: Double?, percent: Int, bigOnly: Boolean = true): Boolean {
    if (reference == null) return false
    if (reference == 0.0) return false //reference is zero, do not compare
    if (bigOnly) {
        if (current < reference) return false //do not care if less than
    } else {
        if (reference < current) return false
    }
    val diff = abs(current - reference)
    return diff >= 2 && diff > abs(reference) * percent / 100.0
}

fun yearOf(m: YearMonth, startMonth: Int): Int = m.minusMonths(startMonth - 1L).year

data class YearStats(
    val start: Double?, val end: Double?, val total: Double, val months: Int,
    val monthly: Summary, val previousTotal: Double?, val partial: Boolean, val replaced: Boolean,
)

fun yearStats(readings: List<Reading>, meter: Meter, year: Int, startMonth: Int): YearStats? {
    val usage = monthlyUsage(readings, meter)
    val mine = usage.values.filter { yearOf(it.month, startMonth) == year }
    if (mine.isEmpty()) return null
    val first = mine.first().month
    val last = mine.last().month
    val partial = mine.size < 12
    // An incomplete year is compared with the same months one year earlier.
    val before = if (partial) mine.mapNotNull { usage[it.month.minusYears(1)]?.value }.takeIf { it.size == mine.size }
    else usage.values.filter { yearOf(it.month, startMonth) == year - 1 }.takeIf { it.size == 12 }?.map { it.value }

    val having = readings.filter { it.values[meter] != null }.sortedBy { it.date }
    // Readings belonging to this year's months; the reading before them is the start value.
    val inYear = having.filter { YearMonth.from(it.date.minusDays(15)).let { m -> m >= first && m <= last } }
    val startReading = having.lastOrNull { YearMonth.from(it.date.minusDays(15)) < first }
    return YearStats(
        start = (startReading ?: inYear.firstOrNull())?.values?.get(meter),
        end = inYear.lastOrNull()?.values?.get(meter),
        total = mine.sumOf { it.value },
        months = mine.size,
        monthly = summary(mine.map { it.value }) ?: Summary(0.0, 0.0, 0.0),
        previousTotal = before?.sum(),
        partial = partial,
        replaced = inYear.any { meter in it.replaced },
    )
}
