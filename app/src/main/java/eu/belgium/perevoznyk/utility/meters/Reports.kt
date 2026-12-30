package eu.belgium.perevoznyk.utility.meters

import eu.belgium.perevoznyk.utility.meters.core.*
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

private const val RED = 0xFFD32F2F.toInt()
private const val GREEN = 0xFF2E7D32.toInt()
private const val GREY = 0xFF78909C.toInt()
private const val PURPLE = 0xFFAB47BC.toInt()   // difference too big

fun Meter.argb(): Int = when (this) {
    Meter.DAY -> 0xFFE68A00.toInt()
    Meter.NIGHT -> 0xFF4F5BD5.toInt()
    Meter.SOLAR -> 0xFF9A7D0A.toInt()
    Meter.INJECTION -> 0xFF00897B.toInt()
    Meter.GAS -> 0xFFE64A19.toInt()
    Meter.WATER -> 0xFF0277BD.toInt()
}

fun diffColor(m: Meter, value: Double, reference: Double, percent: Int): Int = when {
    abs(value - reference) < 0.05 -> GREY
    isBig(value, reference, percent, !m.generation) -> PURPLE
    (value > reference) != m.generation -> RED
    else -> GREEN
}

private fun diffCell(m: Meter, value: Double, reference: Double?, percent: Int): Cell {
    if (reference == null || abs(reference) < 0.05) return Cell("–", GREY)
    val d = value - reference
    val arrow = if (abs(d) < 0.05) "=" else if (d > 0) "▲ +" else "▼ −"
    val pct = if (reference != 0.0 && abs(d) >= 0.05) " (${(abs(d) / abs(reference) * 100).roundToInt()}%)" else ""
    return Cell(arrow + (if (abs(d) < 0.05) "" else fmt(abs(d))) + pct, diffColor(m, value, reference, percent))
}

val monthFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")
val shortMonth: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy")
val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy")

fun listReport(readings: List<Reading>) = Report(
    "meter-readings.pdf", "Meter readings",
    listOf(
        Section(
            null, "All readings", 0xFF00677D.toInt(),
            listOf("Date", "Day", "Night", "Solar", "Inject.", "Gas", "Water"),
            readings.sortedByDescending { it.date }.map { r ->
                listOf(Cell(r.date.toString())) + Meter.entries.map { m ->
                    Cell(fmt(r.values[m]) + if (m in r.replaced) " *" else "")
                }
            },
            "* new meter installed",
        ),
    ),
)

/** Same table as the readings report, but with the usage since the previous reading. */
fun usageReport(readings: List<Reading>): Report {
    val sorted = readings.sortedBy { it.date }
    val usage = Meter.entries.associateWith { m ->
        var prev: Double? = null
        sorted.map { r ->
            r.values[m]?.let { v -> delta(prev, v, r.replaced[m]).also { prev = v } }
        }
    }
    val rows = sorted.mapIndexed { i, r ->
        listOf(Cell(r.date.toString())) + Meter.entries.map { m ->
            Cell(fmt(usage.getValue(m)[i]) + if (m in r.replaced) " *" else "")
        }
    }.asReversed()
    return Report(
        "meter-usage.pdf", "Usage between readings",
        listOf(
            Section(
                null, "Usage since the previous reading", 0xFF00677D.toInt(),
                listOf("Date", "Day", "Night", "Solar", "Inject.", "Gas", "Water"), rows, "* new meter installed",
            ),
        ),
    )
}

/** Every bill period of every meter, newest first. */
fun allYearsReport(readings: List<Reading>, s: Settings): Report {
    fun years(m: Meter) = monthlyUsage(readings, m).keys.map { yearOf(it, s.startMonth(m)) }.distinct().sortedDescending()
    fun label(year: Int, start: Int) = if (start == 1) "$year" else "$year/%02d".format((year + 1) % 100)
    val sections = Meter.entries.mapNotNull { m ->
        val start = s.startMonth(m)
        val rows = years(m).mapNotNull { year ->
            val y = yearStats(readings, m, year, start) ?: return@mapNotNull null
            listOfNotNull(
                Cell(label(year, start) + if (y.partial) " *" else ""),
                Cell(fmt(y.total), bold = true),
                diffCell(m, y.total, y.previousTotal, s.warnPercent),
                Cell(fmt(y.monthly.min)), Cell(fmt(y.monthly.avg)), Cell(fmt(y.monthly.max)),
                Cell(fmt(y.end)),
                if (m == Meter.GAS) Cell(fmt(Math.rint(y.total * s.gasKwhPerM3))) else null,
            )
        }
        if (rows.isEmpty()) return@mapNotNull null
        Section(
            m, "${m.title} (${m.unit}), periods from ${java.time.Month.of(start).name.lowercase().replaceFirstChar { it.uppercase() }}",
            m.argb(),
            listOfNotNull("Period", "Total", "Change", "Min/month", "Average", "Max/month", "End", if (m == Meter.GAS) "kWh" else null),
            rows, "* incomplete period, compared with the same months",
        )
    }
    return Report("all-periods.pdf", "Yearly totals, all years", sections)
}

fun statsReport(readings: List<Reading>, month: YearMonth, s: Settings): Report {
    val sections = Meter.entries.mapNotNull { m ->
        val st = monthStats(monthlyUsage(readings, m), month) ?: return@mapNotNull null
        val cur = st.current.value
        fun row(label: String, ref: Double?) =
            if (ref != null && abs(ref) < 0.05) null
            else listOf(Cell(label), Cell(fmt(ref)), diffCell(m, cur, ref, s.warnPercent))
        val start = s.startMonth(m)
        val from = month.minusMonths(Math.floorMod(month.monthValue - start, 12).toLong())
        val soFar = monthlyUsage(readings, m).subMap(from, true, month, true).values
        val before = soFar.mapNotNull { monthlyUsage(readings, m)[it.month.minusYears(1)]?.value }
        val total = soFar.sumOf { it.value }
        val periodRow = listOf(
            Cell("Bill period from ${from.format(shortMonth)}"), Cell(fmt(total)),
            diffCell(m, total, before.takeIf { it.size == soFar.size }?.sum(), s.warnPercent),
        )
        val monthName = month.format(DateTimeFormatter.ofPattern("MMM"))
        val usual = st.sameMonth?.avg
        val warning = listOfNotNull(
            if (isBig(cur, usual, s.warnPercent, (!m.generation))) "the usual $monthName (${fmt(usual)})" else null,
            if (isBig(cur, st.lastYear, s.warnPercent, !m.generation)) "last year (${fmt(st.lastYear)})" else null,
        ).takeIf { it.isNotEmpty() }?.joinToString(" and ", "⚠ Unusual: differs strongly from ")
        Section(
            m, "${m.title}: ${fmt(cur)} ${m.unit}" + if (st.current.estimated) " (estimated)" else "",
            m.argb(), listOf("Compared with", "Value", "This month"),
            listOfNotNull(
                row("Previous month", st.previous),
                row("$monthName last year", st.lastYear),
                row("$monthName: min", st.sameMonth?.min),
                row("$monthName: average", usual),
                row("$monthName: max", st.sameMonth?.max),
                listOf(Cell("All records", bold = true), Cell(""), Cell("")),
                row("Min", st.all.min),
                row("Average", st.all.avg),
                row("Max", st.all.max),
                periodRow,
            ),
            warning,
        )
    }
    return Report("statistics-$month.pdf", "Statistics ${month.format(monthFormat)}", sections)
}

fun yearReport(readings: List<Reading>, year: Int, s: Settings): Report {
    val sections = Meter.entries.mapNotNull { m ->
        val start = s.startMonth(m)
        val begin = YearMonth.of(year, start)
        val period = "${begin.format(shortMonth)} → ${begin.plusYears(1).format(shortMonth)}"
        val y = yearStats(readings, m, year, start) ?: return@mapNotNull null
        val p = if (y.partial) null else yearStats(readings, m, year - 1, start)?.takeIf { !it.partial }
        fun row(label: String, v: Double, ref: Double?) =
            listOf(Cell(label), Cell(fmt(v)), diffCell(m, v, ref, s.warnPercent))
        fun plain(label: String, v: Double?) = listOf(Cell(label), Cell(fmt(v)), Cell(""))
        Section(
            m, "${m.title} (${m.unit}) · $period" + if (y.partial) " · ${y.months} months" else "",
            m.argb(), listOf("", "Value", "vs previous year"),
            listOf(
                plain("Start reading", y.start),
                plain("End reading", y.end),
                row("Total recorded", y.total, y.previousTotal),
                plain(if (y.partial) "Previous year, same months" else "Previous year", y.previousTotal),
                *(if (m == Meter.GAS) arrayOf(plain("Total in kWh (approx.)", y.total * s.gasKwhPerM3)) else emptyArray()),
                row("Month min", y.monthly.min, p?.monthly?.min),
                row("Month average", y.monthly.avg, p?.monthly?.avg),
                row("Month max", y.monthly.max, p?.monthly?.max),
            ),
            if (y.replaced) "Meter was replaced during this year" else null,
        )
    }
    // The electricity bill shows day + night together.
    val day = yearStats(readings, Meter.DAY, year, s.startElectricity)
    val night = yearStats(readings, Meter.NIGHT, year, s.startElectricity)
    val offtake = if (day == null || night == null) null else {
        val total = day.total + night.total
        val before = day.previousTotal?.let { d -> night.previousTotal?.let { d + it } }
        Section(
            Meter.DAY, "Electricity offtake, day + night (kWh)", Meter.DAY.argb(), listOf("", "Value", "vs previous year"),
            listOf(listOf(Cell("Total"), Cell(fmt(total)), diffCell(Meter.DAY, total, before, s.warnPercent))),
        )
    }
    return Report("periods-$year.pdf", "Bill periods starting $year", listOfNotNull(offtake) + sections)
}
