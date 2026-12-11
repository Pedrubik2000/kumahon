package eu.kanade.tachiyomi.data.track.anilist.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ALOAuth(
    @SerialName("access_token")
    val accessToken: String,
    @SerialName("token_type")
    val tokenType: String,
    val expires: Long,
    @SerialName("expires_in")
    val expiresIn: Long,
)

const val AL_YEAR_MS = 31536000000

fun aloAuthOf(token: String, now: Long = System.currentTimeMillis()) = ALOAuth(token, "Bearer", now + AL_YEAR_MS, AL_YEAR_MS)

fun ALOAuth.isExpired() = System.currentTimeMillis() > expires
