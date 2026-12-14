package chimahon.download

import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

class Stall(private val limitMs: Long) {
    private var key: String? = null
    private var since = 0L

    fun stuck(key: String, now: Long): Boolean {
        if (key != this.key) {
            this.key = key
            since = now
        }
        return now - since >= limitMs
    }
}

interface RealDebridHooks {
    fun checkCancelled() {}
    fun torrentAdded(id: String) {}
    suspend fun status(text: String) {}
    suspend fun waiting(percent: Long) {}
}

class RealDebridApi(private val client: OkHttpClient, private val token: String, private val base: String = API) {
    fun api(path: String, vararg form: Pair<String, String>): String {
        val req = Request.Builder().url(base + path).header("Authorization", "Bearer $token")
        if (form.isNotEmpty()) req.post(FormBody.Builder().apply { form.forEach { add(it.first, it.second) } }.build())
        client.newCall(req.build()).execute().use { r ->
            val body = r.body.string()
            if (!r.isSuccessful) {
                val message = "Real-Debrid $path: HTTP ${r.code} ${body.take(200)}"
                if (isDeadLink(body)) throw DeadLinkException(message, gone = isGone(body))
                error(message)
            }
            return body
        }
    }

    fun deleteTorrent(id: String) {
        val req = Request.Builder().url("$base/torrents/delete/$id").header("Authorization", "Bearer $token").delete()
        client.newCall(req.build()).execute().use { r -> check(r.isSuccessful) { "HTTP ${r.code}" } }
    }

    fun unrestrict(link: String): JsonObject = Json.parseToJsonElement(api("/unrestrict/link", "link" to link)).jsonObject

    fun linkFiles(link: String): PackFiles {
        if (".download.real-debrid.com/" in link) {
            val name = java.net.URLDecoder.decode(link.substringAfterLast('/'), "UTF-8")
            return name to listOf(name to link)
        }
        val u = unrestrict(link)
        val name = u.getValue("filename").jsonPrimitive.content
        return name to listOf(name to u.getValue("download").jsonPrimitive.content)
    }

    fun torrentAlive(id: String): Boolean = try {
        Json.parseToJsonElement(api("/torrents/info/$id")).jsonObject.getValue("status").jsonPrimitive.content !in DEAD_STATES
    } catch (e: DeadLinkException) {
        false
    } catch (e: IllegalStateException) {
        if ("HTTP 404" in e.message.orEmpty()) false else throw e
    }

    suspend fun torrentFiles(magnet: String, hooks: RealDebridHooks = object : RealDebridHooks {}, reuse: String? = null): PackFiles {
        val id = reuse ?: Json.parseToJsonElement(api("/torrents/addMagnet", "magnet" to magnet)).jsonObject.getValue("id").jsonPrimitive.content
        if (reuse == null) {
            hooks.torrentAdded(id)
            api("/torrents/selectFiles/$id", "files" to "all")
        } else if (Json.parseToJsonElement(api("/torrents/info/$id")).jsonObject["status"]?.jsonPrimitive?.content == "waiting_files_selection") {
            api("/torrents/selectFiles/$id", "files" to "all")
        }
        val stall = Stall(STALL_MINUTES * 60_000)
        while (true) {
            val info = Json.parseToJsonElement(api("/torrents/info/$id")).jsonObject
            val s = info.getValue("status").jsonPrimitive.content
            val percent = info["progress"]?.jsonPrimitive?.intOrNull ?: 0
            when (s) {
                "downloaded" -> {
                    val selected = info.getValue("files").jsonArray.map { it.jsonObject }.filter { it.getValue("selected").jsonPrimitive.int == 1 }
                    val links = info.getValue("links").jsonArray.map { it.jsonPrimitive.content }
                    val paths = if (links.size == selected.size) selected.map { it.getValue("path").jsonPrimitive.content } else links.map { "" }
                    val files = links.zip(paths).map { (l, p) ->
                        val u = unrestrict(l)
                        p.ifEmpty { u.getValue("filename").jsonPrimitive.content } to u.getValue("download").jsonPrimitive.content
                    }
                    return info.getValue("filename").jsonPrimitive.content to files
                }
                "magnet_error", "error", "virus", "dead" -> throw DeadLinkException("Real-Debrid: $s")
                else -> {
                    hooks.checkCancelled()
                    if (s != "queued" && stall.stuck("$s $percent", System.currentTimeMillis())) {
                        throw DeadLinkException("Real-Debrid got nothing more of this torrent for $STALL_MINUTES minutes ($percent%). Maybe nobody is sharing it: try another source, or again later.", stalled = true)
                    }
                    hooks.status("Real-Debrid: $s $percent%")
                    hooks.waiting(percent.toLong())
                }
            }
            delay(5_000)
        }
    }

    companion object {
        const val API = "https://api.real-debrid.com/rest/1.0"
        const val STALL_MINUTES = 20L
        private val DEAD_STATES = setOf("magnet_error", "error", "virus", "dead")
        private val DEAD_CODES = setOf(16, 17, 18, 19, 20, 24)

        private fun errorOf(body: String): Pair<String, Int>? {
            val json = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
            return (json["error"]?.jsonPrimitive?.contentOrNull ?: "") to (json["error_code"]?.jsonPrimitive?.intOrNull ?: 0)
        }

        fun isDeadLink(body: String): Boolean {
            val (name, code) = errorOf(body) ?: return false
            return name == "unavailable_file" || name == "file_unavailable" || name.startsWith("hoster_") || code in DEAD_CODES
        }

        fun isGone(body: String): Boolean {
            val (name, code) = errorOf(body) ?: return false
            return name == "unavailable_file" || name == "file_unavailable" || code == 24
        }
    }
}
