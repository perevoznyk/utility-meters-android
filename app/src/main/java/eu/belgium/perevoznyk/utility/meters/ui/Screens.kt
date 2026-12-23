package eu.belgium.perevoznyk.utility.meters.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyListState
import eu.belgium.perevoznyk.utility.meters.*
import eu.belgium.perevoznyk.utility.meters.core.*
import eu.belgium.perevoznyk.utility.meters.R

val Meter.icon: Int
    get() = when (this) {
        Meter.DAY -> R.drawable.ic_day
        Meter.NIGHT -> R.drawable.ic_night
        Meter.SOLAR -> R.drawable.ic_solar
        Meter.INJECTION -> R.drawable.ic_injection
        Meter.GAS -> R.drawable.ic_gas
        Meter.WATER -> R.drawable.ic_water
    }

@Composable
fun MetersTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Color(0xFF5DD5F5), primaryContainer = Color(0xFF004E5F), secondaryContainer = Color(0xFF354A60),
    ) else lightColorScheme(
        primary = Color(0xFF00677D), primaryContainer = Color(0xFFB3EBFF), secondaryContainer = Color(0xFFD3E4FF),
        background = Color(0xFFF5FAFC), surface = Color(0xFFF5FAFC),
    )
    MaterialTheme(
        colorScheme = colors,
        shapes = Shapes(medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(28.dp)),
        content = content,
    )
}

@Composable
fun ListScreen(readings: List<Reading>, settings: Settings, listState: LazyListState, onOpen: (Reading) -> Unit) {
    if (readings.isEmpty()) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Text("No readings yet.\nAdd one, or restore a backup on the Data tab.", textAlign = TextAlign.Center)
        }
        return
    }
    // For every reading and meter: the change, and the change one reading earlier (for the colour).
    val changes = remember(readings) {
        val out = HashMap<Pair<java.time.LocalDate, Meter>, Pair<Double, Double?>>()
        Meter.entries.forEach { m ->
            var prev: Double? = null
            var last: Double? = null
            readings.sortedBy { it.date }.forEach { r ->
                val v = r.values[m] ?: return@forEach
                val d = delta(prev, v, r.replaced[m])
                if (d != null) out[r.date to m] = d to last
                prev = v
                last = d
            }
        }
        out
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(readings.asReversed(), key = { it.date.toEpochDay() }) { r ->
            ElevatedCard(Modifier.fillMaxWidth().clickable { onOpen(r) }) {
                Column(Modifier.padding(12.dp)) {
                    Text(r.date.format(dateFormat), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Meter.entries.filter { it in r.values }.chunked(2).forEach { pair ->
                        Row(Modifier.padding(top = 6.dp)) {
                            pair.forEach { m ->
                                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(painterResource(m.icon), m.title, Modifier.size(22.dp), tint = Color(m.argb()))
                                    Spacer(Modifier.width(6.dp))

                                    changes[r.date to m]?.let { (d, before) ->
                                        Text(
                                            "  " + fmt(d),
                                            color = Color(diffColor(m, d, before ?: d, settings.warnPercent)),
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                    }
                                    Spacer(Modifier.weight(1f))
                                    Text(fmt(r.values[m]).padEnd(10), Modifier.widthIn(min = 56.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
                                    if (m in r.replaced) Icon(painterResource(R.drawable.ic_swap), "New meter", Modifier.size(16.dp))
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** Month or year selector above the same sections that go into the PDF. */
@Composable
fun Pager(label: String?, index: Int, count: Int, onPick: (Int) -> Unit, report: Report?) {
    if (label == null || report == null) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Text("At least two readings are needed.") }
        return
    }
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton({ onPick(index - 1) }, enabled = index > 0) { Icon(painterResource(R.drawable.ic_left), "Earlier") }
            Text(label, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
            FilledTonalIconButton({ onPick(index + 1) }, enabled = index < count - 1) { Icon(painterResource(R.drawable.ic_right), "Later") }
        }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(report.sections) { SectionCard(it) }
        }
    }
}

@Composable
private fun SectionCard(s: Section) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().background(Color(s.color)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            s.meter?.let { Icon(painterResource(it.icon), null, tint = Color.White) }
            Spacer(Modifier.width(8.dp))
            Text(s.title, color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            (listOf(s.header.map { Cell(it) }) + s.rows).forEachIndexed { row, cells ->
                Row {
                    cells.forEachIndexed { i, c ->
                        Text(
                            c.text,
                            Modifier.weight(if (i == 0) 1.5f else if (i == 1) 0.8f else 1.3f),
                            color = if (c.color == 0) MaterialTheme.colorScheme.onSurface else Color(c.color),
                            fontWeight = if (c.bold) FontWeight.Bold else null,
                            textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
                            style = if (row == 0) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            s.note?.let {
                Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(12.dp)) {
                    Text(it, Modifier.fillMaxWidth().padding(10.dp), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
