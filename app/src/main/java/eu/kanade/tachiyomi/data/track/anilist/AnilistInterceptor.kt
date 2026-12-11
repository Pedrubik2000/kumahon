package eu.kanade.tachiyomi.data.track.anilist

import chimahon.anilist.AniListToken
import eu.kanade.tachiyomi.data.track.anilist.dto.ALOAuth
import eu.kanade.tachiyomi.data.track.anilist.dto.isExpired
import java.io.IOException

class AnilistInterceptor(val anilist: Anilist, private var token: String?) : AniListToken {

    private var oauth: ALOAuth? = null
        set(value) {
            field = value?.copy(expires = value.expires * 1000 - 60 * 1000)
        }

    override fun get(): String? {
        if (token.isNullOrEmpty()) return null
        if (oauth == null) {
            oauth = anilist.loadOAuth()
        }
        if (oauth!!.isExpired()) {
            anilist.logout()
            anilist.markExpired()
            throw IOException("Token expired")
        }
        return oauth!!.accessToken
    }

    fun setAuth(oauth: ALOAuth?) {
        token = oauth?.accessToken
        this.oauth = oauth
        anilist.saveOAuth(oauth)
    }
}
