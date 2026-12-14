package chimahon.anilist

object VolumeProgress {

    class Raise(val volume: Int, val status: String?, val startedAt: Long?)

    fun raise(entry: ALVolumeEntry, volume: Int, now: Long): Raise? {
        if (volume <= entry.volumes) return null
        val keep = entry.status == "COMPLETED" || entry.status == "REPEATING" || entry.status == "CURRENT"
        return Raise(
            volume,
            if (keep) null else "CURRENT",
            now.takeIf { entry.status == "PLANNING" && !entry.started },
        )
    }

    suspend fun send(client: AniListClient, mediaId: Long, volume: Int, now: Long = System.currentTimeMillis()) {
        val entry = client.volumeEntry(mediaId) ?: return
        val r = raise(entry, volume, now) ?: return
        client.saveVolumes(mediaId, r.volume, r.status, r.startedAt)
    }
}
