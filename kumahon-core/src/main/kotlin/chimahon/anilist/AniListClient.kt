package chimahon.anilist

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.minutes

class ALVolumeEntry(val status: String, val volumes: Int, val started: Boolean)

class AniListHttpException(val code: Int) : IllegalStateException("HTTP error $code")

class AniListClient(
    client: OkHttpClient,
    token: AniListToken,
    userAgent: String,
    private val onExpired: () -> Unit = {},
    private val httpError: (Int) -> Throwable = { AniListHttpException(it) },
    private val apiUrl: String = API_URL,
) {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    private val authClient = client.newBuilder()
        .addInterceptor(
            Interceptor { chain ->
                val accessToken = token.get()
                if (accessToken.isNullOrEmpty()) throw Exception("Not authenticated with Anilist")
                chain.proceed(
                    chain.request().newBuilder()
                        .addHeader("Authorization", "Bearer $accessToken")
                        .header("User-Agent", userAgent)
                        .build(),
                )
            },
        )
        .addInterceptor(RateLimitInterceptor(permits = AniListPacing.PER_MINUTE, period = 1.minutes))
        .addInterceptor(AniListPacing.interceptor)
        .build()

    private suspend fun Call.await(callStack: Array<StackTraceElement>): Response {
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { this.cancel() }

            this.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (continuation.isCancelled) return
                        val exception = IOException(e.message, e).apply { stackTrace = callStack }
                        continuation.resumeWithException(exception)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        continuation.resume(response) { _, value, _ ->
                            value.close()
                        }
                    }
                },
            )
        }
    }

    private suspend fun Call.awaitALSuccess(): Response {
        val callStack = Exception().stackTrace.run { copyOfRange(1, size) }
        val response = try {
            await(callStack)
        } catch (e: IOException) {
            e.stackTrace = callStack
            throw e
        }
        try {
            response.parseALError()
        } catch (e: Exception) {
            response.close()
            e.stackTrace = callStack
            throw e
        }
        if (!response.isSuccessful) {
            val code = response.code
            response.close()
            throw httpError(code).apply { stackTrace = callStack }
        }
        return response
    }

    private fun Response.parseALError() {
        val bodyString = try {
            peekBody(1024 * 1024).string()
        } catch (_: Exception) {
            return
        }
        val errorObj = try {
            json.decodeFromString<ALError>(bodyString)
        } catch (_: Exception) {
            null
        }

        errorObj?.errors?.firstOrNull()?.let {
            val msg = it.message
            if (msg.contains("Invalid token") || it.status == 401) {
                if (msg.contains("Invalid token")) onExpired()
                throw Exception("AniList token expired, please login again")
            }
            throw Exception(msg)
        }
    }

    private fun post(payload: JsonObject): Call = authClient.newCall(
        Request.Builder()
            .url(apiUrl)
            .post(payload.toString().toRequestBody(JSON_MIME))
            .cacheControl(CACHE_CONTROL)
            .build(),
    )

    private suspend fun execute(payload: JsonObject): Response = withContext(Dispatchers.IO) { post(payload).awaitALSuccess() }

    suspend fun addLibManga(mediaId: Long, status: String, progress: Int, inVolumes: Boolean, private: Boolean): Long {
        return withContext(Dispatchers.IO) {
            val p = if (inVolumes) "progressVolumes" else "progress"
            val v = "\$$p"
            val query = $$"""
            |mutation AddManga($mangaId: Int, $${v}: Int, $status: MediaListStatus, $private: Boolean) {
                |SaveMediaListEntry (mediaId: $mangaId, $${p}: $${v}, status: $status, private: $private) {
                |   id
                |   status
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("mangaId", mediaId)
                    put(p, progress)
                    put("status", status)
                    put("private", private)
                }
            }
            post(payload).awaitALSuccess().use { json.decodeFromString<ALAddMangaResult>(it.body.string()) }.data.entry.id
        }
    }

    suspend fun updateLibManga(
        listId: Long?,
        progress: Int,
        inVolumes: Boolean,
        status: String,
        score: Int,
        startedAt: Long,
        completedAt: Long,
        private: Boolean,
    ) {
        withContext(Dispatchers.IO) {
            val payload = updateMangaPayload(listId, progress, inVolumes, status, score, startedAt, completedAt, private)
            post(payload).awaitALSuccess().close()
        }
    }

    suspend fun getMangaListCollection(userId: Int): String {
        return withContext(Dispatchers.IO) {
            val query = $$"""
            |query ($userId: Int) {
                |MediaListCollection(userId: $userId, type: MANGA) {
                    |lists {
                        |isCustomList
                        |entries {
                            |status progress progressVolumes score(format: POINT_100) updatedAt
                            |media {
                                |id
                                |title { native romaji english }
                                |coverImage { large extraLarge }
                                |bannerImage volumes chapters status(version: 2) format genres
                                |tags { name rank isMediaSpoiler isGeneralSpoiler }
                                |averageScore popularity
                                |startDate { year }
                            |}
                        |}
                    |}
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("userId", userId)
                }
            }
            execute(payload).use { it.body.string() }
        }
    }


    suspend fun browseManga(variables: JsonObject): String = rawQuery(
        $$"""
        |query ($page: Int, $genres: [String], $tagIn: [String], $tagNotIn: [String], $status: MediaStatus,
        |  $volGt: Int, $volLt: Int, $search: String, $isAdult: Boolean, $onList: Boolean, $sort: [MediaSort]) {
            |Page(page: $page, perPage: 50) {
                |pageInfo { hasNextPage }
                |media(type: MANGA, format_in: [MANGA, ONE_SHOT], countryOfOrigin: "JP", sort: $sort,
                |  genre_in: $genres, tag_in: $tagIn, tag_not_in: $tagNotIn, minimumTagRank: 60, status: $status,
                |  volumes_greater: $volGt, volumes_lesser: $volLt, search: $search, isAdult: $isAdult, onList: $onList) {
                    |$$DISCOVER_MEDIA
                |}
            |}
            |Viewer { options { displayAdultContent } }
        |}
        |
        """.trimMargin(),
        variables,
    )

    suspend fun mangaRecommendations(mediaIds: List<Long>): String = rawQuery(
        $$"""
        |query ($ids: [Int]) {
            |Page(perPage: 5) {
                |media(id_in: $ids, type: MANGA) {
                    |id
                    |recommendations(sort: RATING_DESC, perPage: 10) {
                        |nodes { rating mediaRecommendation { $$DISCOVER_MEDIA countryOfOrigin } }
                    |}
                |}
            |}
            |Viewer { options { displayAdultContent } }
        |}
        |
        """.trimMargin(),
        buildJsonObject {
            putJsonArray("ids") { mediaIds.forEach { add(it) } }
        },
    )

    suspend fun mangaById(mediaId: Long): String = rawQuery(
        $$"""
        |query ($ids: [Int]) {
            |Page(perPage: 1) { pageInfo { hasNextPage } media(id_in: $ids, type: MANGA) { $$DISCOVER_MEDIA } }
            |Viewer { options { displayAdultContent } }
        |}
        |
        """.trimMargin(),
        buildJsonObject { putJsonArray("ids") { add(mediaId) } },
    )

    suspend fun listStatusOf(mediaId: Long): String = rawQuery(
        $$"""
        |query ($id: Int) { Media(id: $id, type: MANGA) { id mediaListEntry { status } } }
        |
        """.trimMargin(),
        buildJsonObject { put("id", mediaId) },
    )

    suspend fun mangaDetails(mediaId: Long): String = rawQuery(
        $$"""
        |query ($id: Int) { Media(id: $id, type: MANGA) { $$DISCOVER_MEDIA description(asHtml: false) countryOfOrigin } }
        |
        """.trimMargin(),
        buildJsonObject { put("id", mediaId) },
    )

    suspend fun titleLinks(mediaId: Long, staffPage: Int): String = rawQuery(
        $$"""
        |query ($id: Int, $page: Int, $first: Boolean!) {
            |Media(id: $id) {
                |relations @include(if: $first) { edges { relationType(version: 2) node { $$LINK_MEDIA } } }
                |staff(sort: [RELEVANCE, ID], page: $page, perPage: 50) {
                    |pageInfo { hasNextPage }
                    |edges { role node { id name { full native } image { large } } }
                |}
            |}
            |Viewer @include(if: $first) { options { displayAdultContent } }
        |}
        |
        """.trimMargin(),
        buildJsonObject {
            put("id", mediaId)
            put("page", staffPage)
            put("first", staffPage == 1)
        },
    )

    suspend fun staffWorks(staffId: Long, type: String, page: Int): String = rawQuery(
        $$"""
        |query ($id: Int, $type: MediaType, $page: Int) {
            |Staff(id: $id) {
                |name { full native }
                |image { large }
                |staffMedia(type: $type, sort: [POPULARITY_DESC], page: $page, perPage: 50) {
                    |pageInfo { hasNextPage }
                    |edges { staffRole node { $$LINK_MEDIA } }
                |}
            |}
        |}
        |
        """.trimMargin(),
        buildJsonObject {
            put("id", staffId)
            put("type", type)
            put("page", page)
        },
    )

    suspend fun savePlanning(mediaId: Long) {
        rawQuery(
            $$"""
            |mutation ($id: Int) { SaveMediaListEntry(mediaId: $id, status: PLANNING) { id status } }
            |
            """.trimMargin(),
            buildJsonObject { put("id", mediaId) },
        )
    }

    suspend fun progressOf(mediaId: Long): Int? {
        val body = rawQuery(
            $$"""
            |query ($id: Int) { Media(id: $id, type: MANGA) { mediaListEntry { progress } } }
            |
            """.trimMargin(),
            buildJsonObject { put("id", mediaId) },
        )
        return json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("Media")?.jsonObject
            ?.get("mediaListEntry")?.takeIf { it !is JsonNull }?.jsonObject?.get("progress")?.jsonPrimitive?.intOrNull
    }

    suspend fun officialLinks(mediaId: Long): List<String> {
        val body = rawQuery(
            $$"""
            |query ($id: Int) { Media(id: $id, type: MANGA) { externalLinks { url } } }
            |
            """.trimMargin(),
            buildJsonObject { put("id", mediaId) },
        )
        val links = json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("Media")?.jsonObject?.get("externalLinks")
        return (links as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get("url")?.jsonPrimitive?.contentOrNull }
    }

    suspend fun volumeEntry(mediaId: Long): ALVolumeEntry? {
        val body = rawQuery(
            $$"""
            |query ($id: Int) { Media(id: $id, type: MANGA) { mediaListEntry { status progressVolumes startedAt { year } } } }
            |
            """.trimMargin(),
            buildJsonObject { put("id", mediaId) },
        )
        val e = json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("Media")?.jsonObject
            ?.get("mediaListEntry")?.takeIf { it !is JsonNull }?.jsonObject ?: return null
        return ALVolumeEntry(
            e["status"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            e["progressVolumes"]?.jsonPrimitive?.intOrNull ?: 0,
            (e["startedAt"] as? JsonObject)?.get("year")?.takeIf { it !is JsonNull } != null,
        )
    }

    suspend fun saveVolumes(mediaId: Long, volumes: Int?, status: String?, startedAt: Long?) {
        rawQuery(
            $$"""
            |mutation ($id: Int, $volumes: Int, $status: MediaListStatus, $started: FuzzyDateInput) {
                |SaveMediaListEntry(mediaId: $id, progressVolumes: $volumes, status: $status, startedAt: $started) { id }
            |}
            |
            """.trimMargin(),
            buildJsonObject {
                put("id", mediaId)
                volumes?.let { put("volumes", it) }
                status?.let { put("status", it) }
                startedAt?.let { put("started", createDate(it)) }
            },
        )
    }

    suspend fun saveProgress(mediaId: Long, progress: Int) {
        rawQuery(
            $$"""
            |mutation ($id: Int, $progress: Int) { SaveMediaListEntry(mediaId: $id, progress: $progress) { id progress } }
            |
            """.trimMargin(),
            buildJsonObject {
                put("id", mediaId)
                put("progress", progress)
            },
        )
    }

    private suspend fun rawQuery(query: String, variables: JsonObject): String = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }
        execute(payload).use { it.body.string() }
    }

    suspend fun deleteLibManga(listId: Long?) {
        withContext(Dispatchers.IO) {
            val query = $$"""
            |mutation DeleteManga($listId: Int) {
                |DeleteMediaListEntry(id: $listId) {
                    |deleted
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("listId", listId)
                }
            }
            post(payload).awaitALSuccess().close()
        }
    }

    suspend fun search(search: String): List<ALManga> {
        return withContext(Dispatchers.IO) {
            val query = $$"""
            |query Search($query: String) {
                |Page (perPage: 50) {
                    |media(search: $query, type: MANGA, format_not_in: [NOVEL]) {
                        |id
                        |staff {
                            |edges {
                                |role
                                |id
                                |node {
                                    |name {
                                        |full
                                        |userPreferred
                                        |native
                                    |}
                                |}
                            |}
                        |}
                        |title {
                            |userPreferred
                        |}
                        |coverImage {
                            |large
                        |}
                        |format
                        |status
                        |chapters
                        |description
                        |startDate {
                            |year
                            |month
                            |day
                        |}
                        |averageScore
                    |}
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("query", search)
                }
            }
            post(payload).awaitALSuccess()
                .use { json.decodeFromString<ALSearchResult>(it.body.string()) }
                .data.page.media
                .map { it.toALManga() }
        }
    }

    suspend fun searchTitles(search: String): List<SeriesLinker.Found> {
        val body = rawQuery(
            $$"""
            |query ($search: String) {
                |Page(perPage: 10) { media(search: $search, type: MANGA, format_not_in: [NOVEL]) { id title { romaji english native } } }
            |}
            |
            """.trimMargin(),
            buildJsonObject { put("search", search) },
        )
        val media = json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("Page")?.jsonObject?.get("media") as? JsonArray
        return media.orEmpty().mapNotNull { m ->
            val o = m.jsonObject
            val id = o["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val title = o["title"] as? JsonObject
            SeriesLinker.Found(id, listOf("native", "romaji", "english").mapNotNull { (title?.get(it) as? JsonPrimitive)?.contentOrNull })
        }
    }

    suspend fun findLibMangaItem(mediaId: Long, userid: Int): ALUserListItem? {
        return withContext(Dispatchers.IO) {
            val query = $$"""
            |query ($id: Int!, $manga_id: Int!) {
                |Page {
                    |mediaList(userId: $id, type: MANGA, mediaId: $manga_id) {
                        |id
                        |status
                        |scoreRaw: score(format: POINT_100)
                        |progress
                        |progressVolumes
                        |private
                        |startedAt {
                            |year
                            |month
                            |day
                        |}
                        |completedAt {
                            |year
                            |month
                            |day
                        |}
                        |media {
                            |id
                            |title {
                                |userPreferred
                            |}
                            |coverImage {
                                |large
                            |}
                            |format
                            |status
                            |chapters
                            |description
                            |startDate {
                                |year
                                |month
                                |day
                            |}
                            |staff {
                                |edges {
                                    |role
                                    |id
                                    |node {
                                        |name {
                                            |full
                                            |userPreferred
                                            |native
                                        |}
                                    |}
                                |}
                            |}
                        |}
                    |}
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("id", userid)
                    put("manga_id", mediaId)
                }
            }
            post(payload).awaitALSuccess()
                .use { json.decodeFromString<ALUserListMangaQueryResult>(it.body.string()) }
                .data.page.mediaList
                .firstOrNull()
        }
    }

    suspend fun getCurrentUser(): Triple<Int, String, String> {
        return withContext(Dispatchers.IO) {
            val query = """
            |query User {
                |Viewer {
                    |id
                    |name
                    |mediaListOptions {
                        |scoreFormat
                    |}
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
            }
            post(payload).awaitALSuccess()
                .use { json.decodeFromString<ALCurrentUserResult>(it.body.string()) }
                .let {
                    val viewer = it.data.viewer
                    Triple(viewer.id, viewer.mediaListOptions.scoreFormat, viewer.name)
                }
        }
    }

    suspend fun getMangaMetadata(mediaId: Long): ALMangaMetadataMedia {
        return withContext(Dispatchers.IO) {
            val query = $$"""
            |query ($mangaId: Int!) {
                |Media (id: $mangaId) {
                    |id
                    |title {
                        |userPreferred
                    |}
                    |coverImage {
                        |large
                    |}
                    |description
                    |staff {
                        |edges {
                            |role
                            |id
                            |node {
                                |name {
                                    |full
                                    |userPreferred
                                    |native
                                |}
                            |}
                        |}
                    |}
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("mangaId", mediaId)
                }
            }
            post(payload).awaitALSuccess()
                .use { json.decodeFromString<ALMangaMetadata>(it.body.string()) }
                .data.media
        }
    }

    suspend fun searchById(id: String): ALManga {
        return withContext(Dispatchers.IO) {
            val query = $$"""
            |query ($mangaId: Int!) {
                |Media (id: $mangaId) {
                    |id
                    |title {
                        |userPreferred
                    |}
                    |coverImage {
                        |large
                    |}
                    |format
                    |status
                    |chapters
                    |description
                    |startDate {
                        |year
                        |month
                        |day
                    |}
                    |averageScore
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("mangaId", id)
                }
            }
            post(payload).awaitALSuccess()
                .use { json.decodeFromString<ALIdSearchResult>(it.body.string()) }
                .data.media
                .toALManga()
        }
    }

    companion object {
        const val API_URL = "https://graphql.anilist.co/"
        private const val BASE_MANGA_URL = "https://anilist.co/manga/"
        private val JSON_MIME = "application/json; charset=utf-8".toMediaType()
        private val CACHE_CONTROL = CacheControl.Builder().maxAge(10, TimeUnit.MINUTES).build()

        private const val DISCOVER_MEDIA = "id title { native romaji english } coverImage { large extraLarge } " +
            "bannerImage volumes chapters status(version: 2) format genres tags { name rank isMediaSpoiler isGeneralSpoiler } " +
            "averageScore popularity startDate { year } isAdult mediaListEntry { status }"

        private const val LINK_MEDIA = "id type format status(version: 2) title { native romaji english } " +
            "coverImage { large extraLarge } bannerImage volumes chapters genres averageScore popularity startDate { year } " +
            "isAdult mediaListEntry { status }"

        fun mangaUrl(mediaId: Long): String = BASE_MANGA_URL + mediaId
    }
}

fun updateMangaPayload(
    listId: Long?,
    progress: Int,
    inVolumes: Boolean,
    status: String,
    score: Int,
    startedAt: Long,
    completedAt: Long,
    private: Boolean,
): JsonObject {
    val p = if (inVolumes) "progressVolumes" else "progress"
    val v = "\$$p"
    val query = $$"""
    |mutation UpdateManga(
        |$listId: Int, $${v}: Int, $status: MediaListStatus, $private: Boolean,
        |$score: Int, $startedAt: FuzzyDateInput, $completedAt: FuzzyDateInput
    |) {
        |SaveMediaListEntry(
            |id: $listId, $${p}: $${v}, status: $status, private: $private,
            |scoreRaw: $score, startedAt: $startedAt, completedAt: $completedAt
        |) {
            |id
            |status
            |progress
        |}
    |}
    |
    """.trimMargin()
    return buildJsonObject {
        put("query", query)
        putJsonObject("variables") {
            put("listId", listId)
            put(p, progress)
            put("status", status)
            put("score", score)
            put("startedAt", createDate(startedAt))
            put("completedAt", createDate(completedAt))
            put("private", private)
        }
    }
}

private fun createDate(dateValue: Long): JsonObject {
    if (dateValue == 0L) {
        return buildJsonObject {
            put("year", JsonNull)
            put("month", JsonNull)
            put("day", JsonNull)
        }
    }

    val dateTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(dateValue), ZoneId.systemDefault())
    return buildJsonObject {
        put("year", dateTime.year)
        put("month", dateTime.monthValue)
        put("day", dateTime.dayOfMonth)
    }
}
