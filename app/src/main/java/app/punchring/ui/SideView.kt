package app.punchring.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import app.punchring.model.Link
import kotlin.math.max
import kotlin.math.min

/** 링 양옆 글과, 링 아래로 잠깐 내려오는 아이콘. 누를 수 없는 창에 그린다. */
class SideView(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val fill = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13 * d; typeface = SEMIBOLD; fontFeatureSettings = "tnum" }
    private val note = TextPaint(fill)      // 내려오는 아이콘 옆 글. 옆 글자 크기를 바꿔도 그대로다
    private val shape = Paint(Paint.ANTI_ALIAS_FLAG)

    private var cx = 0f
    private var cy = 0f
    private var ring = 0f
    private var left = SideLabel()
    private var right = SideLabel()
    private var leftIcons: List<Drawable> = emptyList()
    private var rightIcons: List<Drawable> = emptyList()
    private var weight = 600
    private var chip = 0
    private var driftX = 0f
    private var driftY = 0f

    private class Drop(val icon: Int, val off: Boolean, val label: String, val from: Long)
    private var drop: Drop? = null
    private val frame = object : Runnable {
        override fun run() {
            val x = drop ?: return
            if (SystemClock.uptimeMillis() - x.from >= DROP_MS) { drop = null; onDropEnd?.invoke() }
            invalidate()
            if (drop != null) postDelayed(this, if (moving(x)) 34 else 120)
        }
    }

    var onDropEnd: (() -> Unit)? = null
    /** 바가 떠 있는 동안은 글이 바와 겹치니 감춘다 */
    var showTexts = true
        set(v) { if (field != v) { field = v; invalidate() } }
    val dropping get() = drop != null
    val hasText get() = !left.isEmpty || !right.isEmpty

    fun place(cx: Float, cy: Float, ring: Float) { this.cx = cx; this.cy = cy; this.ring = ring; invalidate() }

    /** 링 가운데에서 더 긴 쪽 글의 끝까지. 창이 이만큼 넓으면 폰에서와 똑같이 보인다 */
    fun reach() = ring + 17 * d + maxOf(span(left), span(right)).coerceAtMost(room())
    /** 아이콘 하나가 15dp, 틈이 4dp. 글자 크기를 따라 커진다 */
    private fun span(l: SideLabel) = (l.icons.size + if (l.link != Link.NONE) 1 else 0) * 19 * fill.textSize / 13 + fill.measureText(l.text)

    /** 화면 자국 막기: 글자만 1~2px 옮긴다 */
    fun drift(x: Float, y: Float) { if (driftX != x || driftY != y) { driftX = x; driftY = y; invalidate() } }

    /** [size] 는 dp, [weight] 는 100~900 */
    fun texts(left: SideLabel, right: SideLabel, color: Int, size: Int = 13, weight: Int = 600) {
        val px = clampSize(size) * d
        if (left == this.left && right == this.right && color == fill.color && px == fill.textSize && weight == this.weight) return
        this.left = left; this.right = right; this.weight = weight
        leftIcons = left.icons.map { icon(it, color) }; rightIcons = right.icons.map { icon(it, color) }
        fill.color = color
        fill.textSize = px
        fill.typeface = Typeface.create(Typeface.DEFAULT, weight.coerceIn(1, 1000), false)
        // 뒤 화면이 희든 검든 읽히게 반대색 바탕을 깐다
        chip = if (Color.luminance(color) > 0.18f) 0xA6000000.toInt() else 0xC7FFFFFF.toInt()
        invalidate()
    }

    private fun icon(id: Int, color: Int) = context.getDrawable(id)!!.mutate().apply { setTint(color) }

    /** [off] 면 아이콘에 빗금. [label] 이 있으면 아이콘 옆에 쓴다(충전 와트). */
    fun drop(icon: Int, off: Boolean = false, label: String = "") {
        drop = Drop(icon, off, label, SystemClock.uptimeMillis())
        removeCallbacks(frame)
        post(frame)
        invalidate()
    }

    fun clearDrop() { drop = null; removeCallbacks(frame) }

    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); clearDrop() }

    override fun onDraw(c: Canvas) {
        if (showTexts) {
            c.save(); c.translate(driftX, driftY)
            val gap = ring + 9 * d
            // 두 칸 모두 화면 끝(창 끝)과 바탕 여백을 넘지 않는다
            side(c, left, leftIcons, min(room(), cx - gap - 8 * d), cx - gap, true)
            side(c, right, rightIcons, min(room(), width - cx - gap - 8 * d), cx + gap, false)
            c.restore()
        }
        drop?.let { drawDrop(c, it) }
    }

    private fun room() = (sideDp(fill.textSize / d) - 16) * d

    /** 아이콘과 글 한 줄. [toLeft] 면 [edge] 에서 왼쪽으로 놓는다. 자리가 모자라면 뒤의 아이콘을 빼고 글은 줄인다 */
    private fun side(c: Canvas, l: SideLabel, icons: List<Drawable>, room: Float, edge: Float, toLeft: Boolean) {
        if (l.isEmpty || room <= 0) return
        val k = fill.textSize / (13 * d)
        val size = 15 * d * k
        val space = 4 * d * k
        val shown = min(icons.size, ((room + space) / (size + space)).toInt())
        var used = shown * (size + space)
        if (l.link != Link.NONE) used += size + space
        val text = if (l.text.isEmpty()) "" else TextUtils.ellipsize(l.text, fill, max(0f, room - used), TextUtils.TruncateAt.END).toString()
        val wide = if (text.isEmpty()) used - space else used + fill.measureText(text)
        if (wide <= 0) return
        var x = if (toLeft) edge - wide else edge
        shape.style = Paint.Style.FILL
        shape.color = chip
        val high = 9.5f * d * k
        c.drawRoundRect(x - 6 * d, cy - high, x + wide + 6 * d, cy + high, high, high, shape)
        if (l.link != Link.NONE) { glyph(c, l, x, size); x += size + space }
        for (i in 0 until shown) {
            icons[i].setBounds(x.toInt(), (cy - size / 2).toInt(), (x + size).toInt(), (cy + size / 2).toInt())
            icons[i].draw(c)
            x += size + space
        }
        c.drawText(text, x, cy - (fill.ascent() + fill.descent()) / 2, fill)
    }

    /** 와이파이 부채꼴이나 이동통신 막대. 안 닿는 세기는 흐리게 */
    private fun glyph(c: Canvas, l: SideLabel, x: Float, size: Float) {
        val on = fill.color
        val dim = (on and 0xFFFFFF) or 0x55000000
        if (l.link == Link.WIFI) {
            val mx = x + size / 2
            val my = cy + size * 0.34f
            shape.color = if (l.level > 0) on else dim
            c.drawCircle(mx, my, size * 0.09f, shape)
            shape.style = Paint.Style.STROKE; shape.strokeCap = Paint.Cap.ROUND; shape.strokeWidth = size * 0.11f
            for (i in 1..3) {
                val r = size * 0.225f * i
                shape.color = if (l.level > i) on else dim
                c.drawArc(mx - r, my - r, mx + r, my + r, 225f, 90f, false, shape)
            }
        } else for (i in 0..3) {
            val w = size * 0.17f
            val left = x + size * 0.04f + i * size * 0.25f
            shape.color = if (l.level > i) on else dim
            c.drawRoundRect(left, cy + size * (0.12f - 0.17f * i), left + w, cy + size * 0.36f, w / 3, w / 3, shape)
        }
    }

    private fun moving(x: Drop) = (SystemClock.uptimeMillis() - x.from).let { it < IN_MS || it > DROP_MS - OUT_MS } && ValueAnimator.areAnimatorsEnabled()

    private fun drawDrop(c: Canvas, x: Drop) {
        val t = (SystemClock.uptimeMillis() - x.from).toFloat()
        val show = if (!moving(x)) 1f else if (t < IN_MS) 1 - (1 - t / IN_MS).let { it * it * it } else ((DROP_MS - t) / OUT_MS).coerceIn(0f, 1f)
        val h = 28 * d
        val size = 17 * d
        val textW = if (x.label.isEmpty()) 0f else note.measureText(x.label) + 5 * d
        val w = if (textW == 0f) h else size + textW + 18 * d
        val y = cy + (ring + 7 * d + h / 2) * (0.45f + 0.55f * show)
        val alpha = (255 * show).toInt()
        shape.style = Paint.Style.FILL
        shape.color = Color.argb((235 * show).toInt(), 14, 16, 19)
        c.drawRoundRect(cx - w / 2, y - h / 2, cx + w / 2, y + h / 2, h / 2, h / 2, shape)
        shape.style = Paint.Style.STROKE; shape.strokeWidth = d * 0.75f
        shape.color = Color.argb((60 * show).toInt(), 255, 255, 255)
        c.drawRoundRect(cx - w / 2, y - h / 2, cx + w / 2, y + h / 2, h / 2, h / 2, shape)
        val ix = if (textW == 0f) cx - size / 2 else cx - w / 2 + 8 * d
        context.getDrawable(x.icon)!!.mutate().apply {
            setTint(if (x.off) 0xFFA6ADB9.toInt() else Color.WHITE)
            this.alpha = alpha
            setBounds(ix.toInt(), (y - size / 2).toInt(), (ix + size).toInt(), (y + size / 2).toInt())
            draw(c)
        }
        if (x.off) {
            shape.strokeCap = Paint.Cap.ROUND
            shape.strokeWidth = 3.4f * d; shape.color = Color.argb(alpha, 14, 16, 19)
            c.drawLine(cx - 7 * d, y - 7 * d, cx + 7 * d, y + 7 * d, shape)
            shape.strokeWidth = 1.6f * d; shape.color = Color.argb(alpha, 236, 238, 242)
            c.drawLine(cx - 7 * d, y - 7 * d, cx + 7 * d, y + 7 * d, shape)
        }
        if (textW > 0) {
            note.color = Color.argb(alpha, 255, 255, 255)
            c.drawText(x.label, ix + size + 5 * d, y - (note.ascent() + note.descent()) / 2, note)
        }
    }

    companion object {
        /** 상단바를 벗어나거나 안 읽힐 만큼은 안 되게 */
        fun clampSize(dp: Int) = dp.coerceIn(8, 24)
        /** 한쪽 글 자리(dp). 글자를 키우면 같이 넓힌다 */
        fun sideDp(size: Float) = 16 + 84 * max(1f, size / 13)
        const val DROP_DP = 42       // 링 아래 아이콘 자리
        private const val DROP_MS = 1600L
        private const val IN_MS = 260f
        private const val OUT_MS = 220f
    }
}
