package kumahon.desktop

import io.github.pedrubik2000.hachidori.HachidoriPc
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.time.Duration
import java.util.Base64

class CardSound(private val pc: () -> HachidoriPc?, private val wordList: String = chimahon.audio.KumapieAudio.URL, private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(Duration.ofSeconds(8)).build()) {
    companion object {
        fun sentenceAudio(fields: String): String? = eu.kanade.tachiyomi.ui.glass.review.ReviewLogic.sentenceAudio(fields)

        fun mime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "ogg", "opus", "oga" -> "audio/ogg"
            "wav" -> "audio/wav"
            "m4a", "aac", "mp4" -> "audio/mp4"
            else -> "audio/mpeg"
        }

        fun playScript(src: String): String =
            "window!==window.top?'frame':(()=>{if(window.__kumahonAudio)window.__kumahonAudio.pause();" +
                "const a=new Audio(${JSONObject.quote(src)});window.__kumahonAudio=a;return a.play().then(()=>'ok')})()"

        fun firstUrl(list: String): String? = runCatching {
            JSONObject(list).optJSONArray("audioSources")?.let { a -> (0 until a.length()).firstNotNullOfOrNull { a.optJSONObject(it)?.optString("url")?.ifBlank { null } } }
        }.getOrNull()
    }

    fun play(bytes: ByteArray, name: String): Boolean = playSrc("data:${mime(name)};base64," + Base64.getEncoder().encodeToString(bytes))

    fun playWord(word: String, reading: String): Boolean {
        val url = wordList.replace("{term}", java.net.URLEncoder.encode(word, "UTF-8")).replace("{reading}", java.net.URLEncoder.encode(reading, "UTF-8"))
        val list = runCatching { http.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) it.body.string() else null } }.getOrNull() ?: return false
        return playSrc(firstUrl(list) ?: return false)
    }

    private fun playSrc(src: String): Boolean {
        val p = pc() ?: return false
        return runCatching { p.evaluateInPopupFrames(playScript(src), 8000) }.getOrNull().orEmpty().any { it.endsWith("\nok") }
    }
}
