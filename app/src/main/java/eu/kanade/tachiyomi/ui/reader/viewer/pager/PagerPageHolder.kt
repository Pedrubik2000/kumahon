package eu.kanade.tachiyomi.ui.reader.viewer.pager

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import android.view.LayoutInflater
import android.webkit.WebView
import androidx.annotation.ColorInt
import androidx.core.view.isVisible
import chimahon.DictionaryRepository
import chimahon.MediaInfo
import chimahon.ocr.overlayBlocks
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.tachiyomi.databinding.ReaderErrorBinding
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.InsertPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.viewer.OcrCoordinateMapper
import eu.kanade.tachiyomi.ui.reader.viewer.OcrTextBlock
import eu.kanade.tachiyomi.ui.reader.viewer.PageUpscaler
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderPageImageView
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderProgressIndicator
import eu.kanade.tachiyomi.ui.webview.WebViewActivity
import eu.kanade.tachiyomi.widget.ViewPagerAdapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import okio.Buffer
import okio.BufferedSource
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import tachiyomi.decoder.ImageDecoder
import tachiyomi.i18n.MR
import kotlin.math.max

/**
 * View of the ViewPager that contains a page of a chapter.
 */
@SuppressLint("ViewConstructor")
class PagerPageHolder(
    readerThemedContext: Context,
    val viewer: PagerViewer,
    val page: ReaderPage,
    private var extraPage: ReaderPage? = null,
    // KMK -->
    @ColorInt private val seedColor: Int? = null,
    // KMK <--
) : ReaderPageImageView(readerThemedContext), ViewPagerAdapter.PositionableView {

    /**
     * Item that identifies this view. Needed by the adapter to not recreate views.
     */
    override val item
        get() = page to extraPage

    /**
     * Loading progress bar to indicate the current progress.
     */
    private var progressIndicator: ReaderProgressIndicator? = null // = ReaderProgressIndicator(readerThemedContext)

    /**
     * Error layout to show when the image fails to load.
     */
    private var errorLayout: ReaderErrorBinding? = null

    private val scope = MainScope()

    /**
     * Job for loading the page and processing changes to the page's status.
     */
    private var loadJob: Job? = null
    private var ocrLoadJob: Job? = null
    private var ocrUpdateJob: Job? = null

    // Dimensions recorded at merge-time so the OCR mapper can compute offsets correctly.
    // Only valid when extraPage != null and the merge succeeded (not fullPage / isolatedPage).
    private var mergedPage1W: Int = 0
    private var mergedPage1H: Int = 0
    private var mergedPage2W: Int = 0
    private var mergedPage2H: Int = 0
    private var mergedCenterMargin: Int = 0
    private var mergedIsLTR: Boolean = true
    private var mergedCrop1: android.graphics.RectF? = null
    private var mergedCrop2: android.graphics.RectF? = null

    /**
     * Job for loading the page.
     */
    private var extraLoadJob: Job? = null

    /**
     * Detected crop rect for the image currently displayed.
     * Calculated during `setImage` if `imageCropBorders` is enabled.
     */
    private var pageCropRect: android.graphics.RectF? = null

    // Dimensions recorded when handleWideImage adds a center margin to a single wide image.
    private var wideImageWidth: Int = 0
    private var wideCenterPadding: Int = 0

    init {
        if (isOpeningSpread()) eu.kanade.tachiyomi.util.KumahonTiming.readerStep("opening spread's view made")
        // KMK: Dual page loading
        loadJob = scope.launch { loadPageAndProcessStatus(1) }
        extraLoadJob = scope.launch { loadPageAndProcessStatus(2) }

        onShowOcrPopup = { lookupString, fullText, charOffset, anchorX, anchorY, anchorWidth, anchorHeight, isVertical, mediaInfo, block ->
            val sourcePage = block?.let { getPageForBlock(it) } ?: page
            viewer.onShowOcrPopup?.invoke(lookupString, fullText, charOffset, anchorX, anchorY, anchorWidth, anchorHeight, isVertical, mediaInfo, sourcePage)
        }
        onShowOcrSelectionPanel = { text, anchorX, anchorY, anchorWidth, anchorHeight, block ->
            val onPage = getPageForBlock(block)
            viewer.onShowOcrSelectionPanel?.invoke(
                text, anchorX, anchorY, anchorWidth, anchorHeight,
                onPage, if (onPage === page) extraPage else page,
            )
        }
        onDismissOcrPopup = {
            viewer.onDismissOcrPopup?.invoke()
        }
    }

    /**
     * Called when this view is detached from the window. Unsubscribes any active subscription.
     */
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        eu.kanade.tachiyomi.util.KumahonTiming.pageGone(page.index)
        loadJob?.cancel()
        loadJob = null
        extraLoadJob?.cancel()
        extraLoadJob = null
        aheadJob?.cancel()
        aheadJob = null
        // Chimahon: Cancel OCR jobs
        ocrLoadJob?.cancel()
        ocrLoadJob = null
        ocrUpdateJob?.cancel()
        ocrUpdateJob = null
        clearOcr()
    }

    private fun initProgressIndicator() {
        if (progressIndicator == null) {
            progressIndicator = ReaderProgressIndicator(
                context = context,
                // KMK -->
                seedColor = seedColor,
                // KMK <--
            )
            addView(progressIndicator)
        }
    }

    /**
     * Loads the page and processes changes to the page's status.
     *
     * Returns immediately if the page has no PageLoader.
     * Otherwise, this function does not return. It will continue to process status changes until
     * the Job is cancelled.
     */
    private suspend fun loadPageAndProcessStatus(pageIndex: Int) {
        // SY -->
        val page = if (pageIndex == 1) page else extraPage
        page ?: return
        // SY <--
        val loader = page.chapter.pageLoader ?: return
        supervisorScope {
            launchIO {
                loader.loadPage(page)
            }
            page.statusFlow.collectLatest { state ->
                when (state) {
                    Page.State.Queue -> setQueued()
                    Page.State.LoadPage -> setLoading()
                    Page.State.DownloadImage -> {
                        setDownloading()
                        page.progressFlow.collectLatest { value ->
                            progressIndicator?.setProgress(value)
                        }
                    }
                    // Only the first page's job builds the image (after the extra page is ready): both jobs calling
                    // setImage() merged every pair twice in parallel, so the neighbour was late at the turn.
                    // Keeps watching the extra page: Error draws page 1 alone (ponytail: the shared error layout is then
                    // removed, so page 2's error/retry isn't shown; reopening the chapter retries it),
                    // a later Ready (retry, stale Error reset by the loader) merges the pair.
                    Page.State.Ready -> if (pageIndex == 1) {
                        val extra = extraPage
                        if (extra == null) {
                            setImage()
                        } else {
                            // Bounded wait: if the extra page never gets Ready/Error, show page 1 alone (a later Ready still merges)
                            initProgressIndicator()
                            progressIndicator?.show() // page 1 may have been Ready at once: no spinner yet
                            if (withTimeoutOrNull(EXTRA_WAIT_MS) { extra.statusFlow.first { it is Page.State.Ready || it is Page.State.Error } } == null) {
                                Log.w("KumahonLag", "extra page ${extra.index} not ready after ${EXTRA_WAIT_MS}ms, showing page ${page.index} alone")
                                setImage()
                            }
                            extra.statusFlow.collectLatest {
                                if (it is Page.State.Ready || it is Page.State.Error) setImage()
                            }
                        }
                    }
                    is Page.State.Error -> setError(state.error)
                }
            }
        }
    }

    /**
     * Called when the page is queued.
     */
    private fun setQueued() {
        initProgressIndicator()
        progressIndicator?.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is loading.
     */
    private fun setLoading() {
        initProgressIndicator()
        progressIndicator?.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is downloading.
     */
    private fun setDownloading() {
        initProgressIndicator()
        progressIndicator?.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is ready.
     */
    private suspend fun setImage(reload: Boolean = false) = imageMutex.withLock { setImageNow(reload) }

    /** One at a time ([imageMutex]): two runs in parallel left the older picture and the other run's margins. */
    private suspend fun setImageNow(reload: Boolean) {
        // spinner stays up while decoding/merging (it may not exist yet when the page was Ready at once)
        // not for a reload: the page is on screen and stays there if the reload fails
        if (!reload) {
            initProgressIndicator()
            progressIndicator?.show()
            // opening a volume: the spread it opens on decodes alone first (5 in parallel took ~1 s instead of ~0.3 s)
            if (!viewer.firstShown.isCompleted && !isOpeningSpread()) withTimeoutOrNull(1_500) { viewer.firstShown.await() }
            if (extraPage == null) {
                progressIndicator?.setProgress(0)
            } else {
                progressIndicator?.setProgress(95)
            }
        }

        val streamFn = page.stream ?: run {
            logcat(LogPriority.ERROR) { "Page ${page.index} is Ready but has no stream" }
            setError(IllegalStateException("Page ${page.index} has no image stream"))
            return
        }
        // only a Ready extra page: an Error one may hold a stale stream whose file is gone, which would fail page 1 too
        val streamFn2 = extraPage?.takeIf { it.status is Page.State.Ready }?.stream

        try {
            val tSet = SystemClock.elapsedRealtime()
            eu.kanade.tachiyomi.util.KumahonTiming.readerStep("page ${page.index + 1} decode starts")
            val (source, isAnimated, background) = withIOContext {
                streamFn().buffered(16).use { source ->
                    // SY -->
                    if (extraPage != null) {
                        streamFn2?.invoke()
                            ?.buffered(16)
                    } else {
                        null
                    }.use { source2 ->
                        val itemSource = if (viewer.config.dualPageSplit) {
                            process(item.first, PageUpscaler.maybe(context, Buffer().readFrom(source), page.index, page.chapter.pages, reloadSharper))
                        } else {
                            val (first, second) = PageUpscaler.pair(
                                context, Buffer().readFrom(source), source2?.let { Buffer().readFrom(it) },
                                page.index, extraPage?.index ?: page.index, page.chapter.pages,
                                (extraPage ?: page).chapter.pages, reloadSharper,
                            )
                            mergePages(first, second)
                        }
                        // SY <--
                        eu.kanade.tachiyomi.util.KumahonTiming.readerStep("page ${page.index + 1} read + sharper check")
                        val isAnimated = ImageUtil.isAnimatedAndSupported(itemSource)
                        val background = if (!isAnimated && viewer.config.automaticBackground) {
                            ImageUtil.chooseBackground(context, itemSource.peek())
                        } else {
                            null
                        }

                        val cropRect = if (!isAnimated && viewer.config.imageCropBorders) {
                            OcrCoordinateMapper.detectCropRect(itemSource)
                        } else {
                            null
                        }

                        Triple(itemSource, isAnimated, background).also { pageCropRect = cropRect }
                    }
                }
            }
            eu.kanade.tachiyomi.util.KumahonTiming.readerStep("page ${page.index + 1} decoded (sharper/crop/background)")
            Log.i("KumahonLag", "setImage page=${page.index} extra=${extraPage?.index} ready after ${SystemClock.elapsedRealtime() - tSet}ms x=$left")
            if (!reload) {
                aheadJob?.cancel()
                // after the opening spread is on screen: its decode must not share the CPU with the look-ahead
                aheadJob = scope.launch { withTimeoutOrNull(1_500) { viewer.firstShown.await() }; withIOContext { sharperAhead() } }
            }
            // a page or joined spread: decoded here, on this IO thread, and handed over as a picture (the view decoding
            // the JPEG itself took ~320 ms a spread, 100-220 ms a page). Not with crop borders (the view crops while decoding).
            val ready = if (!isAnimated && !viewer.config.imageCropBorders) {
                withIOContext {
                    val t0 = SystemClock.elapsedRealtime()
                    runCatching {
                        BitmapFactory.decodeStream(
                            source.peek().inputStream(), null,
                            BitmapFactory.Options().apply {
                                inPreferredConfig = if (ImageUtil.canUseHardwareBitmap(source)) android.graphics.Bitmap.Config.HARDWARE else android.graphics.Bitmap.Config.ARGB_8888
                            },
                        )
                    }.getOrNull().also { Log.i("KumahonLag", "spread page=${page.index} decoded to a picture in ${SystemClock.elapsedRealtime() - t0}ms ok=${it != null}") }
                }
            } else {
                null
            }
            withUIContext {
                val config = Config(
                        zoomDuration = viewer.config.doubleTapAnimDuration,
                        minimumScaleType = viewer.config.imageScaleType,
                        cropBorders = viewer.config.imageCropBorders,
                        zoomStartPosition = viewer.config.imageZoomType,
                        landscapeZoom = viewer.config.landscapeZoom,
                        // KMK -->
                        disableZoomIn = viewer.config.disableZoomIn,
                        doubleTapZoom = viewer.config.doubleTapZoom,
                        landscapeZoomScaleType = viewer.config.landscapeZoomScaleType,
                        // KMK <--
                        eInkMode = viewer.config.eInkMode,
                    )
                if (ready != null) setImage(android.graphics.drawable.BitmapDrawable(resources, ready), config) else setImage(source, isAnimated, config)
                if (!isAnimated) {
                    pageBackground = background
                }
                removeErrorLayout()
            }
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e)
            // a failed reload for the sharper page must not put an error over the page that is shown
            if (!reload) {
                withUIContext {
                    setError(e)
                }
            }
        }
    }

    private val imageMutex = Mutex()

    private var aheadJob: Job? = null

    /** The sharper version of this page was made in the background: load the page again (PageUpscaler). */
    internal val reloadSharper: () -> Unit = {
        scope.launch { if (isAttachedToWindow && page.status is Page.State.Ready) setImage(reload = true) }
    }

    /** The next pages of the volume are redrawn while this one is read (PageUpscaler). */
    private suspend fun sharperAhead() {
        if (!PageUpscaler.enabled) return
        val pages = page.chapter.pages ?: return
        val from = (extraPage ?: page).index + 1
        val next = (from until minOf(from + 4, pages.size)).mapNotNull { i ->
            if (!PageUpscaler.firstAsk("${page.chapter.chapter.id}/$i")) return@mapNotNull null
            // the loader makes the following pages Ready a moment after this one: seen on the tablet, pages
            // checked at once were not ready and nothing was prepared
            withTimeoutOrNull(10_000) { pages[i].statusFlow.first { it is Page.State.Ready } } ?: return@mapNotNull null
            pages[i].stream?.let { open -> runCatching { open().use { Buffer().readFrom(it) } }.getOrNull() }?.let { i to it }
        }
        if (isAttachedToWindow) PageUpscaler.prepare(context, next, pages)
    }

    private fun process(page: ReaderPage, imageSource: BufferedSource): BufferedSource {
        if (viewer.config.dualPageRotateToFit) {
            return rotateDualPage(imageSource)
        }

        if (!viewer.config.dualPageSplit) {
            return imageSource
        }

        if (page is InsertPage) {
            return splitInHalf(imageSource)
        }

        val isDoublePage = ImageUtil.isWideImage(imageSource)
        if (!isDoublePage) {
            return imageSource
        }

        onPageSplit(page)

        return splitInHalf(imageSource)
    }

    private fun rotateDualPage(imageSource: BufferedSource): BufferedSource {
        val isDoublePage = ImageUtil.isWideImage(imageSource)
        return if (isDoublePage) {
            val rotation = if (viewer.config.dualPageRotateToFitInvert) -90f else 90f
            ImageUtil.rotateImage(imageSource, rotation)
        } else {
            imageSource
        }
    }

    private fun mergePages(imageSource: BufferedSource, imageSource2: BufferedSource?): BufferedSource {
        // Handle adding a center margin to wide images if requested
        if (imageSource2 == null) {
            return handleWideImage(imageSource)
        }

        if (page.fullPage) return imageSource
        if (ImageUtil.isAnimatedAndSupported(imageSource)) {
            page.fullPage = true
            splitDoublePages()
            return imageSource
        } else if (ImageUtil.isAnimatedAndSupported(imageSource2)) {
            page.isolatedPage = true
            extraPage?.fullPage = true
            splitDoublePages()
            return imageSource
        }

        val isLTR = (viewer !is R2LPagerViewer) xor viewer.config.invertDoublePages
        // Sizes of both source images catch a page whose file changed (re-download, data saver off).
        val cacheKey = page.chapter.chapter.id?.let { chapterId ->
            MergeKey(
                chapterId, page.index, extraPage?.index ?: -1, imageSource.buffer.size, imageSource2.buffer.size,
                isLTR, this.height, viewer.config.centerMarginType, viewer.config.imageCropBorders,
                viewer.config.pageCanvasColor, 2,
            )
        }
        cacheKey?.let { k -> mergeCache[k] ?: MergeDiskCache.get(context, k)?.also { mergeCache.put(k, it) } }?.let { hit ->
            Log.i("KumahonLag", "merge cache HIT $cacheKey")
            imageSource.close()
            imageSource2.close()
            mergedPage1W = hit.w1
            mergedPage1H = hit.h1
            mergedPage2W = hit.w2
            mergedPage2H = hit.h2
            mergedCenterMargin = hit.centerMargin
            mergedIsLTR = isLTR
            mergedCrop1 = hit.crop1
            mergedCrop2 = hit.crop2
            return Buffer().write(hit.bytes)
        }
        val tStart = SystemClock.elapsedRealtime()

        // Bounds-only wide check so a wide first page is not fully decoded just to read its size
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(imageSource.peek().inputStream(), null, bounds)
        if (bounds.outWidth > 0 && bounds.outHeight < bounds.outWidth) {
            imageSource2.close()
            page.fullPage = true
            splitDoublePages()
            return imageSource
        }

        val rawCrop1 = if (viewer.config.imageCropBorders) OcrCoordinateMapper.detectCropRect(imageSource) else null
        val rawCrop2 = if (viewer.config.imageCropBorders) OcrCoordinateMapper.detectCropRect(imageSource2) else null

        val imageBitmap = decodeImage(imageSource)
        if (imageBitmap == null) {
            imageSource2.close()
            page.fullPage = true
            splitDoublePages()
            logcat(LogPriority.ERROR) { "Cannot combine pages" }
            return imageSource
        }

        scope.launch { progressIndicator?.setProgress(96) }
        if (imageBitmap.height < imageBitmap.width) {
            imageSource2.close()
            page.fullPage = true
            splitDoublePages()
            return imageSource
        }

        val imageBitmap2 = decodeImage(imageSource2)
        if (imageBitmap2 == null) {
            imageSource2.close()
            extraPage?.fullPage = true
            page.isolatedPage = true
            splitDoublePages()
            logcat(LogPriority.ERROR) { "Cannot combine pages" }
            return imageSource
        }

        scope.launch { progressIndicator?.setProgress(97) }
        if (imageBitmap2.height < imageBitmap2.width) {
            imageSource2.close()
            extraPage?.fullPage = true
            page.isolatedPage = true
            splitDoublePages()
            return imageSource
        }

        val (crop1, crop2) = if (rawCrop1 != null || rawCrop2 != null) {
            val top = minOf(rawCrop1?.top ?: 0f, rawCrop2?.top ?: 0f)
            val bottom = maxOf(rawCrop1?.bottom ?: 1f, rawCrop2?.bottom ?: 1f)
            android.graphics.RectF(rawCrop1?.left ?: 0f, top, rawCrop1?.right ?: 1f, bottom) to
                android.graphics.RectF(rawCrop2?.left ?: 0f, top, rawCrop2?.right ?: 1f, bottom)
        } else {
            null to null
        }
        val bitmap1 = cropTo(imageBitmap, crop1)
        val bitmap2 = cropTo(imageBitmap2, crop2)
        mergedCrop1 = crop1
        mergedCrop2 = crop2

        val tDecoded = SystemClock.elapsedRealtime()
        val centerMargin = calculateCenterMargin(bitmap1.height, bitmap2.height)

        // Store dimensions for the OCR mapper
        mergedPage1W = bitmap1.width
        mergedPage1H = bitmap1.height
        mergedPage2W = bitmap2.width
        mergedPage2H = bitmap2.height
        mergedCenterMargin = centerMargin
        mergedIsLTR = isLTR

        imageSource.close()
        imageSource2.close()

        val merged = ImageUtil.mergeBitmaps(
            bitmap1, bitmap2, isLTR, centerMargin, viewer.config.pageCanvasColor, MERGE_JPEG_QUALITY,
        ) {
            updateProgress(it)
        }
        if (cacheKey != null) {
            val bytes = merged.peek().readByteArray()
            val result = MergeResult(bytes, bitmap1.width, bitmap1.height, bitmap2.width, bitmap2.height, centerMargin, crop1, crop2)
            mergeCache.put(cacheKey, result)
            MergeDiskCache.put(context, cacheKey, result)
        }
        Log.i(
            "KumahonLag",
            "merge cache MISS $cacheKey decode=${tDecoded - tStart}ms merge+encode=${SystemClock.elapsedRealtime() - tDecoded}ms",
        )
        return merged
    }

    private data class MergeKey(
        val chapterId: Long,
        val page: Int,
        val extraPage: Int,
        val size1: Long,
        val size2: Long,
        val isLTR: Boolean,
        val viewHeight: Int,
        val centerMarginType: Int,
        val cropBorders: Boolean,
        val canvasColor: Int,
        val format: Int,
    )

    private class MergeResult(
        val bytes: ByteArray, val w1: Int, val h1: Int, val w2: Int, val h2: Int, val centerMargin: Int,
        val crop1: android.graphics.RectF?, val crop2: android.graphics.RectF?,
    )

    private fun cropTo(bitmap: Bitmap, crop: android.graphics.RectF?): Bitmap {
        if (crop == null) return bitmap
        val x = (crop.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
        val y = (crop.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val w = ((crop.right * bitmap.width).toInt() - x).coerceIn(1, bitmap.width - x)
        val h = ((crop.bottom * bitmap.height).toInt() - y).coerceIn(1, bitmap.height - y)
        if (x == 0 && y == 0 && w == bitmap.width && h == bitmap.height) return bitmap
        return Bitmap.createBitmap(bitmap, x, y, w, h)
    }

    /**
     * Merged spreads on disk (app cache, `merged/`), so a volume reopened after the app was closed opens on a spread it
     * already joined (~0.45 s saved). File = 5 ints (w1 h1 w2 h2 margin) + the JPEG; name = the key's hash.
     */
    private object MergeDiskCache {
        private const val MAX_BYTES = 300L * 1024 * 1024 // ponytail: ~150 spreads; oldest files go first

        private fun file(context: android.content.Context, key: MergeKey) =
            java.io.File(context.cacheDir, "merged/" + java.security.MessageDigest.getInstance("SHA-1")
                .digest(key.toString().toByteArray()).joinToString("") { "%02x".format(it) } + ".bin")

        fun get(context: android.content.Context, key: MergeKey): MergeResult? = runCatching {
            val f = file(context, key)
            if (!f.isFile) return null
            java.io.DataInputStream(f.inputStream().buffered()).use { d ->
                val w1 = d.readInt(); val h1 = d.readInt(); val w2 = d.readInt(); val h2 = d.readInt(); val m = d.readInt()
                val c1 = readRect(d); val c2 = readRect(d)
                MergeResult(d.readBytes(), w1, h1, w2, h2, m, c1, c2)
            }.also { f.setLastModified(System.currentTimeMillis()) }
        }.getOrNull()

        private fun readRect(d: java.io.DataInputStream): android.graphics.RectF? =
            if (d.readBoolean()) android.graphics.RectF(d.readFloat(), d.readFloat(), d.readFloat(), d.readFloat()) else null

        private fun writeRect(d: java.io.DataOutputStream, r: android.graphics.RectF?) {
            d.writeBoolean(r != null)
            if (r != null) { d.writeFloat(r.left); d.writeFloat(r.top); d.writeFloat(r.right); d.writeFloat(r.bottom) }
        }

        fun put(context: android.content.Context, key: MergeKey, r: MergeResult) {
            runCatching {
                val f = file(context, key)
                f.parentFile?.mkdirs()
                val tmp = java.io.File(f.parentFile, f.name + ".tmp")
                java.io.DataOutputStream(tmp.outputStream().buffered()).use { d ->
                    d.writeInt(r.w1); d.writeInt(r.h1); d.writeInt(r.w2); d.writeInt(r.h2); d.writeInt(r.centerMargin)
                    writeRect(d, r.crop1); writeRect(d, r.crop2); d.write(r.bytes)
                }
                tmp.renameTo(f)
                val all = f.parentFile?.listFiles().orEmpty().sortedByDescending { it.lastModified() }
                var total = 0L
                all.forEach { total += it.length(); if (total > MAX_BYTES) it.delete() }
            }
        }
    }

    private companion object {
        const val MERGE_JPEG_QUALITY = 90
        const val EXTRA_WAIT_MS = 10_000L

        // ponytail: 24 MB of merged JPEGs (~4-8 typical pairs) covers turning back and forth; raise if turns re-merge
        val mergeCache = object : LruCache<MergeKey, MergeResult>(24 * 1024 * 1024) {
            override fun sizeOf(key: MergeKey, value: MergeResult) = value.bytes.size
        }
    }

    private fun handleWideImage(imageSource: BufferedSource): BufferedSource {
        // Read image dimensions for the center-margin computation.
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(imageSource.peek().inputStream(), null, opts)
        wideImageWidth = opts.outWidth

        if (
            !ImageUtil.isAnimatedAndSupported(imageSource) &&
            wideImageWidth > opts.outHeight &&
            viewer.config.centerMarginType and PagerConfig.CenterMarginType.WIDE_PAGE_CENTER_MARGIN > 0 &&
            !viewer.config.imageCropBorders
        ) {
            wideCenterPadding = 96 / (max(1, height) / opts.outHeight.coerceAtLeast(1)).coerceAtLeast(1)
            return ImageUtil.addHorizontalCenterMargin(imageSource, height, context)
        }
        wideCenterPadding = 0
        return imageSource
    }

    private fun decodeImage(imageSource: BufferedSource): Bitmap? {
        return try {
            ImageDecoder.newInstance(imageSource.inputStream())?.decode()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Cannot decode image" }
            null
        }
    }

    private fun calculateCenterMargin(height: Int, height2: Int): Int {
        return if (viewer.config.centerMarginType and PagerConfig.CenterMarginType.DOUBLE_PAGE_CENTER_MARGIN > 0 &&
            !viewer.config.imageCropBorders
        ) {
            96 / (this.height.coerceAtLeast(1) / max(height, height2).coerceAtLeast(1)).coerceAtLeast(1)
        } else {
            0
        }
    }

    private fun updateProgress(progress: Int) {
        scope.launch {
            if (progress == 100) {
                progressIndicator?.hide()
            } else {
                progressIndicator?.setProgress(progress)
            }
        }
    }

    private fun splitDoublePages() {
        scope.launch {
            delay(100)
            viewer.splitDoublePages(page)
            if (extraPage?.fullPage == true || page.fullPage) {
                extraPage = null
            }
        }
    }

    private fun splitInHalf(imageSource: BufferedSource): BufferedSource {
        var side = if (page is InsertPage) ImageUtil.Side.LEFT else ImageUtil.Side.RIGHT

        if (viewer.config.dualPageInvert) {
            side = when (side) {
                ImageUtil.Side.RIGHT -> ImageUtil.Side.LEFT
                ImageUtil.Side.LEFT -> ImageUtil.Side.RIGHT
            }
        }

        val sideMargin = if ((viewer.config.centerMarginType and PagerConfig.CenterMarginType.DOUBLE_PAGE_CENTER_MARGIN) >
            0 &&
            viewer.config.doublePages &&
            !viewer.config.imageCropBorders
        ) {
            48
        } else {
            0
        }

        return ImageUtil.splitInHalf(imageSource, side, sideMargin)
    }

    private fun onPageSplit(page: ReaderPage) {
        val newPage = InsertPage(page)
        viewer.onPageSplit(page, newPage)
    }

    /**
     * Called when the page has an error.
     */
    private fun setError(error: Throwable?) {
        progressIndicator?.hide()
        showErrorLayout(error)
    }

    private fun isOpeningSpread(): Boolean = page.chapter.requestedPage.let { it == page.index || it == extraPage?.index }

    override fun onImageLoaded() {
        super.onImageLoaded()
        if (isOpeningSpread()) viewer.firstShown.complete(Unit)
        val timed = eu.kanade.tachiyomi.util.KumahonTiming.pageShown(page.index)
        progressIndicator?.hide()
        ocrOutlineVisible = viewer.activity.viewModel.isOcrOutlineVisible()
        ocrBoxScaleX = viewer.activity.viewModel.getOcrBoxScaleX()
        ocrBoxScaleY = viewer.activity.viewModel.getOcrBoxScaleY()
        ocrBoxOpacity = viewer.activity.viewModel.getOcrBoxOpacity()
        val ocrEnabled = viewer.activity.viewModel.isOcrEnabled()
        this.ocrEnabled = ocrEnabled
        if (!ocrEnabled) {
            clearOcr()
            return
        }

        if (ocrUpdateJob?.isActive != true) {
            ocrUpdateJob = scope.launch {
                viewer.activity.viewModel.ocrUpdates.collect { (chapterId, index) ->
                    val shown = listOfNotNull(page, extraPage).any { it.chapter.chapter.id == chapterId && it.index == index }
                    if (shown && this@PagerPageHolder.ocrEnabled) {
                        ocrLoadJob?.cancel()
                        ocrLoadJob = scope.launch { loadOcrWithTransform() }
                    }
                }
            }
        }
        ocrLoadJob?.cancel()
        val t0 = android.os.SystemClock.elapsedRealtime()
        ocrLoadJob = scope.launch {
            loadOcrWithTransform()
            if (timed) eu.kanade.tachiyomi.util.KumahonTiming.since("OCR boxes page ${page.index + 1}", t0)
        }
    }

    fun applyOcrEnabled(enabled: Boolean) {
        ocrOutlineVisible = viewer.activity.viewModel.isOcrOutlineVisible()
        ocrBoxScaleX = viewer.activity.viewModel.getOcrBoxScaleX()
        ocrBoxScaleY = viewer.activity.viewModel.getOcrBoxScaleY()
        ocrBoxOpacity = viewer.activity.viewModel.getOcrBoxOpacity()
        ocrEnabled = enabled
        if (!enabled) {
            ocrLoadJob?.cancel()
            ocrLoadJob = null
            clearOcr()
            return
        }

        if (ocrBlocks.isEmpty()) {
            ocrLoadJob?.cancel()
            ocrLoadJob = scope.launch {
                loadOcrWithTransform()
            }
        }
    }

    fun applyOcrOutlineVisible(visible: Boolean) {
        ocrOutlineVisible = visible
    }

    fun applyOcrBoxScale(scaleX: Float, scaleY: Float) {
        ocrBoxScaleX = scaleX
        ocrBoxScaleY = scaleY
    }

    fun applyOcrBoxOpacity(opacity: Float) {
        ocrBoxOpacity = opacity
    }

    /**
     * Fetch OCR blocks for the current page(s) and remap coordinates to match the
     * bitmap that is actually displayed (crop / split / merge).
     *
     * Five modes are handled:
     *   1. **Merge** (extraPage != null, merge succeeded): fetch OCR for both pages,
     *      project each page's blocks onto the shared merged canvas.
     *   2. **Rotate** (dualPageRotateToFit, image is wide): transpose xy-coordinates
     *      for a 90-degree rotation (CW or CCW).
     *   3. **Split** (dualPageSplit, page is InsertPage or wide): keep only the half
     *      that is visible and rescale x-coordinates to [0,1].
     *   4. **Center margin** (handleWideImage added a centre gap): shift right-half
     *      x-coordinates to account for the padding.
     *   5. **Crop** (imageCropBorders): read the image stream, detect crop margins with
     *      the same algorithm as ImageDecoder's borders.cpp, and shift OCR blocks.
     *
     * Modes 2+5 and 3+5 can combine (crop applied after rotate/split).
     */
    private suspend fun loadOcrWithTransform() {
        try {
            val viewModel = viewer.activity.viewModel
            val cropBordersEnabled = viewer.config.imageCropBorders
            val dualSplitEnabled = viewer.config.dualPageSplit

            // ── Case 1: Merge mode (two pages combined into one wide bitmap) ────────────
            val ep = extraPage
            if (ep != null && mergedPage1W > 0 && !page.fullPage && !page.isolatedPage) {
                logcat { "OCR merge-mode: page=${page.index} extra=${ep.index}" }
                val rawBlocks1 = viewModel.getOcrBlocks(page).overlayBlocks().let { b -> mergedCrop1?.let { OcrCoordinateMapper.remapToCrop(b, it) } ?: b }
                val rawBlocks2 = viewModel.getOcrBlocks(ep).overlayBlocks().let { b -> mergedCrop2?.let { OcrCoordinateMapper.remapToCrop(b, it) } ?: b }
                var merged = OcrCoordinateMapper.mapToMerged(
                    blocks1 = rawBlocks1,
                    page1W = mergedPage1W,
                    page1H = mergedPage1H,
                    blocks2 = rawBlocks2,
                    page2W = mergedPage2W,
                    page2H = mergedPage2H,
                    isLTR = mergedIsLTR,
                    centerMarginPx = mergedCenterMargin,
                )

                // Apply crop remap if needed
                val cropRect = pageCropRect
                if (cropBordersEnabled && merged.isNotEmpty() && cropRect != null) {
                    merged = OcrCoordinateMapper.remapToCrop(merged, cropRect)
                    logcat { "OCR merge crop-remap done: ${merged.size} blocks" }
                }

                setOcrBlocks(merged)
                return
            }

            // ── Case 2 (+ 3, 4, 5): Split / Rotate / Center-margin / single page ────────
            logcat { "OCR request start: chapter=${page.chapter.chapter.id} page=${page.index}" }
            var blocks = viewModel.getOcrBlocks(page).overlayBlocks()

            // ── Case 2: Rotation remap (dualPageRotateToFit) ─────────────────────────────
            if (viewer.config.dualPageRotateToFit) {
                val streamFn = page.stream
                if (streamFn != null) {
                    val isWide = withIOContext {
                        streamFn().use { ImageUtil.isWideImage(okio.Buffer().readFrom(it)) }
                    }
                    if (isWide) {
                        val clockwise = !viewer.config.dualPageRotateToFitInvert
                        blocks = OcrCoordinateMapper.mapToRotated(blocks, clockwise)
                        logcat { "OCR rotate remap: ${blocks.size} blocks after remap" }
                    }
                }
            }

            // ── Case 3: Split remap (dualPageSplit) ─────────────────────────────────────
            if (dualSplitEnabled && !viewer.config.dualPageRotateToFit) {
                // Only apply when the image was actually split (InsertPage or wide)
                val isSplitPage = page is InsertPage || run {
                    val streamFn = page.stream
                    streamFn != null && withIOContext {
                        streamFn().use { ImageUtil.isWideImage(okio.Buffer().readFrom(it)) }
                    }
                }
                if (isSplitPage) {
                    val keepLeft = (page is InsertPage) // InsertPage = left half in R2L
                        .let { side -> if (viewer.config.dualPageInvert) !side else side }

                    blocks = OcrCoordinateMapper.mapToSplit(blocks, keepLeft)
                    logcat { "OCR split (keepLeft=$keepLeft): ${blocks.size} blocks after remap" }
                }
            }

            // ── Case 4: Center margin remap (single wide image) ─────────────────────────
            if (wideCenterPadding > 0 && wideImageWidth > 0) {
                blocks = OcrCoordinateMapper.mapWithCenterMargin(blocks, wideImageWidth, wideCenterPadding)
                logcat { "OCR center margin remap: ${blocks.size} blocks" }
            }

            // ── Case 5: Crop borders ────────────────────────────────────────────────────
            val cropRect = pageCropRect
            if (cropBordersEnabled && blocks.isNotEmpty() && cropRect != null) {
                blocks = OcrCoordinateMapper.remapToCrop(blocks, cropRect)
                logcat { "OCR crop-remap done: ${blocks.size} blocks" }
            }

            setOcrBlocks(blocks)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e) { "OCR loadOcrWithTransform failed" }
        }
    }

    /**
     * Called when an image fails to decode.
     */
    override fun onImageLoadError(error: Throwable?) {
        super.onImageLoadError(error)
        setError(error)
    }

    /**
     * Called when an image is zoomed in/out.
     */
    override fun onScaleChanged(newScale: Float) {
        super.onScaleChanged(newScale)
        // A page's own zoom-start animation after a jump must not hide the bars (and the "Back to p." pill).
        if (scaleByUser) viewer.activity.hideMenu()
    }

    private fun showErrorLayout(error: Throwable?): ReaderErrorBinding {
        if (errorLayout == null) {
            errorLayout = ReaderErrorBinding.inflate(LayoutInflater.from(context), this, true)
            errorLayout?.actionRetry?.viewer = viewer
            errorLayout?.actionRetry?.setOnClickListener {
                page.chapter.pageLoader?.retryPage(page)
            }
        }

        val imageUrl = page.imageUrl
        errorLayout?.actionOpenInWebView?.isVisible = imageUrl != null
        if (imageUrl != null) {
            if (imageUrl.startsWith("http", true)) {
                errorLayout?.actionOpenInWebView?.viewer = viewer
                errorLayout?.actionOpenInWebView?.setOnClickListener {
                    val sourceId = viewer.activity.viewModel.manga?.source

                    val intent = WebViewActivity.newIntent(context, imageUrl, sourceId)
                    context.startActivity(intent)
                }
            }
        }

        errorLayout?.errorMessage?.text = with(context) { error?.formattedMessage }
            ?: context.stringResource(MR.strings.decode_image_error)

        errorLayout?.root?.isVisible = true
        return errorLayout!!
    }

    /**
     * Removes the decode error layout from the holder, if found.
     */
    private fun removeErrorLayout() {
        errorLayout?.root?.isVisible = false
        errorLayout = null
    }

    private fun getPageForBlock(block: OcrTextBlock): ReaderPage {
        val ep = extraPage ?: return page
        if (mergedPage1W <= 0) return page

        val totalW = (mergedPage1W + mergedCenterMargin + mergedPage2W).toFloat()
        val splitX = (mergedPage1W + mergedCenterMargin / 2f) / totalW

        val isLeft = block.xmin < splitX
        return if (mergedIsLTR) {
            if (isLeft) page else ep
        } else {
            if (isLeft) ep else page
        }
    }
}
