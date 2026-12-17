package mihon.feature.stats.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import chimahon.srs.Cards
import kumahub.stats.ReadingSessions
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

class SessionsDebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        thread {
            try {
                val file = File(context.getExternalFilesDir(null), "peer-sessions.json")
                if (file.isFile) {
                    val others = ReadingSessions.others(JSONObject(file.readText()), DEVICE)
                    Cards.sessionsIn?.invoke(others)
                    Log.i(TAG, "in: ${others.size} sessions ${others.map { it.id }}")
                }
                val own = Cards.sessionsOut?.invoke(DEVICE).orEmpty()
                Log.i(TAG, "out: ${own.size} sessions")
                own.takeLast(5).forEach { Log.i(TAG, "out ${it.json()}") }
            } catch (e: Exception) {
                Log.w(TAG, "failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "KumahonSessions"
        const val DEVICE = "debug-device"
    }
}
