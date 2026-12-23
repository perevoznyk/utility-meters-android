package eu.belgium.perevoznyk.utility.meters.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import eu.belgium.perevoznyk.utility.meters.*
import eu.belgium.perevoznyk.utility.meters.core.*
import eu.belgium.perevoznyk.utility.meters.R
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs

private fun number(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() }

/** Numbers found on the photo, the ones closest above the previous reading first. */
private fun recognise(context: Context, uri: Uri, previous: Double?, done: (List<String>) -> Unit) {
    fun fail() = Toast.makeText(context, "The photo could not be read", Toast.LENGTH_LONG).show()
    runCatching {
        val recogniser = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recogniser.process(InputImage.fromFilePath(context, uri))
            .addOnSuccessListener { result ->
                val found = result.textBlocks.flatMap { it.lines }.flatMap { line ->
                    // Dial digits are often recognised with gaps: "0 4 2 0 7".
                    val joined = line.text.replace(Regex("(?<=\\d) (?=\\d)"), "")
                    Regex("\\d{1,8}([.,]\\d{1,3})?").findAll(joined).mapNotNull { number(it.value) }.toList()
                }.distinct()
                val sorted = found.sortedBy { v ->
                    if (previous == null) -v else if (v >= previous) v - previous else 1e9 + abs(v - previous)
                }
                done(sorted.take(4).map { fmt(it) })
            }
            .addOnFailureListener { fail() }
            .addOnCompleteListener { recogniser.close() }
    }.onFailure { fail() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(
    readings: List<Reading>,
    original: Reading?,
    onClose: () -> Unit,
    onSave: (old: Reading?, new: Reading) -> Unit,
    onDelete: (Reading) -> Unit,
) {
    val context = LocalContext.current
    var day by rememberSaveable { mutableStateOf((original?.date ?: LocalDate.now()).toEpochDay()) }
    val date = LocalDate.ofEpochDay(day)
    val texts = Meter.entries.associateWith { m ->
        rememberSaveable { mutableStateOf(original?.values?.get(m)?.let { fmt(it) } ?: "") }
    }
    val swapped = Meter.entries.associateWith { m -> rememberSaveable { mutableStateOf(m in (original?.replaced ?: emptyMap())) } }
    val starts = Meter.entries.associateWith { m -> rememberSaveable { mutableStateOf(fmt(original?.replaced?.get(m)?.initial ?: 0.0)) } }
    val finals = Meter.entries.associateWith { m ->
        rememberSaveable { mutableStateOf(original?.replaced?.get(m)?.oldFinal?.let { fmt(it) } ?: "") }
    }
    var pickDate by remember { mutableStateOf(false) }
    var swapDialog by remember { mutableStateOf<Meter?>(null) }
    var photoFor by rememberSaveable { mutableStateOf<Meter?>(null) }
    var sourceDialog by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    BackHandler(onBack = onClose)

    fun previous(m: Meter): Double? = readings
        .filter { it.date < date && it.date != original?.date && m in it.values }
        .maxByOrNull { it.date }?.values?.get(m)

    fun scan(uri: Uri) {
        val m = photoFor ?: return
        recognise(context, uri, previous(m)) {
            if (it.isEmpty()) Toast.makeText(context, "No numbers found", Toast.LENGTH_LONG).show()
            candidates = it
        }
    }
    val photoUri = remember {
        FileProvider.getUriForFile(context, "${context.packageName}.files", File(context.cacheDir, "meter.jpg"))
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { if (it) scan(photoUri) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(::scan) }

    fun build() = Reading(
        date,
        Meter.entries.mapNotNull { m -> number(texts.getValue(m).value)?.let { m to it } }.toMap(),
        Meter.entries.filter { swapped.getValue(it).value && number(texts.getValue(it).value) != null }.associateWith {
            Replacement(number(starts.getValue(it).value) ?: 0.0, number(finals.getValue(it).value))
        },
    )

    fun trySave() {
        val bad = Meter.entries.filter { texts.getValue(it).value.isNotBlank() && number(texts.getValue(it).value) == null }
        val new = build()
        if (bad.isNotEmpty() || new.values.isEmpty()) {
            Toast.makeText(context, "Enter at least one valid number", Toast.LENGTH_LONG).show()
            return
        }
        val problems = mutableListOf<String>()
        new.values.forEach { (m, v) ->
            val p = previous(m)
            if (m !in new.replaced && p != null && v < p)
                problems += "${m.title} is lower than before (${fmt(p)}). If the meter was replaced, mark it with the arrows button."
        }
        if (date != original?.date && readings.any { it.date == date }) problems += "The existing reading of this date will be overwritten."
        if (problems.isEmpty()) onSave(original, new) else confirm = problems.joinToString("\n\n")
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (original == null) "New reading" else "Edit") },
                navigationIcon = { IconButton(onClose) { Icon(painterResource(R.drawable.ic_back), "Back") } },
                actions = {
                    if (original != null) IconButton({ deleting = true }) { Icon(painterResource(R.drawable.ic_delete), "Delete") }
                    Button({ trySave() }, Modifier.padding(end = 8.dp)) { Text("Save") }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilledTonalButton({ pickDate = true }, Modifier.fillMaxWidth()) { Text(date.format(dateFormat), fontSize = 20.sp) }
            Meter.entries.forEach { m ->
                var text by texts.getValue(m)
                val p = previous(m)
                val v = number(text)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(m.icon), null, Modifier.size(30.dp), tint = Color(m.argb()))
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(m.title, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text("was ${fmt(p)}", style = MaterialTheme.typography.labelSmall)
                        Row {
                            IconButton({ photoFor = m; sourceDialog = true }, Modifier.size(32.dp)) {
                                Icon(painterResource(R.drawable.ic_camera), "Read ${m.title} from photo", Modifier.size(20.dp))
                            }
                            IconButton({ swapDialog = m }, Modifier.size(32.dp)) {
                                Icon(
                                    painterResource(R.drawable.ic_swap), "${m.title} meter replaced", Modifier.size(20.dp),
                                    tint = if (swapped.getValue(m).value) Color(0xFFAB47BC) else LocalContentColor.current,
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        text,
                        { new -> text = new.filter { it.isDigit() || it == '.' || it == ',' }.take(10) },
                        Modifier.width(190.dp),
                        textStyle = TextStyle(fontSize = 30.sp, fontFamily = FontFamily.Monospace, textAlign = TextAlign.End),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = if (m == Meter.entries.last()) ImeAction.Done else ImeAction.Next,
                        ),
                        supportingText = if (v != null && p != null && !swapped.getValue(m).value) {
                            { Text((if (v >= p) "+" else "") + fmt(v - p) + " " + m.unit) }
                        } else null,
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = day * 86_400_000L)
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { day = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() }
                    pickDate = false
                }) { Text("OK") }
            },
        ) { DatePicker(state) }
    }

    swapDialog?.let { m ->
        var on by swapped.getValue(m)
        var start by starts.getValue(m)
        var last by finals.getValue(m)
        AlertDialog(
            onDismissRequest = { swapDialog = null },
            title = { Text("${m.title}: new meter") },
            text = {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Meter was replaced", Modifier.weight(1f))
                        Switch(on, { on = it })
                    }
                    val keys = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    OutlinedTextField(start, { start = it }, label = { Text("New meter started at") }, keyboardOptions = keys, enabled = on)
                    OutlinedTextField(last, { last = it }, label = { Text("Old meter final value (optional)") }, keyboardOptions = keys, enabled = on)
                }
            },
            confirmButton = { TextButton({ swapDialog = null }) { Text("OK") } },
        )
    }

    if (sourceDialog) AlertDialog(
        onDismissRequest = { sourceDialog = false },
        title = { Text("Read number from") },
        text = { Text("Fill the frame with the digits only, without glare.") },
        confirmButton = {
            TextButton({
                sourceDialog = false
                runCatching { camera.launch(photoUri) }
                    .onFailure { Toast.makeText(context, "No camera app", Toast.LENGTH_LONG).show() }
            }) { Text("Camera") }
        },
        dismissButton = {
            TextButton({
                sourceDialog = false
                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) { Text("Gallery") }
        },
    )

    if (candidates.isNotEmpty()) AlertDialog(
        onDismissRequest = { candidates = emptyList() },
        title = { Text("Choose the reading") },
        text = {
            Column {
                candidates.forEach { c ->
                    OutlinedButton({ photoFor?.let { texts.getValue(it).value = c }; candidates = emptyList() }, Modifier.fillMaxWidth()) {
                        Text(c, fontSize = 28.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton({ candidates = emptyList() }) { Text("None") } },
    )

    confirm?.let {
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Please check") },
            text = { Text(it) },
            confirmButton = { TextButton({ confirm = null; onSave(original, build()) }) { Text("Save anyway") } },
            dismissButton = { TextButton({ confirm = null }) { Text("Go back") } },
        )
    }

    if (deleting && original != null) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Delete this reading?") },
        confirmButton = { TextButton({ onDelete(original) }) { Text("Delete") } },
        dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } },
    )
}
