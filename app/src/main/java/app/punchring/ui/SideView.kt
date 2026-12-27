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
import app.punchring.model.Mount
import app.punchring.model.Prefs
import app.punchring.model.RingState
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
    private var sides = Span(0f, 0f)
    private var room = Span(0f, 0f)
    private var under = 0f
    private var tight = 0f
    private var up = false

    /** 보이는 것 하나: 들어간 아이콘과 글, 그 폭 */
    private class Piece(val label: SideLabel, val icons: List<Drawable>, val text: String, val wide: Float)
    /** 한 자리. [labels] 는 센 것부터, [pieces] 는 자리에 든 것만 보이는 차례로 */
    private inner class Row {
        var labels: List<SideLabel> = emptyList()
        var icons: List<List<Drawable>> = emptyList()
        var pieces: List<Piece> = emptyList()
        var wide = 0f
        var x = 0f
        var y = 0f
        fun put(labels: List<SideLabel>, color: Int) { this.labels = labels; icons = labels.map { l -> l.icons.map { icon(it, color) } } }
    }
    private val left = Row()
    private val right = Row()
    private val below = Row()
    private var clockLast = false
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
    /** 바가 떠 있는 동안은 양옆 글이 바와 겹치니 감춘다 */
    var showSides = true
        set(v) { if (field != v) { field = v; invalidate() } }
    /** 카드가 링 아래를 덮는 동안 */
    var showBelow = true
        set(v) { if (field != v) { field = v; invalidate() } }
    val dropping get() = drop != null
    val hasText get() = showSides && (left.pieces.isNotEmpty() || right.pieces.isNotEmpty()) || showBelow && below.pieces.isNotEmpty()

    /**
     * 링 가운데와, 양옆 글이 비켜 설 반지름 [ring]. 양옆 글은 [sides], 아래 글은 [room] 안에만 놓는다.
     * 아래 글은 링 가운데에서 [under] 떨어져 시작한다. [up] 이면 링이 화면 맨 아래라 아래 글과 아이콘을 링 위에 둔다.
     * [tight] 는 링 가운데에서 화면 위아래 끝까지: 글자를 키워도 양옆 바탕이 그보다 두꺼워지지 않는다.
     */
    internal fun place(cx: Float, cy: Float, ring: Float, sides: Span, room: Span, under: Float = ring, up: Boolean = false, tight: Float = Float.MAX_VALUE) {
        this.cx = cx; this.cy = cy; this.ring = ring; this.sides = sides; this.room = room; this.under = under; this.up = up; this.tight = tight
        lay()
    }

    /** 그려지는 글의 왼쪽 끝과 오른쪽 끝(바탕까지) */
    internal fun spread(): Span {
        val rows = listOf(left, right, below).filter { it.pieces.isNotEmpty() }
        return Span(rows.minOfOrNull { it.x - 6 * d } ?: cx, rows.maxOfOrNull { it.x + it.wide + 6 * d } ?: cx)
    }
    /** 링 가운데에서 아래 글의 끝까지. 아래 글이 없으면 0 */
    fun depth() = if (below.pieces.isEmpty()) 0f else under + 4 * d + 19 * d * scale

    /** 화면 자국 막기: 글자만 1~2px 옮긴다 */
    fun drift(x: Float, y: Float) { if (driftX != x || driftY != y) { driftX = x; driftY = y; invalidate() } }

    /** 이쪽 옆에 글이 하나도 못 들어가나. 아직 고른 것이 없으면 "100%" 가 들어갈지 본다 */
    internal fun crowded(left: Boolean): Boolean {
        val row = if (left) this.left else right
        val free = (if (left) cx - sides.from else sides.to - cx) - ring - 9 * d
        return row.pieces.isEmpty() && (row.labels.isNotEmpty() || free < fill.measureText("100%"))
    }

    /** 설정에서 고른 세 자리의 글과 아이콘을 지금 상태로. [bar] 는 상단바 높이(안 주면 필요할 때만 잰다) */
    fun show(s: RingState, p: Prefs, bar: Float? = null) {
        val (left, right, below) = sideRows(p).map { items -> items.map { sideLabel(context, it, s, p) }.filter { !it.isEmpty } }
        // 상단바보다 큰 글자는 위가 잘린다
        texts(left, right, below, p.textColor, if (p.mount == Mount.CAMERA) p.textSize else min(p.textSize, ((bar ?: barHeight(context)) / d * 0.72f).toInt()), p.textWeight, p.mount == Mount.BAR_END)
    }

    /** 자리마다 센 것부터(모자라면 뒤를 뺀다). [size] 는 dp, [weight] 는 100~900. [clockLast] 면 왼쪽 자리의 첫 것을 링 바로 옆에 둔다 */
    fun texts(left: List<SideLabel>, right: List<SideLabel>, below: List<SideLabel>, color: Int, size: Int = 13, weight: Int = 600, clockLast: Boolean = false) {
        val px = clampSize(size) * d
        if (left == this.left.labels && right == this.right.labels && below == this.below.labels && color == fill.color && px == fill.textSize && weight == this.weight && clockLast == this.clockLast) return
        this.left.put(left, color); this.right.put(right, color); this.below.put(below, color)
        this.weight = weight; this.clockLast = clockLast
        fill.color = color
        fill.textSize = px
        fill.typeface = Typeface.create(Typeface.DEFAULT, weight.coerceIn(1, 1000), false)
        chip = chipColor(color)
        lay()
    }

    private val scale get() = fill.textSize / (13 * d)

    private fun lay() {
        val gap = ring + 9 * d
        val cap = (sideDp(fill.textSize / d) - 17) * d + 1      // 1px 은 0.2 가 창 크기를 올림하던 몫. 없으면 쓰던 긴 글이 한 글자 줄어든다
        fit(left, cx - gap - sides.from, cap)
        fit(right, sides.to - cx - gap, cap)
        (room.to - room.from).let { fit(below, it, it) }
        if (clockLast && left.pieces.size > 1) left.pieces = left.pieces.drop(1) + left.pieces[0]
        left.x = cx - gap - left.wide; right.x = cx + gap
        below.x = (cx - below.wide / 2).coerceIn(room.from, maxOf(room.from, room.to - below.wide))
        left.y = cy; right.y = cy
        below.y = cy + (under + 4 * d + 9.5f * d * scale) * if (up) -1 else 1
        invalidate()
    }

    /** [room] 에 드는 것만 앞에서부터 담는다. 하나는 [cap] 을 안 넘는다 */
    private fun fit(row: Row, room: Float, cap: Float) {
        val out = ArrayList<Piece>()
        var used = 0f
        for ((i, l) in row.labels.withIndex()) {
            val at = if (i == 0) 0f else used + APART * d * scale
            val natural = natural(l)
            // 첫 것은 줄여서라도 보이되, 짧은 글은 자르지 않는다. "68%" 가 "6…" 이 되면 다른 뜻이 된다
            if (room - at < min(natural, cap) && (i > 0 || l.text.isNotEmpty() && natural <= cap)) break
            out += piece(l, row.icons[i], min(cap, room - at)) ?: break
            used = at + out.last().wide
        }
        row.pieces = out; row.wide = used
    }

    private fun natural(l: SideLabel) = (l.icons.size + if (l.link != Link.NONE) 1 else 0) * 19 * d * scale - (if (l.text.isEmpty()) 4 * d * scale else 0f) + fill.measureText(l.text)

    /** 아이콘 하나가 15dp, 틈이 4dp. 글자 크기를 따라 커진다. 자리가 모자라면 뒤의 아이콘을 빼고 글은 줄인다 */
    private fun piece(l: SideLabel, icons: List<Drawable>, room: Float): Piece? {
        if (room <= 0) return null
        val size = 15 * d * scale
        val space = 4 * d * scale
        val shown = min(icons.size, ((room + space) / (size + space)).toInt())
        var used = shown * (size + space)
        if (l.link != Link.NONE) used += size + space
        val text = if (l.text.isEmpty()) "" else TextUtils.ellipsize(l.text, fill, max(0f, room - used), TextUtils.TruncateAt.END).toString()
        if (l.text.length > 1 && text.length < 2) return null
        val wide = if (text.isEmpty()) used - space else used + fill.measureText(text)
        return if (wide <= 0 || wide > room + 1) null else Piece(l, icons.take(shown), text, wide)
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
        c.save(); c.translate(driftX, driftY)
        if (showSides) { row(c, left, tight); row(c, right, tight) }
        // 내려오는 아이콘이 아래 글의 자리를 잠깐 빌린다
        val rest = 1 - (drop?.let(::shown) ?: 0f)
        if (showBelow && rest > 0 && below.pieces.isNotEmpty()) {
            if (rest < 1) c.saveLayerAlpha(null, (rest * 255).toInt()) else c.save()
            row(c, below, Float.MAX_VALUE)
            c.restore()
        }
        c.restore()
        drop?.let { drawDrop(c, it) }
    }

    /** 바탕 하나에 아이콘과 글을 나란히 */
    private fun row(c: Canvas, row: Row, tight: Float) {
        if (row.pieces.isEmpty()) return
        val k = scale
        val size = 15 * d * k
        val space = 4 * d * k
        shape.style = Paint.Style.FILL
        shape.color = chip
        val high = min(9.5f * d * k, tight)
        val y = row.y
        c.drawRoundRect(row.x - 6 * d, y - high, row.x + row.wide + 6 * d, y + high, high, high, shape)
        var start = row.x
        for (p in row.pieces) {
            var x = start
            if (p.label.link != Link.NONE) { drawLink(c, shape, p.label.link, p.label.level, fill.color, x, y, size); x += size + space }
            for (i in p.icons) {
                i.setBounds(x.toInt(), (y - size / 2).toInt(), (x + size).toInt(), (y + size / 2).toInt())
                i.draw(c)
                x += size + space
            }
            c.drawText(p.text, x, y - (fill.ascent() + fill.descent()) / 2, fill)
            start += p.wide + APART * d * k
        }
    }

    private fun moving(x: Drop) = (SystemClock.uptimeMillis() - x.from).let { it < IN_MS || it > DROP_MS - OUT_MS } && ValueAnimator.areAnimatorsEnabled()

    /** 얼마나 내려왔나(0..1) */
    private fun shown(x: Drop): Float {
        val t = (SystemClock.uptimeMillis() - x.from).toFloat()
        return if (!moving(x)) 1f else if (t < IN_MS) 1 - (1 - t / IN_MS).let { it * it * it } else ((DROP_MS - t) / OUT_MS).coerceIn(0f, 1f)
    }

    private fun drawDrop(c: Canvas, x: Drop) {
        val show = shown(x)
        val h = 28 * d
        val size = 17 * d
        val textW = if (x.label.isEmpty()) 0f else note.measureText(x.label) + 5 * d
        val w = if (textW == 0f) h else size + textW + 18 * d
        val y = cy + (ring + 7 * d + h / 2) * (0.45f + 0.55f * show) * if (up) -1 else 1
        val cx = cx.coerceIn(room.from - 6 * d + w / 2, max(room.from - 6 * d + w / 2, room.to + 6 * d - w / 2))   // 화면 끝에서도 안 잘리게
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
        private const val APART = 9        // 나란한 것 사이(dp)
        private const val DROP_MS = 1600L
        private const val IN_MS = 260f
        private const val OUT_MS = 220f
    }
}

/** 뒤 화면이 희든 검든 [color] 글이 읽히게 까는 반대색 바탕 */
internal fun chipColor(color: Int) = if (Color.luminance(color) > 0.18f) 0xA6000000.toInt() else 0xC7FFFFFF.toInt()

/** 와이파이 부채꼴이나 이동통신 막대. 안 닿는 세기는 흐리게. 왼쪽 끝이 [x], 가운데 줄이 [y] */
internal fun drawLink(c: Canvas, paint: Paint, link: Link, level: Int, on: Int, x: Float, y: Float, size: Float) {
    val dim = (on and 0xFFFFFF) or 0x55000000
    paint.style = Paint.Style.FILL
    if (link == Link.WIFI) {
        val mx = x + size / 2
        val my = y + size * 0.34f
        paint.color = if (level > 0) on else dim
        c.drawCircle(mx, my, size * 0.09f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.ROUND; paint.strokeWidth = size * 0.11f
        for (i in 1..3) {
            val r = size * 0.225f * i
            paint.color = if (level > i) on else dim
            c.drawArc(mx - r, my - r, mx + r, my + r, 225f, 90f, false, paint)
        }
    } else for (i in 0..3) {
        val w = size * 0.17f
        val left = x + size * 0.04f + i * size * 0.25f
        paint.color = if (level > i) on else dim
        c.drawRoundRect(left, y + size * (0.12f - 0.17f * i), left + w, y + size * 0.36f, w / 3, w / 3, paint)
    }
}
