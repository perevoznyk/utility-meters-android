package eu.belgium.perevoznyk.utility.meters

import android.content.Context
import android.util.AtomicFile
import eu.belgium.perevoznyk.utility.meters.core.Backup
import eu.belgium.perevoznyk.utility.meters.core.Reading
import eu.belgium.perevoznyk.utility.meters.core.Settings
import java.io.File

/** A few hundred records: one JSON file, written atomically, is all that is needed. */
class Store(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "data.json"))

    fun load(): Pair<List<Reading>, Settings> =
        if (!file.baseFile.exists()) emptyList<Reading>() to Settings()
        else Backup.read(file.readFully().decodeToString())

    fun save(readings: List<Reading>, settings: Settings) {
        val out = file.startWrite()
        try {
            out.write(Backup.write(readings, settings).toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
}
