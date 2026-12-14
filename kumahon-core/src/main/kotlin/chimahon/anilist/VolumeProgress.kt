package chimahon.anilist

object VolumeProgress {

    class Raise(val listId: Long, val volume: Int, val status: String, val score: Int, val startedAt: Long, val completedAt: Long, val private: Boolean)

    fun raise(item: ALUserListItem, volume: Int, now: Long): Raise? {
        if (volume <= (item.progressVolumes ?: 0)) return null
        val keep = item.status == "COMPLETED" || item.status == "REPEATING"
        val started = item.startedAt.toEpochMilli()
        return Raise(
            item.id,
            volume,
            if (keep) item.status else "CURRENT",
            item.scoreRaw,
            if (item.status == "PLANNING" && started == 0L) now else started,
            item.completedAt.toEpochMilli(),
            item.private,
        )
    }

    suspend fun send(client: AniListClient, mediaId: Long, volume: Int, userId: Int, now: Long = System.currentTimeMillis()) {
        val item = client.findLibMangaItem(mediaId, userId) ?: return
        val r = raise(item, volume, now) ?: return
        client.updateLibManga(r.listId, r.volume, true, r.status, r.score, r.startedAt, r.completedAt, r.private)
    }
}
