package eu.kanade.tachiyomi.source.online.all

import eu.kanade.tachiyomi.data.download.RealDebridImportJob
import eu.kanade.tachiyomi.source.model.SManga

/** A built-in source whose chapter urls are hoster links or magnets, imported through [RealDebridImportJob]. */
interface RealDebridSource {
    /** A post's archives in chapter order with every hoster link; null = one link per chapter, read the chapters. */
    suspend fun files(post: SManga): List<PostFile>? = null

    companion object {
    }
}
