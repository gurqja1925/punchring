package app.punchring.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.text.SpannableString
import android.text.TextUtils
import android.text.style.ImageSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import app.punchring.R
import app.punchring.core.Fact
import app.punchring.model.BarShape
import app.punchring.model.CardPlace
import app.punchring.model.Hub
import app.punchring.model.Knob
import app.punchring.model.Live
import app.punchring.model.LiveButton
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 링 옆 바. 평소엔 링을 감싼 알약, 누르면 카드. 쌓인 알림 목록([openShelf])과 폰 상태([openFacts])도 이 카드로 보인다.
 * 창은 늘 보이는 크기만큼만 쓰고, 자리가 바뀌면 [onWindow] 로 화면 좌표를 알린다.
 */
class BarView(context: Context, private val onWindow: (Rect) -> Unit, private val onLongPress: () -> Unit) : FrameLayout(context) {
    private var cx = 0f
    private var cy = 0f
    private var ring = 0f
    private var screenW = 0
    private var screenH = 0
    private var nav = 0f                        // 화면 맨 아래 시스템 막대의 키
    private var end = 0                         // 링이 놓인 곳: -1 상단바 왼쪽 끝, 1 오른쪽 끝, 0 카메라 둘레
    private var lens: RectF? = null             // 링이 상단바 끝에 있을 때 글이 비켜 갈 카메라
    private var up = false                      // 링이 화면 맨 아래에 있어 카드가 위로 자란다

    private var shape = BarShape.PILL
    private var spot = CardPlace.OVER_RING
    private var short = true
    private var wave = false
    private var bareInk = INK
    private val over get() = spot == CardPlace.OVER_RING
    /** 알약이 자라지 않고 카드가 딴 자리에서 뜨는 동안. 창은 카드만 하다 */
    private val away get() = !over && (expanded || open > 0f)

    private var items: List<Live> = emptyList()
    private var current: Live? = null
    private var shelf: List<Live.Notice>? = null   // 쌓인 알림을 펼쳐 놓았으면 그 목록
    private var listed: List<Any>? = null          // 지금 줄로 만들어 놓은 목록
    private var facts: List<Fact>? = null          // 폰 상태를 펼쳐 놓았으면 그 줄들
    private var readFacts: () -> List<Fact> = { emptyList() }
    /** 거리가 아니라 목록을 펼쳐 놓았나 */
    private val sheet get() = shelf != null || facts != null
    var expanded = false
        private set
    /** 바깥을 눌러 접힌 때. 바깥이 링이었다면 곧이어 오는 링 누름이 다시 펼치지 않게 한다. */
    var outsideAt = 0L
        private set
    val showing get() = current != null || sheet
    /** 알약으로 띄울 거리가 있나 */
    val holding get() = current != null
    /** 카드가 화면의 [top] 에서 [bottom] 까지를 덮고 있나 */
    fun covers(top: Float, bottom: Float) = (expanded || open > 0f) && cardBox.top < bottom && cardBox.bottom > top
    /** 상단바 끝에서는 알약이 시각을 가리므로 알약 안에 쓴다. 카메라 둘레면 빈 글 */
    var clock = ""
        set(v) { if (field != v) { field = v; pillClock.text = v; if (showing) arrange() } }
    /** 화면이 켜져 있고 절전이 아닐 때만 true */
    var lively = true
        set(v) { if (field != v) { field = v; beat.invalidate(); if (!v) settle() } }

    private val window = Rect()
    private val pillBox = RectF()               // 알약이 있을 자리
    private val pill = RectF()                  // 지금 그리는 알약. 자라거나 줄어드는 동안만 pillBox 와 다르고, 없으면 비어 있다
    private val from = RectF()
    private val to = RectF()
    private var grow: ValueAnimator? = null
    /** 띄울 거리가 없어져 알약이 구멍으로 줄어드는 중. 누름은 아래 앱에 보낸다 */
    var leaving = false
        private set
    private var split = false                   // 구멍 양옆에 나눠 놓았나
    private var driftX = 0f
    private var driftY = 0f
    private val cardBox = RectF()
    private var open = 0f                       // 0 알약, 1 카드
    private var anim: ValueAnimator? = null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val clip = Path()
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(dp(5).toFloat(), BlurMaskFilter.Blur.NORMAL) }

    // 알약
    private val pillIcon = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; outlineProvider = round(6) }
    private val pillText = context.text("", 13f, INK, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; fontFeatureSettings = "tnum"; includeFontPadding = false; gravity = Gravity.CENTER_VERTICAL }

    private val pillClock = context.text("", 13f, INK, true).apply { maxLines = 1; fontFeatureSettings = "tnum"; includeFontPadding = false; gravity = Gravity.CENTER_VERTICAL }

    /** 노래가 나오는 동안 오르내리는 막대 넷. 멈추면 낮게 눕는다 */
    private val beat = object : View(context) {
        override fun onDraw(c: Canvas) {
            val on = (current as? Live.Music)?.playing == true
            val move = on && lively && ValueAnimator.areAnimatorsEnabled()
            val t = if (move) SystemClock.uptimeMillis() % 3_600_000 / 1000f else 0.35f
            val w = width / 5.8f
            fill.style = Paint.Style.FILL; fill.color = if (shape == BarShape.BARE) bareInk else INK
            for (i in 0..3) {
                val k = if (on) 0.56f + 0.24f * sin(t * (5.1f + i * 1.3f) + i * 1.9f) + 0.18f * sin(t * (8.3f - i) + i) else 0.2f
                val x = i * w * 1.6f
                c.drawRoundRect(x, height / 2f * (1 - k), x + w, height / 2f * (1 + k), w / 2, w / 2, fill)
            }
            if (move) postInvalidateDelayed(80)   // 안 보이면 onDraw 가 안 불려 저절로 멈춘다
        }
    }

    // 카드
    private val source = context.text("", 13f, INK2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER_VERTICAL }
    private val count = context.text("", 13f, INK2).apply { maxLines = 1; gravity = Gravity.CENTER_VERTICAL or Gravity.END; fontFeatureSettings = "tnum" }
    private val art = ImageView(context).apply { clipToOutline = true; outlineProvider = round(12) }
    private val title = context.text("", 17f, INK, true).apply { ellipsize = TextUtils.TruncateAt.END; fontFeatureSettings = "tnum" }
    private val body = context.text("", 14f, INK2).apply { ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.15f) }
    private val head = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(art, LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(14) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(title); addView(body)
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }
    private val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        progressDrawable = context.getDrawable(R.drawable.bar_progress); max = 1000; minHeight = dp(4); maxHeight = dp(4)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val passed = context.text("", 12f, INK2).apply { fontFeatureSettings = "tnum"; line() }
    private val total = context.text("", 12f, INK2).apply { fontFeatureSettings = "tnum"; line(); maxWidth = dp(170) }
    private val times = LinearLayout(context).apply { addView(passed, LinearLayout.LayoutParams(0, -2, 1f)); addView(total, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) }) }
    private val play = button(R.drawable.ic_pause, R.string.bar_pause, 56, true) { Hub.actions?.togglePlay() }
    private val shuffle = button(R.drawable.ic_ring_shuffle, R.string.bar_shuffle, 48, false) { Hub.actions?.toggleShuffle() }
    private val repeat = button(R.drawable.ic_ring_repeat, R.string.bar_repeat, 48, false) { Hub.actions?.cycleRepeat() }
    private val controls = LinearLayout(context).apply {
        gravity = Gravity.CENTER
        addView(shuffle)
        addView(button(R.drawable.ic_previous, R.string.bar_previous, 48, false) { Hub.actions?.previous() })
        addView(play, LinearLayout.LayoutParams(dp(56), dp(56)))
        addView(button(R.drawable.ic_next, R.string.bar_next, 48, false) { Hub.actions?.next() })
        addView(repeat)
    }
    private val cancel = action(R.string.bar_timer_cancel, false) { Hub.actions?.cancelTimer(); collapse() }
    private val extend = action(R.string.bar_timer_extend, false) { Hub.actions?.extendTimer() }
    private val hold = action(R.string.bar_timer_pause, true) { Hub.actions?.toggleTimer() }
    private val stop = action(R.string.bar_timer_stop, true) { Hub.actions?.silenceTimer(); collapse() }
    private val timerRow = LinearLayout(context).apply {
        for (v in listOf(cancel, extend, hold, stop)) addView(v, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
    }
    private val asks = LinearLayout(context).apply { isBaselineAligned = false }      // 전화와 진행 카드의 단추
    private var asked: Any? = null                // 지금 만들어 놓은 단추
    private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val list = ScrollView(context).apply { addView(rows); overScrollMode = OVER_SCROLL_NEVER; isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(16)) }
    private val card = object : LinearLayout(context) {
        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.addAction(AccessibilityAction.ACTION_DISMISS)
            info.addAction(AccessibilityAction.ACTION_COLLAPSE)
            if (items.size > 1 && !sheet) info.addAction(AccessibilityAction(R.id.action_next, context.getString(R.string.bar_step)))
        }
        override fun performAccessibilityAction(action: Int, args: android.os.Bundle?): Boolean {
            when (action) {
                AccessibilityAction.ACTION_DISMISS.id -> dismiss()
                AccessibilityAction.ACTION_COLLAPSE.id -> collapse()
                R.id.action_next -> step(1)
                else -> return super.performAccessibilityAction(action, args)
            }
            return true
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), 0, dp(18), dp(16))
        addView(head)
        addView(progress, LinearLayout.LayoutParams(-1, dp(4)).apply { topMargin = dp(14) })
        addView(times, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        addView(controls, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        addView(timerRow, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(14); marginStart = -dp(4); marginEnd = -dp(4) })
        addView(asks, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14); marginStart = -dp(4); marginEnd = -dp(4) })
        addView(list, LinearLayout.LayoutParams(-1, -2).apply { marginStart = -dp(8); marginEnd = -dp(8) })   // 줄의 누르는 바탕만큼 넓혀 아이콘이 제목과 나란하게
        setOnClickListener { if (!sheet) current?.let { if (it !is Live.Timer && it !is Live.Recording) Hub.actions?.open(it) }; collapse() }
    }

    init {
        setWillNotDraw(false)
        clipChildren = false
        for (v in listOf(pillIcon, pillText, pillClock, beat, source, count, card)) addView(v, LayoutParams(-2, -2))
        setOnClickListener { if (expanded) collapse() else if (ringing) Hub.actions?.silenceTimer() else expand() }
        setOnLongClickListener { if (!expanded) onLongPress(); !expanded }
    }

    // ── 자리 ──────────────────────────────────────────────

    /** 바 모양과 카드 자리. [short] 면 짧은 알약. [ink] 는 바탕 없는 바의 글자 색 */
    fun dress(shape: BarShape, spot: CardPlace, short: Boolean, wave: Boolean, ink: Int) {
        if (shape == this.shape && spot == this.spot && short == this.short && wave == this.wave && ink == bareInk) return
        this.shape = shape; this.spot = spot; this.short = short; this.wave = wave; bareInk = ink; drawn = null
        if (showing) bind(current)
    }

    /** 화면 자국 막기: 오래 떠 있는 알약의 글과 아이콘만 1px 옮긴다 */
    fun drift(x: Float, y: Float) { driftX = x; driftY = y; ride() }

    /**
     * 링의 가운데·바깥 반지름과 화면 크기, 맨 아래 시스템 막대의 키(px, 화면 좌표).
     * [end] 는 링이 상단바 왼쪽 끝(-1)·오른쪽 끝(1)에 있을 때, [lens] 는 그때 비켜 갈 카메라. [up] 이면 링이 화면 맨 아래다.
     */
    fun place(cx: Float, cy: Float, ring: Float, screenW: Int, screenH: Int, nav: Float, end: Int = 0, lens: RectF? = null, up: Boolean = false) {
        this.cx = cx; this.cy = cy; this.ring = ring; this.screenW = screenW; this.screenH = screenH; this.nav = nav
        this.end = end; this.lens = lens; this.up = up
        settle()
        if (showing) arrange(still = true)
    }

    /** 알약과 카드의 자리를 셈한다. 알약은 지금 모습에서 새 자리로 자라거나 줄고, [still] 이면 바로 바뀐다 */
    private fun arrange(still: Boolean = false) {
        val side = dp(8).toFloat()
        val h = max(ring * 2 + dp(8), dp(30).toFloat())
        val top = max(0f, cy - h / 2)
        val bottom = min(screenH.toFloat(), cy + h / 2)
        val gap = ring + dp(8)
        val roomL = cx - (lens?.takeIf { end > 0 }?.let { it.right + dp(4) } ?: side)
        val roomR = (lens?.takeIf { end < 0 }?.let { it.left - dp(4) } ?: (screenW - side)) - cx
        pillText.maxWidth = Int.MAX_VALUE
        fun fresh() { pillText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); pillText.measure(0, 0) }
        fresh()
        val waving = (wave || short) && current is Live.Music
        val tail = if (waving) dp(16) + dp(7) else 0
        pillClock.measure(0, 0)
        val time = pillClock.measuredWidth.toFloat()
        val lead = if (time > 0) time + dp(8) else 0f          // 링 바로 옆의 시각
        val toLeft = if (end != 0) end > 0 else roomL > roomR
        // 양옆 칸: 링 끝에서 알약 끝까지. 자리가 모자라면 둘 다 같이 좁아진다
        val most = min(dp(CELL).toFloat(), min(roomL, roomR) - ring)
        split = end == 0 && if (short) most >= dp(52) else roomL >= gap + dp(30) && roomR >= gap + dp(56)
        val icon = if (short) min(bottom - top - dp(10), dp(if (split) 24 else 20).toFloat()) else dp(20).toFloat()
        val room = if (short && split) most - dp(IN + OUT) else (if (split) roomR - gap - dp(14) else (if (toLeft) roomL else roomR) - gap - lead - icon - dp(20)) - tail
        val limit = min(room, dp(if (short) CELL - IN - OUT else if (split) 116 else 180).toFloat())
        // 이름 끝 글자가 잘리느니 글자를 조금 줄인다. 숫자는 잘리면 딴 값으로 읽혀 더 줄이되, 그래도 잘릴 글이면 잘게 만들지 않는다
        val number = pillText.text.firstOrNull()?.isDigit() == true
        fun shrink(least: Int) { while (short && !waving && pillText.measuredWidth > limit && pillText.textSize > dp(least)) { pillText.setTextSize(TypedValue.COMPLEX_UNIT_PX, pillText.textSize - dp(1) / 2f); pillText.measure(0, 0) } }
        if (number) { shrink(10); if (pillText.measuredWidth > limit) fresh() }
        shrink(12)
        var textW = min(pillText.measuredWidth.toFloat(), limit).coerceAtLeast(0f)
        val key = if (short && number) pillText.paint.measureText(pillText.text.toString().substringBefore(' ') + "…") else dp(24).toFloat()
        if (end != 0 && textW < min(pillText.measuredWidth.toFloat(), key)) textW = 0f     // 한 글자도, 숫자라면 그 숫자를 다 못 쓸 자리면 아이콘만
        if (short && waving) textW = 0f         // 짧은 알약의 음악은 막대만. 제목은 카드에서
        val bald = (end != 0 || short) && textW == 0f
        val apart = if (bald) 0 else dp(6)
        val pad = if (bald && tail == 0) dp(10) else dp(14)
        val iconX: Float
        val textX: Float
        when {
            short && split -> {
                val body = if (waving) dp(16).toFloat() else textW
                // 폭은 4dp 씩만 바뀐다. 거리처럼 자주 바뀌는 값에 알약이 흔들리지 않게
                val cell = min(most, dp(4) * ceil(max(icon + dp(IN + OUT), body + dp(IN + OUT)) / dp(4)))
                // 그림은 둥근 끝에 붙여 글 쪽 끝과 여백이 같게. 바탕이 없으면 링에 붙이고, 그 바깥의 빈 데는 아래 앱이 눌리게 비운다
                pillBox.set(cx - ring - if (shape == BarShape.BARE) icon + dp(IN + OUT) else cell, top, cx + ring + cell, bottom)
                iconX = pillBox.left + dp(OUT)
                textX = cx + ring + dp(IN) + (cell - dp(IN + OUT) - body) / 2
            }
            split -> { iconX = cx - gap - icon; textX = cx + gap; pillBox.set(iconX - dp(10), top, textX + textW + tail + pad, bottom) }
            toLeft -> { textX = cx - gap - lead - textW - tail; iconX = textX - apart - icon; pillBox.set(iconX - dp(10), top, cx + ring + dp(4), bottom) }
            else -> { iconX = cx + gap + lead; textX = iconX + icon + apart; pillBox.set(cx - ring - dp(4), top, textX + textW + tail + pad, bottom) }
        }
        if (current == null) pillBox.set(cx - h / 2, top, cx + h / 2, bottom)   // 알약 없이 연 목록은 링에서 자란다
        // 링이 화면 끝에 붙어 있어도 둥근 끝이 안 잘리게
        if (cx - ring >= 0) pillBox.left = max(0f, pillBox.left)
        if (cx + ring <= screenW) pillBox.right = min(screenW.toFloat(), pillBox.right)

        // 카드. 링을 덮으면 링이 놓인 줄이 카드의 머리가 되고, 딴 자리면 제 머리 줄을 갖는다
        val row = if (over) max(h, (lens?.bottom ?: 0f) + dp(2) - top) else dp(44).toFloat()
        val under = max(max(cy + h / 2, cy + ring), lens?.bottom ?: 0f) + dp(6)
        val ceiling = if (up) side else when (spot) { CardPlace.OVER_RING -> top; CardPlace.UNDER_RING, CardPlace.BOTTOM -> under }
        val floor = if (up) (if (over) bottom else min(top, cy - ring) - dp(6)) else screenH - if (spot == CardPlace.BOTTOM || facts != null) nav + dp(12) else side
        val w = min(screenW - side * 2, dp(400).toFloat())
        var x = (cx - w / 2).coerceIn(side, screenW - side - w)
        // 구멍이 화면 끝에 있으면 카드를 끝까지 붙여 링이 카드 밖으로 안 삐져나오게
        if (over && cx - ring >= 0) x = min(x, max(0f, cx - ring - dp(4)))
        if (over && cx + ring <= screenW) x = max(x, min(screenW.toFloat(), cx + ring + dp(4)) - w)
        val beside = (row + dp(if (over) 8 else 0)).toInt()     // 링이 놓인 줄. 위로 자라는 카드에서는 맨 아랫줄이다
        if (up && over) card.setPadding(card.paddingLeft, dp(16), card.paddingRight, beside) else card.setPadding(card.paddingLeft, beside, card.paddingRight, dp(16))
        fun measure(most: Int) = card.measure(MeasureSpec.makeMeasureSpec(w.toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(most.coerceAtLeast(0), MeasureSpec.AT_MOST))
        // 폰 상태는 줄 수가 정해져 있으니 화면이 되는 데까지 다 보인다
        measure((if (facts != null) floor - ceiling else min(floor - ceiling, dp(460).toFloat())).toInt())
        if (sheet) spare().let { if (it > 0) measure(card.measuredHeight - it) }
        val y = if (up || spot == CardPlace.BOTTOM) floor - card.measuredHeight else ceiling
        cardBox.set(x, y, x + w, y + card.measuredHeight)

        // 자라는 도중에 펼치면 자라던 채로 카드가 된다
        if (still || !moves() || (expanded || open > 0f) && grow == null) { stop(); pill.set(pillBox) }
        else if (pillBox != if (grow != null) to else pill) morph(pillBox, 360, SPRING) { arrange() }

        window.set(0, 0, 0, 0)
        if (away) cardBox.roundOut(window)
        else RectF(pillBox).apply {
            if (grow != null) { union(from); union(RectF().also { it.mix(from, to, 1.05f) }) }     // 1.05: 튕겨 넘어가는 만큼
            if (expanded || open > 0f) union(cardBox)
        }.roundOut(window)

        val ox = -window.left.toFloat()
        val oy = -window.top.toFloat()
        // 구멍이 화면 끝에 바짝 붙어 알약 위가 잘리는 폰에서도 그림 위아래 여백이 같게
        val mid = (if (short && split) pillBox.centerY() else cy) + oy
        put(pillIcon, iconX + ox, mid - icon / 2, icon, icon)
        put(pillText, textX + ox, mid - h / 2, textW, h)
        put(pillClock, (if (toLeft) cx - gap - time else cx + gap) + ox, cy - h / 2 + oy, time, h)
        put(beat, textX + (if (short && split) 0f else textW + dp(7)) + ox, mid - dp(8), if (waving) dp(16).toFloat() else 0f, dp(16).toFloat())
        put(card, x + ox, y + oy, w, cardBox.height())
        if (over) {
            // 링이 왼쪽 끝이면 앱 이름은 링 오른쪽에 둔다
            val leftRoom = cx - gap - x - dp(18) - if (end > 0) dp(48) else 0     // 오른쪽 끝이면 몇 번째인지를 링 왼쪽에 쓴다
            fun clear(from: Float, w: Float) = lens?.takeIf { it.left > from }?.let { min(w, it.left - dp(6) - from) } ?: w     // 카메라 밑으로 글이 안 들어가게
            if (leftRoom >= dp(64)) put(source, x + dp(18) + ox, cy - h / 2 + oy, clear(x + dp(18), leftRoom), h) else put(source, cx + gap + ox, cy - h / 2 + oy, clear(cx + gap, min(x + w - dp(60) - cx - gap, dp(160).toFloat())), h)
            val rightRoom = x + w - dp(18) - cx - gap
            val roomy = count.text.isNotEmpty() && (end != 0 || rightRoom >= dp(40) && leftRoom >= dp(64))
            put(count, (if (end > 0) cx - gap else x + w - dp(18)) - dp(40) + ox, cy - h / 2 + oy, if (roomy) dp(40).toFloat() else 0f, h)
        } else {
            put(source, x + dp(18) + ox, y + oy, w - dp(36) - dp(48), row)
            put(count, x + w - dp(18) - dp(40) + ox, y + oy, dp(40).toFloat(), row)
        }

        onWindow(window)
        reveal()
        requestLayout()
    }

    /** 목록이 넘치면 줄이 깔끔하게 끝나 다 본 줄 알 수 있다. 마지막 줄이 반쯤 걸치게 하려면 카드를 얼마나 줄여야 하나 */
    private fun spare(): Int {
        val high = list.measuredHeight
        if (rows.measuredHeight <= high) return 0
        var top = 0
        var cut = high
        for (i in 0 until rows.childCount) rows.getChildAt(i).measuredHeight.let { h -> if (top + h * 0.4f <= high) cut = min(high.toFloat(), top + h * 0.6f).toInt(); top += h }
        return high - cut
    }

    private fun put(v: View, x: Float, y: Float, w: Float, h: Float) {
        v.layoutParams = (v.layoutParams as LayoutParams).apply {
            width = Math.ceil(w.toDouble()).toInt().coerceAtLeast(0); height = h.toInt(); gravity = Gravity.TOP or Gravity.LEFT
            leftMargin = Math.round(x); topMargin = Math.round(y)
        }
    }

    // ── 내용 ──────────────────────────────────────────────

    private val ringing get() = (current as? Live.Timer)?.ringing == true

    /** 카드를 펼쳐 놓았어도 바로 보여야 하는 것 */
    private fun urgent(x: Live) = x is Live.Call && x.incoming || x is Live.Timer && x.ringing

    fun show(list: List<Live>) {
        val now = current
        // 막 온 것만. 옆으로 밀어 딴 거리를 보는 사람을 자꾸 되돌리지 않는다
        val fresh = list.firstOrNull { x -> urgent(x) && items.none { it.id == x.id && urgent(it) } }
            .takeUnless { it is Live.Timer && now is Live.Call && now.incoming && list.any { x -> x.id == now.id } }   // 받으려던 전화를 밀어내지 않는다
        items = list
        val reading = expanded && !sheet
        if (reading && fresh == null && now is Live.Call && list.none { it.id == now.id }) { hush(); return collapse() }   // 끊긴 전화의 자리에 딴 거리의 단추가 들어서지 않게
        val next = when {
            !expanded -> list.firstOrNull()
            fresh != null -> fresh
            // 펼쳐 읽는 중인 알림은 5초가 지나 목록에서 빠져도 접을 때까지 둔다
            else -> list.firstOrNull { it.id == now?.id } ?: (now as? Live.Notice).takeIf { !sheet } ?: list.firstOrNull()
        }
        if (reading && asksKey(next) != asksKey(now)) hush()
        bind(next)
    }

    /** 쌓인 알림을 카드로 펼친다. 바에 띄울 거리가 없어도, 바를 꺼 두어도 열린다 */
    fun openShelf(notices: List<Live.Notice>) { shelf = notices; facts = null; openSheet() }

    /** 폰 상태를 카드로 펼친다. 펼쳐 둔 동안은 [read] 로 값을 다시 읽는다. 알 수 있는 것이 없으면 안 연다 */
    fun openFacts(read: () -> List<Fact>) {
        facts = read().ifEmpty { return }
        readFacts = read; shelf = null
        openSheet()
        removeCallbacks(factsTick); postDelayed(factsTick, 2000)
    }

    private fun openSheet() {
        listed = null       // 같은 목록이라도 "3분 전"은 새로 센다
        expanded = true
        list.scrollTo(0, 0)
        bind(current)
        slide(1f)
    }

    /** 펼쳐 놓은 사이 알림이 오거나 지워졌을 때 */
    fun refreshShelf(notices: () -> List<Live.Notice>) { if (shelf != null && expanded) { shelf = notices(); bind(current) } }

    private fun str(id: Int, vararg args: Any) = context.getString(id, *args)
    private fun shown(on: Boolean) = if (on) VISIBLE else GONE

    private fun bind(item: Live?) {
        val was = current
        current = item
        if (!showing) {
            removeCallbacks(clockTick)
            if (was != null && !expanded && open == 0f && moves()) {
                leaving = true
                morph(hole(), 180, PathInterpolator(0.4f, 0f, 0.6f, 1f), ::settle)
                onWindow(window)
            } else if (!leaving) { stop(); pill.setEmpty() }
            expanded = false; open = 0f; anim?.cancel()
            return
        }
        leaving = false
        if (was?.id != item?.id) { card.translationX = 0f; card.translationY = 0f; card.alpha = if (expanded) 1f else 0f }

        if (item != null) fill(item)
        shelf?.let { fillShelf(it) }
        facts?.let { fillFacts(it) }
        val music = (item as? Live.Music).takeIf { !sheet }
        val timer = (item as? Live.Timer).takeIf { !sheet }
        head.visibility = shown(!sheet)
        list.visibility = shown(sheet)
        val ongoing = (item as? Live.Ongoing).takeIf { !sheet }
        progress.visibility = shown((timer != null && !timer.ringing) || (music != null && music.durationMs > 0) || (ongoing != null && ongoing.percent >= 0))
        times.visibility = shown((music != null && music.durationMs > 0) || (ongoing != null && passed.text.length + total.text.length > 0))
        controls.visibility = shown(music != null)
        timerRow.visibility = shown(timer != null)
        asks.visibility = shown(!sheet && asksOf(item).isNotEmpty())
        body.visibility = shown(body.text.isNotEmpty())
        art.visibility = shown(item !is Live.Timer && item !is Live.Recording)
        if (!sheet) {
            val at = items.indexOfFirst { it.id == item?.id }
            count.text = if (at >= 0 && items.size > 1) "${at + 1}/${items.size}" else ""
            count.contentDescription = if (count.text.isEmpty()) null else str(R.string.bar_count, items.size, at + 1)
        }
        val bare = shape == BarShape.BARE
        for (v in listOf(pillText, pillClock)) v.setTextColor(if (bare) bareInk else INK)
        if (bare && (pillIcon.imageTintList?.defaultColor == Color.WHITE || item is Live.Call)) pillIcon.imageTintList = ColorStateList.valueOf(bareInk)
        clockTick.run()
        contentDescription = if (expanded || item == null) null else if (ringing) str(R.string.ring_say_ringing) else str(R.string.bar_say, if (item is Live.Call && item.incoming && item.name.isNotEmpty()) state(item) else source.text, said)
        card.contentDescription = (if (sheet) listOf(source.text) else listOf(source.text, title.text, body.text) + if (ongoing != null) listOf(passed.text, total.text) else emptyList()).filter { it.isNotEmpty() }.joinToString(", ")
        arrange()
    }

    private var said = ""                        // 알약을 읽어 주는 말. 짧은 알약에 줄여 쓴 것도 다 읽는다
    private fun word(full: String, brief: String = full) { said = full; pillText.text = if (short) brief else full }

    /** 알약과 카드에 거리 하나의 글과 그림을 넣는다 */
    private fun fill(item: Live) {
        val music = item is Live.Music
        title.maxLines = if (music) 1 else 2
        body.maxLines = if (music) 1 else 5
        title.textSize = if ((item is Live.Timer && !item.ringing) || item is Live.Recording) 34f else 17f
        head.gravity = if (item is Live.Notice) Gravity.TOP else Gravity.CENTER_VERTICAL
        for (v in listOf(passed, total)) v.textSize = if (music) 12f else 14f
        total.setTextColor(if (music) INK2 else INK)
        fillAsks(item)
        when (item) {
            is Live.Music -> {
                source.text = str(R.string.bar_music)
                icon(item.art, R.drawable.ic_music)
                word(item.title)
                title.text = item.title.ifEmpty { str(R.string.bar_no_title) }; body.text = item.artist
                play.setImageResource(if (item.playing) R.drawable.ic_pause else R.drawable.ic_play)
                play.contentDescription = str(if (item.playing) R.string.bar_pause else R.string.bar_play)
                val knobs = item.shuffle != Knob.NONE || item.repeat != Knob.NONE
                knob(shuffle, item.shuffle, knobs); knob(repeat, item.repeat, knobs)
                play.layoutParams = (play.layoutParams as LinearLayout.LayoutParams).apply { marginStart = dp(if (knobs) 10 else 20); marginEnd = marginStart }
                beat.invalidate()
            }
            is Live.Notice -> {
                source.text = item.appName
                pictures(item.icon, item.icon, R.drawable.ic_notice)
                word(item.title.ifEmpty { item.appName })
                title.text = item.title.ifEmpty { str(R.string.bar_new_notice) }
                body.text = item.text.ifEmpty { if (item.title.isEmpty()) str(R.string.bar_hidden_text) else "" }
            }
            is Live.Timer -> {
                source.text = str(R.string.bar_timer)
                icon(null, if (item.pausedLeft != null) R.drawable.ic_pause else R.drawable.ic_timer, if (item.ringing) ALERT else Color.WHITE)
                body.text = if (item.pausedLeft != null && !item.ringing) str(R.string.bar_timer_paused) else ""
                hold.text = str(if (item.pausedLeft != null) R.string.bar_timer_resume else R.string.bar_timer_pause)
                for (v in listOf(cancel, hold)) v.visibility = shown(!item.ringing)
                stop.visibility = shown(item.ringing)
            }
            is Live.Recording -> {
                source.text = str(R.string.bar_recording)
                icon(null, R.drawable.ic_ring_record, 0xFFFF6A60.toInt())
                body.text = str(R.string.bar_recording_help)
            }
            is Live.Charging -> {
                source.text = str(R.string.bar_charge)
                icon(null, R.drawable.ic_bolt, GO)
                if (item.watts > 0) word(watts(item.watts)) else word(str(R.string.bar_charging_now), str(R.string.bar_brief_charging))
                title.text = if (item.watts > 0) str(R.string.bar_charging_watts, watts(item.watts)) else str(R.string.bar_charging_now)
                body.text = if (item.minutesToFull > 0) str(R.string.bar_full_in, minutes(context, item.minutesToFull)) else ""
            }
            is Live.LowBattery -> {
                source.text = str(R.string.bar_battery)
                icon(null, R.drawable.ic_battery_low, NO)
                word(str(R.string.bar_low, item.percent), "${item.percent}%")
                title.text = str(R.string.bar_low_title, item.percent); body.text = str(R.string.bar_low_help)
            }
            is Live.Call -> {
                source.text = item.appName.ifEmpty { str(R.string.bar_call) }
                pictures(null, item.photo ?: item.icon, if (item.video) R.drawable.ic_ring_video else R.drawable.ic_ring_call, if (item.incoming) GO else Color.WHITE, crop = item.photo != null)
                val now = if (item.incoming || item.startedAt == 0L) state(item) else clock(SystemClock.elapsedRealtime() - item.startedAt)
                if (item.incoming && item.name.isNotEmpty()) word(item.name)
                else word(now, if (item.incoming) str(R.string.bar_brief_call_in) else if (item.startedAt == 0L) str(R.string.bar_brief_call_on) else now)
                title.text = item.name.ifEmpty { state(item) }
                body.text = if (now == title.text) "" else now
            }
            is Live.Ongoing -> {
                val kind = str(if (item.kind == Live.Ongoing.Kind.ROUTE) R.string.bar_route else R.string.bar_ongoing)
                val done = if (item.percent >= 0) "${item.percent}%" else ""
                source.text = item.appName.ifEmpty { kind }
                pictures(if (item.kind == Live.Ongoing.Kind.ROUTE) item.picture ?: item.icon else item.icon, item.picture ?: item.icon, if (item.kind == Live.Ongoing.Kind.ROUTE) R.drawable.ic_ring_route else R.drawable.ic_ring_ongoing)
                title.text = item.title.ifEmpty { item.text }.ifEmpty { kind }
                body.text = if (item.title.isNotEmpty()) item.text else if (item.text.isEmpty()) str(R.string.bar_hidden_text) else ""
                passed.text = item.arrival
                // 알약에만 있던 짧은 글이 카드를 펼쳤다고 사라지지 않게. 이미 다른 줄에 있으면 두 번 쓰지 않는다
                total.text = item.brief.takeIf { b -> item.kind != Live.Ongoing.Kind.TASK && b.isNotEmpty() && listOf(item.title, item.text, item.arrival).none { b in it } } ?: done
                val name = item.title.ifEmpty { item.appName }.ifEmpty { kind }
                if (item.kind == Live.Ongoing.Kind.TASK && done.isNotEmpty()) word(done) else word(item.brief.ifEmpty { name }, item.brief.ifEmpty { done }.ifEmpty { name })
                if (short && item.brief.isEmpty() && done !in said) said += ", $done"       // 알약에 보이는 %도 읽어 준다
                progress.progress = item.percent * 10
            }
        }
    }

    private fun state(c: Live.Call) = str(if (c.incoming) (if (c.video) R.string.bar_video_in else R.string.bar_call_in) else if (c.video) R.string.bar_video_on else R.string.bar_call_on)

    private fun asksOf(x: Live?) = when (x) { is Live.Call -> x.buttons; is Live.Ongoing -> x.buttons; else -> emptyList() }

    /** 이것이 바뀌면 단추가 딴 뜻이 된다. 같은 알림에서 전화 건 사람만 바뀌기도 한다. 통화 중에는 이름 칸에 시간을 쓰는 앱이 있어 안 본다 */
    private fun asksKey(x: Live?) = listOf(x?.id, (x as? Live.Call)?.takeIf { it.incoming }?.name, asksOf(x))

    /** 단추 셋까지. 거절은 왼쪽 끝, 받기는 오른쪽 끝에 떨어뜨린다. 값만 바뀌었으면 누르고 있는 단추를 그대로 둔다 */
    private fun fillAsks(item: Live) {
        val all = asksOf(item)
        if (asksKey(item) == asked) return
        asked = asksKey(item)
        asks.removeAllViews()
        val some = all.withIndex().sortedBy { it.value.kind == LiveButton.Kind.APP }.take(3).sortedBy { it.value.kind == LiveButton.Kind.ANSWER }
        val far = some.any { it.value.kind == LiveButton.Kind.ANSWER }
        for ((n, b) in some.withIndex()) asks.addView(ask(b.index, b.value), LinearLayout.LayoutParams(0, dp(if (b.value.kind == LiveButton.Kind.APP) 48 else 56), 1f).apply {
            marginStart = dp(if (far && n > 0) 16 else 4); marginEnd = dp(if (far && n < some.lastIndex) 16 else 4)
        })
    }

    private fun ask(at: Int, b: LiveButton): View {
        val (label, icon, color) = when (b.kind) {
            LiveButton.Kind.ANSWER -> Triple(R.string.bar_answer, R.drawable.ic_ring_call, GO)
            LiveButton.Kind.DECLINE -> Triple(R.string.bar_decline, R.drawable.ic_ring_hang_up, NO)
            LiveButton.Kind.HANG_UP -> Triple(R.string.bar_hang_up, R.drawable.ic_ring_hang_up, NO)
            LiveButton.Kind.APP -> return action(b.label, false) { press(at) }.apply { ellipsize = TextUtils.TruncateAt.END; setAutoSizeTextTypeUniformWithConfiguration(12, 15, 1, TypedValue.COMPLEX_UNIT_SP) }
        }
        return action(label, true) { press(at) }.apply {
            background = ripple(color, 28)
            contentDescription = text
            val d = context.getDrawable(icon)!!.mutate().apply { setTint(Color.BLACK); setBounds(0, 0, dp(22), dp(22)) }
            // 그림이 줄 높이를 늘려 글이 처지지 않게 폭만 차지한다
            val span = object : ImageSpan(d, ALIGN_CENTER) { override fun getSize(p: Paint, t: CharSequence?, from: Int, to: Int, fm: Paint.FontMetricsInt?) = d.bounds.right }
            text = SpannableString("   $text").apply { setSpan(span, 0, 1, 0) }
        }
    }

    private var quietUntil = 0L
    private var deaf = false
    /** 잠깐 누름을 안 받는다. 두 번 누른 것이 두 번 먹거나, 받기 자리에 막 들어선 끊기가 눌리지 않게 */
    private fun hush() { quietUntil = SystemClock.uptimeMillis() + 800 }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_OUTSIDE) deaf = e.actionMasked == MotionEvent.ACTION_DOWN && SystemClock.uptimeMillis() < quietUntil
        return deaf || super.dispatchTouchEvent(e)
    }

    private fun press(button: Int) {
        if (SystemClock.uptimeMillis() < quietUntil) return      // 손가락이 아니라 TalkBack 으로 누른 것
        hush()
        current?.let { Hub.actions?.press(it, button) }
    }

    /** 앱이 안 받는 단추는 없애되, 하나만 받으면 재생 단추가 가운데 남게 빈자리를 둔다. 켜짐은 색 말고 바탕으로도 보인다 */
    private fun knob(b: ImageButton, k: Knob, any: Boolean) {
        b.visibility = if (k != Knob.NONE) VISIBLE else if (any) INVISIBLE else GONE
        b.imageTintList = ColorStateList.valueOf(if (k == Knob.OFF) INK2 else INK)
        b.background = ripple(if (k == Knob.ON) FIELD else Color.TRANSPARENT, 24)
        b.stateDescription = when (k) { Knob.ON -> str(R.string.bar_on); Knob.OFF -> str(R.string.bar_off); else -> null }
    }

    private fun fillShelf(notices: List<Live.Notice>) {
        source.text = str(R.string.shelf_title)
        count.text = if (notices.isEmpty()) "" else "${notices.size}"
        count.contentDescription = null
        if (notices == listed) return   // 음악·충전 값만 바뀌었다. 누르고 있는 줄을 없애지 않는다
        listed = notices
        rows.removeAllViews()
        if (notices.isEmpty()) rows.addView(context.text(str(R.string.shelf_empty), 15f, INK2).apply { gravity = Gravity.CENTER; minHeight = dp(72) }, LinearLayout.LayoutParams(-1, -2))
        for (n in notices) rows.addView(row(n), LinearLayout.LayoutParams(-1, -2))
    }

    private fun fillFacts(facts: List<Fact>) {
        source.text = str(R.string.facts_title)
        count.text = ""; count.contentDescription = null
        if (facts == listed) return
        val same = (listed?.size == facts.size) && facts.indices.all { (listed!![it] as? Fact)?.label == facts[it].label }
        listed = facts
        if (same) return facts.forEachIndexed { i, f -> rows.getChildAt(i).let { it as LinearLayout }.let { r -> (r.getChildAt(1) as TextView).text = f.value; r.contentDescription = "${f.label}, ${f.value}" } }
        rows.removeAllViews()
        for (f in facts) rows.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(38)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            addView(context.text(f.label, 14f, INK2).apply { maxWidth = dp(168) })
            addView(context.text(f.value, 15f, INK, true).apply { gravity = Gravity.END; fontFeatureSettings = "tnum" }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(16) })
            contentDescription = "${f.label}, ${f.value}"
            isScreenReaderFocusable = true
        }, LinearLayout.LayoutParams(-1, -2))
    }

    /** 폰 상태를 펼쳐 놓은 동안만 2초마다 다시 읽는다 */
    private val factsTick: Runnable = object : Runnable {
        override fun run() {
            removeCallbacks(this)
            if (facts == null || !expanded || !isShown || !isAttachedToWindow) return
            val now = readFacts()
            if (now.isNotEmpty() && now != facts) { facts = now; bind(current) }
            postDelayed(this, 2000)
        }
    }

    private fun row(n: Live.Notice) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(64)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        background = ripple(Color.TRANSPARENT, 14)
        addView(ImageView(context).apply {
            if (n.icon != null) setImageDrawable(n.icon.constantState?.newDrawable(resources) ?: n.icon) else { setImageResource(R.drawable.ic_notice); imageTintList = ColorStateList.valueOf(INK) }
            clipToOutline = true; outlineProvider = round(9)
        }, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(12) })
        val what = n.title.ifEmpty { str(R.string.bar_new_notice) }
        val more = n.text.ifEmpty { if (n.title.isEmpty()) str(R.string.bar_hidden_text) else "" }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(context.text("${n.appName} · ${ago(n.postedAt)}", 12f, INK2).line())
            addView(context.text(what, 15f, INK, true).line())
            if (more.isNotEmpty()) addView(context.text(more, 13f, INK2).line())
        }, LinearLayout.LayoutParams(0, -2, 1f))
        accessibilityClassName("android.widget.Button")
        contentDescription = listOf(n.appName, ago(n.postedAt), what, more).filter { it.isNotEmpty() }.joinToString(", ")
        setOnClickListener { Hub.actions?.open(n); collapse() }
    }

    private fun ago(at: Long): String = ((System.currentTimeMillis() - at) / 60_000).toInt().let {
        when { it < 1 -> str(R.string.ago_now); it < 60 -> str(R.string.ago_minutes, it); it < 1440 -> str(R.string.ago_hours, it / 60); else -> str(R.string.ago_days, it / 1440) }
    }

    private var drawn: Any? = null                // 지금 알약과 카드에 넣어 놓은 그림

    /** 앱이 준 그림을 알약([small])과 카드([big])에. 없으면 [fallback]. 값만 바뀌는 거리에서는 그대로 둔다 */
    private fun pictures(small: Drawable?, big: Drawable?, fallback: Int, tint: Int = Color.WHITE, crop: Boolean = false) {
        val key = listOf(small, big, fallback, tint)
        if (key == drawn) return
        icon(null, fallback, tint)
        drawn = key
        for ((v, from) in listOf(pillIcon to small, art to big)) {
            val d = (from ?: continue).constantState?.newDrawable(resources) ?: from     // 같은 그림을 두 곳에 쓰면 크기가 섞인다
            val flat = flat(d)
            v.setImageDrawable(d)
            v.scaleType = if (crop) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
            v.imageTintList = if (flat) ColorStateList.valueOf(Color.WHITE) else null
            if (v !== art) continue
            if (!flat) v.background = null
            dp(if (flat) 6 else 0).let { v.setPadding(it, it, it, it) }
        }
    }

    /** 한 색으로 오려 낸 그림(꺾는 화살표 따위)인가. 검은 카드에서 안 보일 수 있어 우리 색을 입힌다 */
    private fun flat(d: Drawable) = runCatching {
        val n = 24
        val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, n, n); d.draw(Canvas(b))
        val ink = IntArray(n * n).also { b.getPixels(it, 0, n, 0, 0, n, n) }.filter { Color.alpha(it) > 200 }.map { listOf(Color.red(it), Color.green(it), Color.blue(it)) }
        val light = ink.map { it.average() }
        ink.size in 1..n * n * 6 / 10 && ink.all { it.max() - it.min() < 30 } && (light.max() - light.min() < 40 || light.max() < 110)
    }.getOrDefault(false)     // 못 그려 보는 그림도 있다. 여기서 죽으면 시스템이 접근성 서비스를 끈다

    private fun icon(bitmap: Bitmap?, fallback: Int, tint: Int = Color.WHITE) {
        drawn = null
        pillIcon.scaleType = ImageView.ScaleType.CENTER_CROP
        if (bitmap != null) {
            pillIcon.imageTintList = null; art.imageTintList = null
            pillIcon.setImageBitmap(bitmap); art.setImageBitmap(bitmap)
            art.background = null; art.setPadding(0, 0, 0, 0); art.scaleType = ImageView.ScaleType.CENTER_CROP
            return
        }
        art.scaleType = ImageView.ScaleType.FIT_CENTER
        for (v in listOf(pillIcon, art)) { v.setImageResource(fallback); v.imageTintList = ColorStateList.valueOf(tint) }
        art.background = GradientDrawable().apply { setColor(0xFF22262D.toInt()); cornerRadius = dp(12).toFloat() }
        dp(13).let { art.setPadding(it, it, it, it) }
    }

    /** 1초마다: 남은 시간, 노래 진행. 보일 때만 돈다. */
    private val clockTick: Runnable = object : Runnable {
        override fun run() {
            removeCallbacks(this)
            val now = SystemClock.elapsedRealtime()
            val wait = when (val x = current) {
                is Live.Timer -> {
                    val left = x.left(now)
                    if (x.ringing) say(str(if (short) R.string.bar_brief_done else R.string.bar_timer_done), str(R.string.bar_timer_done_title))
                    else clock(left + 999).let { say(it, it) }          // 0:01 이 끝나야 0:00
                    progress.progress = if (x.totalMs > 0) (left * 1000 / x.totalMs).toInt() else 0
                    if (left == 0L || x.pausedLeft != null) return
                    left % 1000 + 5
                }
                is Live.Recording -> {
                    val on = (now - x.startedAt).coerceAtLeast(0)
                    clock(on).let { say(it, it) }
                    1000 - on % 1000 + 5
                }
                is Live.Call -> {
                    if (x.incoming || x.startedAt == 0L) return
                    val on = (now - x.startedAt).coerceAtLeast(0)
                    clock(on).let { say(it, it, body) }
                    1000 - on % 1000 + 5
                }
                is Live.Music -> {
                    val at = (x.positionMs + if (x.playing) now - x.updatedAt else 0).coerceIn(0, max(0, x.durationMs))
                    progress.progress = if (x.durationMs > 0) (at * 1000 / x.durationMs).toInt() else 0
                    passed.text = clock(at); total.text = clock(x.durationMs)
                    if (!x.playing || !expanded) return
                    1000 - at % 1000 + 5
                }
                else -> return
            }
            if (isShown && isAttachedToWindow) postDelayed(this, wait)
        }
    }

    private fun say(pill: String, full: String, at: TextView = title) {
        if (pillText.text.toString() == pill && at.text.toString() == full) return
        val wider = pillText.text.length != pill.length
        word(pill); at.text = full
        if (wider && window.width() > 0) arrange()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) clockTick.run() else { removeCallbacks(clockTick); removeCallbacks(factsTick) }
    }

    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); removeCallbacks(clockTick); removeCallbacks(factsTick); anim?.cancel(); stop() }

    // ── 알약이 자라고 줄기 ──────────────────────────────────

    private fun moves() = lively && ValueAnimator.areAnimatorsEnabled()

    /** 링 뒤에 숨는 동그라미. 알약은 여기서 자라 나오고 여기로 줄어든다 */
    private fun hole() = RectF(cx - ring, cy - ring, cx + ring, cy + ring)

    private fun morph(goal: RectF, ms: Long, ease: TimeInterpolator, done: () -> Unit) {
        stop()
        from.set(if (pill.isEmpty) hole() else pill); to.set(goal); pill.set(from)
        grow = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms; interpolator = ease
            addUpdateListener { if (grow === it) { pill.mix(from, to, it.animatedValue as Float); reveal() } }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { if (grow === a) { grow = null; pill.set(to); done() } }
            })
            start()
        }
    }

    private fun stop() { grow.also { grow = null }?.cancel() }

    /** 움직이던 알약을 바로 끝낸다: 자라던 것은 다 자란 모습으로, 줄어들던 것은 없앤다 */
    fun settle() {
        val moving = grow != null
        stop()
        if (leaving) { leaving = false; pill.setEmpty(); onWindow(Rect()) } else if (moving && showing) arrange(still = true)
    }

    private fun RectF.mix(a: RectF, b: RectF, k: Float) = set(a.left + (b.left - a.left) * k, a.top + (b.top - a.top) * k, a.right + (b.right - a.right) * k, a.bottom + (b.bottom - a.bottom) * k)

    /** 그림과 글이 얼마나 나왔나(0..1). 구멍을 갓 벗어난 좁은 알약에는 아직 없다. 멈춘 알약은 어떤 것이든 1 */
    private fun shown() = ((max(cx - pill.left, pill.right - cx) - ring) / dp(16) - 1).coerceIn(0f, 1f)

    /** 자라는 동안 양옆의 그림과 글이 알약의 양 끝을 따라 구멍에서 나온다 */
    private fun ride() {
        for (v in listOf(pillIcon, pillText, pillClock, beat)) { v.translationX = driftX; v.translationY = driftY }
        if (grow == null) return
        if (!split) return      // 한쪽에 모아 놓은 그림과 글은 제자리에서 드러난다. 따라 움직이면 서로 겹친다
        pillIcon.translationX += pill.left - pillBox.left
        for (v in listOf(pillText, beat)) v.translationX += (pill.right - pillBox.right) * (1 - shown())
    }

    // ── 펼치기·접기 ────────────────────────────────────────

    fun expand() {
        if (expanded || current == null || !isShown) return   // 숨은 사이 늦게 온 누름은 버린다
        expanded = true
        bind(current)
        slide(1f)
    }

    fun collapse(now: Boolean = false) {
        if (!expanded) return
        expanded = false
        slide(0f, now)
    }

    private fun slide(to: Float, now: Boolean = false) {
        anim?.cancel()
        val done = {
            open = to
            if (to == 0f) { card.translationX = 0f; card.translationY = 0f; shelf = null; facts = null; show(items); if (!showing && !leaving) onWindow(Rect()) } else reveal()
        }
        if (now || !ValueAnimator.areAnimatorsEnabled() || !isShown) return done()
        anim = ValueAnimator.ofFloat(open, to).apply {
            duration = if (to == 1f) 280 else 200
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener { if (anim === it) { open = it.animatedValue as Float; if (it.animatedFraction < 1f) reveal() else { anim = null; done() } } }
            start()
        }
    }

    private fun reveal() {
        val small = if (away || current == null && !leaving) 0f else (1 - open * 2.5f).coerceIn(0f, 1f) * shown()
        val full = if (away) 1f else ((open - 0.3f) / 0.7f).coerceIn(0f, 1f)   // 딴 자리에 뜨는 카드는 draw 가 통째로 흐린다
        for (v in listOf(pillIcon, pillText, pillClock, beat)) v.alpha = small
        beat.visibility = if (small > 0f) VISIBLE else INVISIBLE      // 투명하기만 하면 막대를 계속 그린다
        ride()
        card.alpha = full; source.alpha = full; count.alpha = full
        card.visibility = if (expanded || open > 0f) VISIBLE else INVISIBLE
        source.visibility = card.visibility; count.visibility = card.visibility
        for (v in listOf(pillIcon, pillText, pillClock, beat, source)) v.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        invalidate()
    }

    /** 바탕을 알약↔카드 사이 모양으로 그리고, 내용은 그 안에서만 보이게 한다. 딴 자리에 뜨는 카드는 제자리에서 나타난다 */
    override fun draw(c: Canvas) {
        if (!showing && !leaving) return
        val k = if (away) 1f else open
        box.mix(pill, cardBox, k)
        box.offset(-window.left.toFloat(), -window.top.toFloat())
        val full = min(pill.width(), pill.height()) / 2
        val r0 = if (shape == BarShape.BOX) full + (dp(12) - full) * shown() else full        // 네모도 구멍에서는 동그랗다
        val r = r0 + (dp(if (shape == BarShape.BOX) 18 else 28) - r0) * k
        val solid = if (shape == BarShape.BARE) k else 1f
        val kept = c.save()
        if (away && open < 1f) {
            c.saveLayerAlpha(box, (open * 255).toInt())
            (0.95f + 0.05f * open).let { c.scale(it, it, box.centerX(), if (up || spot == CardPlace.BOTTOM) box.bottom else box.top) }
        }
        if (solid < 1f && (current != null || leaving)) {
            // 바탕이 없어도 어떤 화면 위에서든 읽히게, 아이콘과 글 뒤에만 번지는 그늘을 깐다
            shade.color = if (Color.luminance(bareInk) > 0.18f) Color.BLACK else Color.WHITE
            shade.alpha = (180 * (1 - solid) * shown()).toInt()
            val y = pillBox.centerY() - window.top
            for (v in if (short) listOf(pillIcon, pillText, pillClock, beat) else listOf(pillIcon, pillText, pillClock)) {
                val at = v.layoutParams as LayoutParams
                if (at.width == 0) continue
                val move = v.translationX - driftX
                val end = if (v === pillText && beat.layoutParams.width > 0) dp(23) else 0
                c.drawRoundRect(at.leftMargin - dp(3) + move, y - dp(10), at.leftMargin + at.width + end + dp(3) + move, y + dp(10), dp(8).toFloat(), dp(8).toFloat(), shade)
            }
        }
        fill.style = Paint.Style.FILL; fill.color = Color.argb((255 * solid).toInt(), 0, 0, 0)
        c.drawRoundRect(box, r, r, fill)
        c.save()
        clip.rewind(); clip.addRoundRect(box, r, r, Path.Direction.CW)
        c.clipPath(clip)
        super.draw(c)
        c.restore()
        // 검은 화면 위에서도 가장자리가 보이게
        fill.style = Paint.Style.STROKE; fill.strokeWidth = resources.displayMetrics.density; fill.color = Color.argb((0x33 * solid).toInt(), 255, 255, 255)
        box.inset(fill.strokeWidth / 2, fill.strokeWidth / 2)
        c.drawRoundRect(box, r, r, fill)
        c.restoreToCount(kept)
    }

    // ── 손짓 ──────────────────────────────────────────────

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var drag = 0        // 0 아직, 1 옆, 2 위
    private var speed: VelocityTracker? = null

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (!expanded) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; drag = 0; speed?.recycle(); speed = VelocityTracker.obtain().apply { addMovement(e) } }
            MotionEvent.ACTION_MOVE -> return startDrag(e)
        }
        return false
    }

    /** 카드를 치우는 쪽: 위로. 화면 아래쪽 카드와 위로 자란 카드는 아래로 */
    private val out get() = if (up || spot == CardPlace.BOTTOM) 1 else -1

    private fun startDrag(e: MotionEvent): Boolean {
        if (sheet && (list.canScrollVertically(1) || list.canScrollVertically(-1))) return false   // 긴 목록은 넘겨 보기가 먼저다
        val dx = e.rawX - downX
        val dy = e.rawY - downY
        if (drag == 0) drag = when {
            abs(dx) > slop && abs(dx) > abs(dy) && !sheet -> 1
            dy * out > slop && abs(dy) > abs(dx) -> 2
            else -> 0
        }
        return drag != 0
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            if (expanded) { outsideAt = SystemClock.uptimeMillis(); collapse() }
            return true
        }
        if (!expanded) return super.onTouchEvent(e)
        speed?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (startDrag(e)) {
                if (drag == 1) { card.translationX = (e.rawX - downX) * if (items.size > 1) 1f else 0.25f; card.alpha = 1 - abs(card.translationX) / card.width.coerceAtLeast(1) }
                else card.translationY = out * max(0f, (e.rawY - downY) * out)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (drag != 0) {
                speed?.computeCurrentVelocity(1000)
                val vx = speed?.xVelocity ?: 0f
                val vy = speed?.yVelocity ?: 0f
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                val was = drag
                drag = 0
                val go = e.actionMasked == MotionEvent.ACTION_UP
                when {
                    go && was == 1 && items.size > 1 && (abs(dx) > dp(72) || abs(vx) > dp(500)) -> step(if (dx < 0) 1 else -1)
                    go && was == 2 && (dy * out > dp(48) || vy * out > dp(500)) -> dismiss()
                    else -> card.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(160).start()
                }
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    /** 밀어 치우기. 바에서만 치운다(타이머는 계속 돈다. 울리는 중이면 멈춘다). */
    private fun dismiss() {
        val item = current
        if (sheet || item == null) return collapse()
        if (ringing) Hub.actions?.silenceTimer()
        items = items.filter { it.id != item.id }
        collapse()
        Hub.actions?.dismiss(item)
    }

    private fun step(by: Int) {
        if (items.isEmpty()) return
        val at = items.indexOfFirst { it.id == current?.id }
        bind(items[Math.floorMod(if (at < 0) 0 else at + by, items.size)])
        card.translationX = by * dp(40).toFloat(); card.alpha = 0f
        card.animate().translationX(0f).alpha(1f).setDuration(180).start()
    }

    // ── 도우미 ─────────────────────────────────────────────

    private fun TextView.line() = apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }

    private fun round(r: Int) = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, v.dp(r).toFloat())
    }

    private fun ripple(color: Int, r: Int) = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() },
        GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(r).toFloat() })

    private fun button(icon: Int, label: Int, size: Int, filled: Boolean, click: () -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        contentDescription = context.getString(label)
        imageTintList = ColorStateList.valueOf(if (filled) Color.BLACK else INK)
        background = ripple(if (filled) INK else Color.TRANSPARENT, size / 2)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        setOnClickListener { click() }
    }

    private fun action(label: Int, main: Boolean, click: () -> Unit) = action(context.getString(label), main, click)

    private fun action(label: String, main: Boolean, click: () -> Unit) = context.text(label, 15f, if (main) Color.BLACK else INK, true).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, TypedValue.COMPLEX_UNIT_SP)   // 글자를 크게 쓰는 폰에서도 세 단추가 한 줄에
        setPadding(dp(6), 0, dp(6), 0)
        background = ripple(if (main) INK else FIELD, 24)
        accessibilityClassName("android.widget.Button")
        setOnClickListener { click() }
    }

    private companion object {
        const val INK = 0xFFF1F3F6.toInt()
        const val INK2 = 0xFFB4BAC4.toInt()
        const val FIELD = 0xFF2A2E35.toInt()
        const val ALERT = 0xFFFFC46B.toInt()
        const val GO = 0xFF5BE08E.toInt()
        const val NO = 0xFFFF7A70.toInt()
        // 짧은 알약의 칸(dp): 링 끝에서 알약 끝까지의 한도, 링과 내용 사이, 내용과 알약 끝 사이
        const val CELL = 60
        const val IN = 6
        const val OUT = 10
        /** 살짝(4%) 지나쳤다 돌아오는 용수철 */
        val SPRING = TimeInterpolator { t -> 1 - exp(-5 * t) * (cos(5 * t) + sin(5 * t)) }
    }
}

/** TalkBack 이 글자 뷰를 단추로 읽게 */
fun View.accessibilityClassName(name: String) {
    accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info); info.className = name
        }
    }
}
