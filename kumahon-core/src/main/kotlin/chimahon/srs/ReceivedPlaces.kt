package chimahon.srs

import kumahub.srs.SyncProtocol
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class ReceivedPlaces(private val file: File) {
    @Volatile private var hub: Map<String, JSONObject> =
        runCatching { JSONObject(file.readText()).let { o -> o.keys().asSequence().associateWith { o.getJSONObject(it) } } }.getOrDefault(emptyMap())

    fun of(key: String?): JSONObject? = key?.let { hub[it] }

    @Synchronized fun take(answer: JSONObject) {
        val progress = answer.optJSONObject("progress") ?: return
        hub = SyncProtocol.merged(progress).read.mapValues { it.value.place }
        file.parentFile?.mkdirs()
        val part = File(file.path + ".part")
        part.writeText(JSONObject(hub as Map<*, *>).toString())
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
}
