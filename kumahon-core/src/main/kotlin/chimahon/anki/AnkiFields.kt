package chimahon.anki

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.security.MessageDigest

object AnkiFields {
    const val SEPARATOR = "\u001f"

    fun names(raw: String): List<String> {
        val t = raw.trim()
        if (t.startsWith("[") && t.endsWith("]")) {
            runCatching {
                val a = JSONArray(t)
                return List(a.length()) { i -> a.get(i).let { if (it is JSONObject) it.optString("name") else it.toString() } }
            }
        }
        return raw.split(SEPARATOR)
    }

    fun checksum(stripped: String): Long =
        BigInteger(1, MessageDigest.getInstance("SHA-1").digest(stripped.toByteArray(Charsets.UTF_8))).toString(16).padStart(40, '0').take(8).toLong(16)

    fun mediaBaseName(value: String): String = value.replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(96).ifBlank { "chimahon_media" }

    fun browserQuoted(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"")
}
