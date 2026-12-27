package app.punchring.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import app.punchring.model.Link
import app.punchring.model.Live
import kotlin.math.PI
import kotlin.math.cos

/** 링 그림. 움직이는 모양과 잠깐 하는 움직임만 초당 30장 이하로 돌고, 나머지는 값이 바뀔 때만 다시 그린다. */
class RingView(context: Context) : View(context) {
    private val painter = RingPainter()
    private var cx = 0f
    private var cy = 0f
    private var driftX = 0f
    private var driftY = 0f

    var look: RingLook? = null
        set(v) {
            if (field == v) return
            // 색은 보이던 색에서 새 색으로 번진다
            if (field != null && v != null && field!!.color != v.color && canMove()) { fadeFrom = shownColor(field!!); fadeAt = SystemClock.uptimeMillis() }
            field = v; invalidate(); updateTicker()
        }

    /** 화면이 켜져 있고 절전이 아닐 때만 true. 창 주인이 알려 준다. */
    var lively = true
        set(v) { if (field != v) { field = v; updateTicker() } }

    /** 있으면 배터리 대신 남은 시간만큼 그린다. 울리는 중이면 링 전체가 깜빡인다 */
    var timer: Live.Timer? = null
        set(v) { if (field != v) { field = v; invalidate(); updateTicker(); count.run() } }

    /** 상단바에 놓은 링의 가운데에 쓸 것. 없으면 비운다 */
    private var inside: SideLabel? = null
    private var insideInk = 0
    private var insideIcon: Drawable? = null
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.DEFAULT, 700, false); fontFeatureSettings = "tnum"; textAlign = Paint.Align.CENTER }

    fun inside(label: SideLabel?, color: Int) {
        if (label == inside && color == insideInk) return
        inside = label; insideInk = color
        insideIcon = label?.icons?.firstOrNull()?.let { context.getDrawable(it)!!.mutate().apply { setTint(color) } }
        invalidate()
    }

    private var gauge: Int? = null
    private var shownGauge = 0f
    private val endGauge = Runnable { gauge = null; invalidate() }
    private var fillFrom = -1L
    private var fadeAt = -1L
    private var fadeFrom = 0
    private var ticking = false

    val ticks get() = ticking   // 시험용: 움직이는 중인지

    fun center(x: Float, y: Float) { if (cx != x || cy != y) { cx = x; cy = y; invalidate() } }

    /** 화면 자국 막기: 창은 두고 그림만 1px 옮긴다 */
    fun drift(x: Float, y: Float) { if (driftX != x || driftY != y) { driftX = x; driftY = y; invalidate() } }

    fun gauge(percent: Int) {
        if (gauge == null) shownGauge = percent.toFloat()
        gauge = percent
        removeCallbacks(endGauge)
        postDelayed(endGauge, 1500)
        invalidate()
        updateTicker()
    }

    fun chargeStart() {
        if (!canMove()) return
        fillFrom = SystemClock.uptimeMillis()
        updateTicker()
    }

    private fun canMove() = lively && isAttachedToWindow && isShown && windowVisibility == VISIBLE && ValueAnimator.areAnimatorsEnabled()

    private val tick = object : Runnable {
        override fun run() {
            invalidate()
            if (needsMotion()) postDelayed(this, if (busy()) FRAME_MS else look!!.style.pace) else ticking = false
        }
    }

    /** 잠깐 하는 움직임이 남아 있나 */
    private fun busy() = timer?.ringing == true || fillFrom >= 0 || fadeAt >= 0 || gauge.let { it != null && shownGauge != it.toFloat() }

    private fun needsMotion() = canMove() && look != null && (look!!.style.pace > 0 || busy())

    private fun updateTicker() {
        val need = needsMotion()
        if (need == ticking) return
        ticking = need
        removeCallbacks(tick)
        if (need) post(tick) else { fillFrom = -1; fadeAt = -1; invalidate() }
    }

    /** 줄어드는 링은 멈춘 모양·절전에서도 준다. 한 번에 1px 이 안 되게 다시 그린다 */
    private val count: Runnable = object : Runnable {
        override fun run() {
            removeCallbacks(this)
            val x = timer ?: return
            if (x.ringing || x.pausedLeft != null || !isShown || !isAttachedToWindow) return
            invalidate()
            postDelayed(this, (x.totalMs / 400).coerceIn(100, 1000))
        }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) { removeCallbacks(endGauge); gauge = null; fillFrom = -1; fadeAt = -1 }
        updateTicker()
        count.run()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(tick); removeCallbacks(endGauge); removeCallbacks(count)
        ticking = false; gauge = null; fillFrom = -1; fadeAt = -1
    }

    private fun shownColor(l: RingLook): Int {
        if (fadeAt < 0) return l.color
        val k = (SystemClock.uptimeMillis() - fadeAt) / FADE_MS
        return if (k >= 1f) l.color else mix(fadeFrom, l.color, k * (2 - k))
    }

    override fun onDraw(c: Canvas) {
        val l = look ?: return
        val x = cx + driftX
        val y = cy + driftY
        val g = gauge
        if (g != null) {
            // 남은 거리의 40%씩 따라간다
            shownGauge = if (!canMove() || kotlin.math.abs(g - shownGauge) < 1) g.toFloat() else shownGauge + (g - shownGauge) * 0.4f
            drawInside(c, x, y, l, Math.round(shownGauge))
            return painter.drawGauge(c, x, y, l, shownGauge / 100f)
        }
        val now = SystemClock.uptimeMillis()
        val time = if (ticking) now % 3_600_000 / 1000f else STILL
        var color = shownColor(l)
        if (fadeAt >= 0 && now - fadeAt >= FADE_MS) fadeAt = -1
        var percent = l.percent
        timer?.let {
            percent = if (it.ringing) 1f else if (it.totalMs <= 0) 0f else (it.left(SystemClock.elapsedRealtime()).toFloat() / it.totalMs).coerceIn(0f, 1f)
            if (it.ringing) color = mix(color, Color.WHITE, if (ticking) 0.4f - 0.4f * cos(now % RING_MS / RING_MS * 2 * PI.toFloat()) else 0.4f)
            else if (it.pausedLeft != null) color = mix(color, PAUSED, 0.55f)
        }
        if (fillFrom >= 0) {
            val t = (now - fillFrom) / FILL_MS
            if (t >= 1f) fillFrom = -1 else { val k = 1 - t; percent *= 1 - k * k * k * k }
        }
        drawInside(c, x, y, l, null)
        painter.draw(c, x, y, l, time, percent, color)
    }

    /** 카메라 구멍이 아니라 뒤가 비치므로 옆 글자와 같은 바탕을 깐다. 게이지가 도는 동안은 숫자도 [gauge] 를 따라간다 */
    private fun drawInside(c: Canvas, x: Float, y: Float, l: RingLook, gauge: Int?) {
        val label = inside ?: return
        ink.style = Paint.Style.FILL; ink.color = chipColor(insideInk)
        c.drawCircle(x, y, l.hole / 2 + l.thick * 0.5f, ink)
        val size = l.hole * 0.64f
        if (label.link != Link.NONE) return drawLink(c, ink, label.link, label.level, insideInk, x - size / 2, y, size)
        insideIcon?.let { it.setBounds((x - size / 2).toInt(), (y - size / 2).toInt(), (x + size / 2).toInt(), (y + size / 2).toInt()); return it.draw(c) }
        val text = gauge?.toString() ?: label.text
        ink.color = insideInk
        ink.textSize = l.hole * if (text.length > 2) 0.46f else 0.62f
        c.drawText(text, x, y - (ink.ascent() + ink.descent()) / 2, ink)
    }

    private companion object {
        const val FRAME_MS = 34L   // 초당 30장 이하
        const val FILL_MS = 1000f
        const val FADE_MS = 420f
        const val RING_MS = 1000f  // 울릴 때 한 번 깜빡이는 시간
        const val STILL = 0.9f     // 멈춘 그림에 쓰는 시각
        const val PAUSED = 0xFF8A919C.toInt()
    }
}
