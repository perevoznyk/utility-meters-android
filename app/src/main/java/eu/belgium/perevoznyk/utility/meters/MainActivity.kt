package eu.belgium.perevoznyk.utility.meters

import android.Manifest
import android.app.TimePickerDialog
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import eu.belgium.perevoznyk.utility.meters.core.*
import eu.belgium.perevoznyk.utility.meters.ui.*
import java.io.File
import java.time.LocalDate
import java.time.Month

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = Store(applicationContext)
        val loaded = runCatching { store.load() }
        setContent {
            MetersTheme {
                val data = loaded.getOrNull()
                // Never save over a file that could not be read.
                if (data == null) Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
                    Text("The data file cannot be read: ${loaded.exceptionOrNull()?.message}")
                } else App(store, data.first, data.second)
            }
        }
    }
}

private enum class Page(val title: String, val icon: Int) {
    LIST("Readings", R.drawable.ic_list),
    STATS("Statistics", R.drawable.ic_stats),
    YEAR("Yearly", R.drawable.ic_year),
    DATA("Data", R.drawable.ic_data),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(store: Store, initial: List<Reading>, initialSettings: Settings) {
    val context = LocalContext.current
    // Reload after recreation, so that edits made since onCreate are kept.
    var readings by remember { mutableStateOf(runCatching { store.load().first }.getOrDefault(initial)) }
    var settings by remember { mutableStateOf(runCatching { store.load().second }.getOrDefault(initialSettings)) }
    var tab by rememberSaveable { mutableStateOf(Page.LIST) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }   // date, or "" for new
    var month by rememberSaveable { mutableStateOf<String?>(null) }
    var year by rememberSaveable { mutableStateOf<Int?>(null) }

    fun save(r: List<Reading> = readings, s: Settings = settings) {
        readings = r.sortedBy { it.date }
        settings = s
        store.save(readings, s)
        Reminder.schedule(context, s)
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        Reminder.schedule(context, settings)
    }

    // Declared before the edit screen returns early, so the scroll position survives it.
    val listState = rememberLazyListState()

    val edit = editing
    if (edit != null) {
        EditScreen(
            readings = readings,
            original = readings.firstOrNull { it.date.toString() == edit },
            onClose = { editing = null },
            onSave = { old, new ->
                save(readings.filter { it.date != old?.date && it.date != new.date } + new)
                if (old == null) listState.requestScrollToItem(0)   // show the new reading
                month = null
                year = null
                editing = null
            },
            onDelete = { old -> save(readings - old); editing = null },
        )
        return
    }

    val months = remember(readings) {
        Meter.entries.flatMap { monthlyUsage(readings, it).keys }.distinct().sorted()
    }
    val years = remember(readings, settings) {
        Meter.entries.flatMap { m -> monthlyUsage(readings, m).keys.map { yearOf(it, settings.startMonth(m)) } }
            .distinct().sorted()
    }
    val shownMonth = months.firstOrNull { it.toString() == month } ?: months.lastOrNull()
    val shownYear = year?.takeIf { it in years } ?: years.lastOrNull()

    fun report(): Report? = when (tab) {
        Page.LIST -> listReport(readings)
        Page.STATS -> shownMonth?.let { statsReport(readings, it, settings) }
        Page.YEAR -> shownYear?.let { yearReport(readings, it, settings) }
        Page.DATA -> null
    }

    // What the print and PDF buttons offer on each tab.
    fun choices(): List<Pair<String, () -> Report?>> = when (tab) {
        Page.LIST -> listOf("Readings" to { report() }, "Usage" to { usageReport(readings) })
        Page.YEAR -> listOf("This period" to { report() }, "All years" to { allYearsReport(readings, settings) })
        else -> listOf(tab.title to { report() })
    }

    // The export is staged in the cache, so it survives the activity being recreated under the file picker.
    val staged = File(context.cacheDir, "export.tmp")
    fun toast(t: String) = Toast.makeText(context, t, Toast.LENGTH_LONG).show()
    fun writeTo(uri: Uri?) {
        if (uri == null) return
        runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(staged.readBytes()) } }
            .onSuccess { toast("Saved") }.onFailure { toast("Could not save: ${it.message}") }
    }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { writeTo(it) }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { writeTo(it) }
    val saveJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { writeTo(it) }

    fun readText(uri: Uri) = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
    val openCsv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val new = Csv.read(readText(uri))
            val dates = new.map { it.date }.toSet()
            save(readings.filter { it.date !in dates } + new)
            new.size
        }.onSuccess { toast("Imported $it readings") }.onFailure { toast("Import failed: ${it.message}") }
    }
    var restore by remember { mutableStateOf<Pair<List<Reading>, Settings>?>(null) }
    val openJson = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching { Backup.read(readText(uri)) }
            .onSuccess { restore = it }.onFailure { toast("Restore failed: ${it.message}") }
    }
    restore?.let { (r, s) ->
        AlertDialog(
            onDismissRequest = { restore = null },
            title = { Text("Restore backup?") },
            text = { Text("All ${readings.size} current readings will be replaced by ${r.size} from the backup.") },
            confirmButton = { TextButton({ save(r, s); restore = null }) { Text("Restore") } },
            dismissButton = { TextButton({ restore = null }) { Text("Cancel") } },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tab.title) },
                actions = {
                    if (tab != Page.DATA) {
                        ReportButton(R.drawable.ic_print, "Print", choices()) { it.print(context) }
                        ReportButton(R.drawable.ic_pdf, "Save as PDF", choices()) {
                            staged.writeBytes(it.toPdf()); savePdf.launch(it.name)
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                Page.entries.forEach {
                    NavigationBarItem(tab == it, { tab = it }, { Icon(painterResource(it.icon), null) }, label = { Text(it.title) })
                }
            }
        },
        floatingActionButton = {
            if (tab == Page.LIST) ExtendedFloatingActionButton(
                onClick = { editing = "" },
                icon = { Icon(painterResource(R.drawable.ic_add), null) },
                text = { Text("Add reading") },
            )
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (tab) {
                Page.LIST -> ListScreen(readings, settings, listState, { save(s = settings.copy(usageFirst = it)) }) { editing = it.date.toString() }
                Page.STATS -> Pager(
                    shownMonth?.format(monthFormat), months.indexOf(shownMonth), months.size,
                    { month = months[it].toString() }, report(),
                )
                Page.YEAR -> Pager(
                    shownYear?.let { "Period $it/${(it + 1) % 100}" }, years.indexOf(shownYear), years.size,
                    { year = years[it] }, report(),
                )
                Page.DATA -> Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val today = LocalDate.now()
                    fun export(name: String, text: String, launch: (String) -> Unit) {
                        staged.writeText(text); launch(name)
                    }
                    Text("Files", style = MaterialTheme.typography.titleMedium)
                    Button({ export("meters-$today.csv", Csv.write(readings)) { saveCsv.launch(it) } }, Modifier.fillMaxWidth()) { Text("Export CSV") }
                    OutlinedButton({ openCsv.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth()) { Text("Import CSV") }
                    Button({ export("meters-backup-$today.json", Backup.write(readings, settings)) { saveJson.launch(it) } }, Modifier.fillMaxWidth()) { Text("Full backup (JSON)") }
                    OutlinedButton({ openJson.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth()) { Text("Restore backup") }

                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Monthly reminder", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Switch(settings.reminderOn, { save(s = settings.copy(reminderOn = it)) })
                    }
                    Stepper("Day of month", settings.reminderDay.toString()) {
                        save(s = settings.copy(reminderDay = (settings.reminderDay + it).coerceIn(1, 31)))
                    }
                    OutlinedButton({
                        TimePickerDialog(context, { _, h, m ->
                            save(s = settings.copy(reminderHour = h, reminderMinute = m))
                        }, settings.reminderHour, settings.reminderMinute, true).show()
                    }, Modifier.fillMaxWidth()) {
                        Text("Time: %02d:%02d".format(settings.reminderHour, settings.reminderMinute))
                    }

                    HorizontalDivider()
                    Stepper("Big difference above", "${settings.warnPercent}%") {
                        save(s = settings.copy(warnPercent = (settings.warnPercent + it * 5).coerceIn(5, 200)))
                    }
                    HorizontalDivider()
                    Text("Bill periods start in", style = MaterialTheme.typography.titleMedium)
                    fun wrap(v: Int) = Math.floorMod(v - 1, 12) + 1
                    fun name(v: Int) = Month.of(v).name.take(3)
                    Stepper("Electricity", name(settings.startElectricity)) {
                        save(s = settings.copy(startElectricity = wrap(settings.startElectricity + it)))
                    }
                    Stepper("Gas", name(settings.startGas)) { save(s = settings.copy(startGas = wrap(settings.startGas + it))) }
                    Stepper("Water", name(settings.startWater)) { save(s = settings.copy(startWater = wrap(settings.startWater + it))) }
                    Stepper("Gas kWh per m³", "%.2f".format(settings.gasKwhPerM3)) {
                        val v = Math.round((settings.gasKwhPerM3 + it * 0.01) * 100) / 100.0
                        save(s = settings.copy(gasKwhPerM3 = v.coerceIn(8.0, 14.0)))
                    }
                }
            }
        }
    }
}

/** Acts at once when there is one report, otherwise asks which one. */
@Composable
private fun ReportButton(icon: Int, label: String, choices: List<Pair<String, () -> Report?>>, action: (Report) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({
            if (choices.size == 1) choices[0].second()?.let(action) else open = true
        }) { Icon(painterResource(icon), label) }
        DropdownMenu(open, { open = false }) {
            choices.forEach { (name, make) ->
                DropdownMenuItem(text = { Text("$label: $name") }, onClick = { open = false; make()?.let(action) })
            }
        }
    }
}

@Composable
private fun Stepper(label: String, value: String, onStep: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        FilledTonalIconButton({ onStep(-1) }) { Icon(painterResource(R.drawable.ic_left), "Less") }
        Text(value, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.titleLarge)
        FilledTonalIconButton({ onStep(1) }) { Icon(painterResource(R.drawable.ic_right), "More") }
    }
}
