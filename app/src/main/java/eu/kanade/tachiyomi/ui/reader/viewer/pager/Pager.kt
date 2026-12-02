package eu.kanade.tachiyomi.ui.reader.viewer.pager

import android.content.Context
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.Parcelable
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.Interpolator
import android.widget.Scroller
import androidx.viewpager.widget.DirectionalViewPager
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.viewer.GestureDetectorWithLongTap
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pager implementation that listens for tap and long tap and allows temporarily disabling touch
 * events in order to work with child views that need to disable touch events on this parent. The
 * pager can also be declared to be vertical by creating it with [isHorizontal] to false.
 */
open class Pager(
    context: Context,
    isHorizontal: Boolean = true,
) : DirectionalViewPager(context, isHorizontal) {

    private val horizontal = isHorizontal

    /**
     * Tap listener function to execute when a tap is detected.
     */
    var tapListener: ((MotionEvent) -> Unit)? = null

    /**
     * Long tap listener function to execute when a long tap is detected.
     */
    var longTapListener: ((MotionEvent) -> Boolean)? = null

    // SY -->
    var isRestoring = false

    override fun onRestoreInstanceState(state: Parcelable?) {
        isRestoring = true
        val currentItem = currentItem
        super.onRestoreInstanceState(state)
        setCurrentItem(currentItem, false)
        isRestoring = false
    }
    // SY <--

    /** "off", "flip" or "curl" (curl is drawn as flip until step 2). Set by [PagerConfig]. */
    var pageTurnStyle = "off"
        set(value) {
            if (field == value) return
            field = value
            applyEInkMode()
        }

    private val flipOn get() = pageTurnStyle != "off" && !eInkMode && horizontal

    /** Set by [turn] for the next programmatic turn: it plays the 450 ms ease-in-out curve. */
    private var curveRequested = false
    private var curveActive = false

    /** True when a turn from the page at rest would be drawn as a flip (flip on, horizontal, on a spread). */
    fun canFlipTurn(): Boolean {
        if (!flipOn) return false
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.left == turnFromLeft) return isSpread(c)
        }
        return false
    }

    /** setCurrentItem that uses the flip curve when [canFlipTurn]; a fling or drag keeps the stock settle. */
    fun turn(item: Int, smooth: Boolean) {
        curveRequested = smooth && canFlipTurn()
        setCurrentItem(item, smooth)
        curveRequested = false
    }

    private val easeInOut = AccelerateDecelerateInterpolator()

    private val turnInterpolator = Interpolator { t ->
        if (curveActive) {
            easeInOut.getInterpolation(t)
        } else {
            val x = t - 1f
            x * x * x * x * x + 1f
        }
    }

    private var defaultScroller: Scroller? = null
    private var defaultTouchSlop: Int? = null
    private var defaultMinimumVelocity: Int? = null
    private var defaultFlingDistance: Int? = null

    var eInkMode = Injekt.get<ReaderPreferences>().eInkMode().get()
        set(value) {
            if (field == value) return
            field = value
            applyEInkMode()
        }

    /**
     * Cached reflection access to DirectionalViewPager's private `mScroller` field.
     * DirectionalViewPager re-declares its own `mScroller` shadow field, separate
     * from ViewPager's, so we use DirectionalViewPager's class explicitly.
     */
    private val scrollerField by lazy {
        runCatching {
            DirectionalViewPager::class.java
                .getDeclaredField("mScroller")
                .apply { isAccessible = true }
        }.getOrNull()
    }

    /**
     * Safety net: in E-Ink mode, force any in-progress scroll to snap instantly.
     * This guarantees no visible scroll animation even if the Scroller override
     * from updatePageScroller() was lost or never applied.
     */
    override fun computeScroll() {
        if (eInkMode) {
            (scrollerField?.get(this) as? Scroller)?.let { scroller ->
                if (!scroller.isFinished) {
                    scrollTo(scroller.finalX, scroller.finalY)
                    scroller.abortAnimation()
                }
            }
        }
        super.computeScroll()
    }

    // region 3D flip of a two-page spread around the spine
    private var turnFromLeft = -1
    private val turnCamera = Camera()
    private val turnMatrix = Matrix()
    private val turnShade = Paint()
    private val turnLeftHalf = RectF()
    private val turnRightHalf = RectF()
    private var stillMirror = false
    private var stillSpine = 0f

    override fun dispatchDraw(canvas: Canvas) {
        if (flipOn && drawSpreadFlip(canvas)) return
        super.dispatchDraw(canvas)
    }

    private fun isSpread(v: View) = (v as? PagerPageHolder)?.item?.second != null

    /** Draws [c] at screen x=0 (canvas is in screen space: origin at scrollX), optionally clipped, un-mirrored. */
    private fun still(canvas: Canvas, c: View, clip: RectF?) {
        canvas.save()
        clip?.let { canvas.clipRect(it) }
        if (stillMirror) canvas.scale(-1f, 1f, stillSpine, 0f)
        canvas.translate(-c.left.toFloat(), 0f)
        drawChild(canvas, c, drawingTime)
        canvas.restore()
    }

    /** Draws the flip when two spreads are on screen; returns false to let the normal slide draw. */
    private fun drawSpreadFlip(canvas: Canvas): Boolean {
        val w = width
        val h = height.toFloat()
        if (w == 0) return false
        var out: View? = null
        var inc: View? = null
        var outDx = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            // at rest exactly one page sits at x=0: it is the page the next turn starts from
            if (abs(c.left - scrollX) < 1) turnFromLeft = c.left
        }
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val dx = c.left - scrollX
            if (abs(dx) >= w) continue
            if (c.left == turnFromLeft) {
                out = c
                outDx = dx
            } else if (inc == null) {
                inc = c
            } else {
                return false
            }
        }
        if (out == null || inc == null || !isSpread(out) || !isSpread(inc)) return false

        val spine = w / 2f
        val theta = (abs(outDx).toFloat() / w).coerceIn(0f, 1f) * 180f
        // content moving right (manga forward): left half lifts and lands right. Moving left: mirror.
        val mir = outDx < 0
        val o = out
        val n = inc

        stillMirror = mir
        stillSpine = spine
        turnLeftHalf.set(0f, 0f, spine, h)
        turnRightHalf.set(spine, 0f, w.toFloat(), h)

        canvas.save()
        canvas.translate(scrollX.toFloat(), 0f) // children are drawn in scrolled space; compose in screen space
        if (mir) canvas.scale(-1f, 1f, spine, 0f)
        // underneath: next spread's left half, current spread's right half
        still(canvas, n, turnLeftHalf)
        still(canvas, o, turnRightHalf)
        val s = sin(Math.toRadians(theta.toDouble())).toFloat()
        turnShade.color = Color.BLACK
        turnShade.alpha = (0.35f * s * 255).toInt()
        val under = if (theta < 90f) 0f else spine
        canvas.drawRect(under, 0f, under + spine, h, turnShade)
        // the leaf: left half of the outgoing spread, its back = right half of the incoming one
        canvas.save()
        turnCamera.save()
        turnCamera.setLocation(0f, 0f, -2f * w / 72f)
        turnCamera.rotateY(theta)
        turnCamera.getMatrix(turnMatrix)
        turnCamera.restore()
        turnMatrix.preTranslate(-spine, -h / 2f)
        turnMatrix.postTranslate(spine, h / 2f)
        canvas.concat(turnMatrix)
        canvas.clipRect(0f, 0f, spine, h)
        if (theta < 90f) {
            still(canvas, o, null)
        } else {
            canvas.save()
            canvas.scale(-1f, 1f, spine, 0f)
            still(canvas, n, null)
            canvas.restore()
        }
        val dark = if (theta < 90f) theta / 90f else (180f - theta) / 90f
        turnShade.alpha = (0.5f * dark * 255).toInt()
        canvas.drawRect(0f, 0f, spine, h, turnShade)
        canvas.restore()
        canvas.restore()
        return true
    }
    // endregion

    /**
     * Gesture listener that implements tap and long tap events.
     */
    private val gestureListener = object : GestureDetectorWithLongTap.Listener() {
        override fun onDown(ev: MotionEvent): Boolean {
            return true
        }

        override fun onSingleTapConfirmed(ev: MotionEvent): Boolean {
            tapListener?.invoke(ev)
            return true
        }

        override fun onLongTapConfirmed(ev: MotionEvent) {
            val listener = longTapListener
            if (listener != null && listener.invoke(ev)) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
    }

    /**
     * Gesture detector which handles motion events.
     */
    private val gestureDetector = GestureDetectorWithLongTap(context, gestureListener)

    init {
        applyEInkMode()
    }

    private fun applyEInkMode() {
        updateSwipeThresholds(eInkMode)
        updatePageScroller(eInkMode)
    }

    private fun updatePageScroller(instantScroll: Boolean) {
        try {
            val scroller = DirectionalViewPager::class.java
                .getDeclaredField("mScroller")
                .apply { isAccessible = true }
            defaultScroller = defaultScroller ?: scroller.get(this) as? Scroller
            scroller.set(
                this,
                if (instantScroll) {
                    object : Scroller(context) {
                        override fun startScroll(startX: Int, startY: Int, dx: Int, dy: Int, duration: Int) {
                            super.startScroll(startX, startY, dx, dy, 0)
                        }
                    }
                } else if (flipOn) {
                    // Page turn: ease-in-out, 450 ms for a whole page, shorter for a partial drag release
                    object : Scroller(context, turnInterpolator) {
                        override fun startScroll(startX: Int, startY: Int, dx: Int, dy: Int, duration: Int) {
                            curveActive = curveRequested
                            val ms = if (curveActive) {
                                (450f * abs(dx) / width.coerceAtLeast(1)).roundToInt().coerceIn(120, 450)
                            } else {
                                duration
                            }
                            super.startScroll(startX, startY, dx, dy, ms)
                        }
                    }
                } else {
                    defaultScroller ?: Scroller(context)
                },
            )
        } catch (_: Exception) {}
    }

    private fun updateSwipeThresholds(reduceThresholds: Boolean) {
        try {
            val density = resources.displayMetrics.density
            val ctx = context
            val clazz = DirectionalViewPager::class.java
            val touchSlop = clazz.getDeclaredField("mTouchSlop").apply { isAccessible = true }
            defaultTouchSlop = defaultTouchSlop ?: touchSlop.getInt(this)
            val minVel = clazz.getDeclaredField("mMinimumVelocity").apply { isAccessible = true }
            defaultMinimumVelocity = defaultMinimumVelocity ?: minVel.getInt(this)
            val flingDist = clazz.getDeclaredField("mFlingDistance").apply { isAccessible = true }
            defaultFlingDistance = defaultFlingDistance ?: flingDist.getInt(this)

            if (reduceThresholds) {
                touchSlop.setInt(this, ViewConfiguration.get(ctx).scaledTouchSlop / 2)
                minVel.setInt(this, (75 * density).toInt())
                flingDist.setInt(this, (4 * density).toInt())
            } else {
                touchSlop.setInt(this, defaultTouchSlop ?: ViewConfiguration.get(ctx).scaledTouchSlop)
                minVel.setInt(this, defaultMinimumVelocity ?: minVel.getInt(this))
                flingDist.setInt(this, defaultFlingDistance ?: flingDist.getInt(this))
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Whether the gesture detector is currently enabled.
     */
    private var isGestureDetectorEnabled = true

    /**
     * Dispatches a touch event.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(ev)
        if (isGestureDetectorEnabled) {
            gestureDetector.onTouchEvent(ev)
        }
        return handled
    }

    /**
     * Whether the given [ev] should be intercepted. Only used to prevent crashes when child
     * views manipulate [requestDisallowInterceptTouchEvent].
     */
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        return try {
            super.onInterceptTouchEvent(ev)
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    /**
     * Handles a touch event. Only used to prevent crashes when child views manipulate
     * [requestDisallowInterceptTouchEvent].
     */
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        return try {
            super.onTouchEvent(ev)
        } catch (e: NullPointerException) {
            false
        } catch (e: IndexOutOfBoundsException) {
            false
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    /**
     * Executes the given key event when this pager has focus. Just do nothing because the reader
     * already dispatches key events to the viewer and has more control than this method.
     */
    override fun executeKeyEvent(event: KeyEvent): Boolean {
        // Disable viewpager's default key event handling
        return false
    }

    /**
     * Enables or disables the gesture detector.
     */
    fun setGestureDetectorEnabled(enabled: Boolean) {
        isGestureDetectorEnabled = enabled
    }
}
