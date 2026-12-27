package app.punchring.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.SweepGradient
import app.punchring.model.Mount
import app.punchring.model.Prefs
import app.punchring.model.RingState
import app.punchring.model.RingStyle
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

const val LOW_PERCENT = 20
/** 카메라·마이크를 쓰는 중. 충전(초록)·부족(빨강)과 헷갈리지 않는 주황 + 위쪽 불빛 */
const val PRIVACY_COLOR = 0xFFFF9A1F.toInt()

/** 링 한 장을 그리는 데 필요한 값. [hole] 은 링 안지름, 길이는 모두 px. [mini] 는 상단바에 놓는 작은 링: 잔 무늬를 덜고 밖으로 덜 나온다 */
data class RingLook(
    val style: RingStyle, val color: Int, val hole: Float, val thick: Float,
    val percent: Float, val bars: Boolean, val signal: Int, val lamp: Boolean = false, val mini: Boolean = false,
) {
    private val over get() = if (mini) style.miniOver else style.over
    /** 가장 큰 신호 막대의 키. 링이 아주 가늘거나 굵어도 네 칸이 세어지게 구멍 크기로 묶는다 */
    val barTall: Float get() = thick.coerceIn(hole * 0.12f, hole * 0.2f)
    /** 링 바깥으로 더 필요한 자리 */
    val margin: Float get() = 1f + max(if (bars) barTall - thick else 0f, thick * max(over, if (lamp) 0.35f else 0.1f))
    val outer: Float get() = hole / 2 + thick + margin
    /** 옆 글자가 비켜 설 반지름. 귀·꽃잎처럼 튀어나온 데와 안 겹치게 */
    val beside: Float get() = hole / 2 + thick * (1 + if (style > RingStyle.SNOW || mini) over else 0f)
}

/** 센 것부터: 카메라·마이크 > 충전 > 부족 > 앞에 뜬 앱의 색 > 뒤 배경에 맞춘 색 > 고른 색 */
fun ringColor(s: RingState, p: Prefs) = when {
    p.privacyColor && (s.cameraInUse || s.micInUse) -> PRIVACY_COLOR
    s.charging -> p.chargeColor
    s.battery <= LOW_PERCENT -> p.lowColor
    else -> calmColor(s, p)
}

private fun calmColor(s: RingState, p: Prefs) = p.appColors[s.frontApp] ?: if (s.backdrop != 0) against(s.backdrop) else p.ringColor

/** 배경 [bg] 의 색감을 살리되 그 위에서 또렷한 색: 어두운 배경에는 밝게, 밝은 배경에는 짙게. 무채색 배경에는 흰색·먹색 */
fun against(bg: Int): Int {
    val hsv = FloatArray(3).also { Color.colorToHSV(bg, it) }
    val light = Color.luminance(bg) > 0.2f      // 0.187 밑으로 낮추면 중간 회색에서 먹색의 대비가 3 이 안 된다
    if (hsv[1] < 0.12f) return if (light) 0xFF2A303A.toInt() else 0xFFF1F3F6.toInt()
    hsv[1] = if (light) max(hsv[1], 0.75f) else hsv[1].coerceIn(0.4f, 0.65f)
    hsv[2] = if (light) 0.7f else 1f
    // 빛깔에 따라 밝기가 달라 대비 3:1 이 될 때까지 민다
    repeat(12) {
        val c = Color.HSVToColor(hsv)
        if (contrast(c, bg) >= 3f) return c
        if (light) hsv[2] *= 0.88f else hsv[1] *= 0.85f
    }
    return if (light) 0xFF2A303A.toInt() else 0xFFF1F3F6.toInt()
}

/** 두 색의 밝기 대비(1~21) */
fun contrast(a: Int, b: Int): Float {
    val x = Color.luminance(a) + 0.05f
    val y = Color.luminance(b) + 0.05f
    return max(x, y) / min(x, y)
}

/** 타이머를 링으로 볼 때는 배터리 부족·충전 색을 안 쓴다. 남은 시간이 부족한 것처럼 보이지 않게 */
fun ringLook(s: RingState, p: Prefs, hole: Float, thick: Float): RingLook {
    val lamp = p.privacyColor && (s.cameraInUse || s.micInUse)
    val timer = p.timerRing && s.timer != null
    return RingLook(p.style, if (timer && !lamp) calmColor(s, p) else ringColor(s, p), hole, thick, s.battery / 100f, p.showSignal, if (s.airplane) 0 else s.signal, lamp, p.mount != Mount.CAMERA)
}

/** 링을 그린다. 안드로이드 뷰를 몰라서 창·설정 미리보기·위젯이 같이 쓴다. */
class RingPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val matrix = Matrix()
    private val art = RingArt()

    /** [time] 은 초. 움직이는 모양만 쓴다. [percent]·[color] 는 바뀌는 도중의 값(그때마다 [RingLook] 을 새로 만들지 않게) */
    fun draw(c: Canvas, cx: Float, cy: Float, l: RingLook, time: Float, percent: Float = l.percent, color: Int = l.color) {
        val r = l.hole / 2 + l.thick / 2
        // 막대 네 칸 + 링의 둥근 두 끝이 닿지 않을 만큼 아래를 비운다. 막대를 끄면 틈이 닫혀 온전한 동그라미가 된다
        val gap = if (l.bars) Math.toDegrees(((l.barTall * (BAR_WIDE * 4 + BAR_APART * 3) + l.thick * 1.55f) / r).toDouble()).toFloat().coerceAtMost(180f) else 0f
        val track = track(color)
        val p = percent.coerceIn(0f, 1f)

        when (l.style) {
            RingStyle.SOLID -> {
                arc(c, cx, cy, r, gap, 0f, 1f, l.thick, track)
                arc(c, cx, cy, r, gap, 0f, p, l.thick, color)
            }
            RingStyle.GRADIENT -> {
                arc(c, cx, cy, r, gap, 0f, 1f, l.thick, track)
                if (p > 0) {
                    // 고른 색 하나의 짙은 톤 → 옅은 톤. 색상은 그대로라 충전·부족 색의 뜻이 남고, 찬 끝이 늘 가장 밝다
                    val tail = mix(color, Color.BLACK, 0.35f)
                    val tip = mix(color, Color.WHITE, 0.55f)
                    // 둥근 끝이 시작하는 곳. 여기서 이미 가장 밝아야 이음매가 안 보인다
                    val cap = Math.toDegrees((l.thick / 2 / r).toDouble()).toFloat()
                    val end = ((p * (360 - gap) - cap / 2) / 360).coerceAtLeast(0f)
                    matrix.setRotate(angle(0f, gap) - cap / 2)   // 색이 한 바퀴 돌아 만나는 선을 꼬리 밑에 숨긴다
                    matrix.postTranslate(cx, cy)
                    // 꼬리 → 띠 → 머리 순서라야 한 바퀴를 다 채워도 머리가 꼬리 위에 온다
                    dot(c, cx, cy, r, angle(0f, gap), l.thick / 2, tail)
                    paint.shader = SweepGradient(0f, 0f, intArrayOf(tail, color, tip), floatArrayOf(0f, end * 0.55f, end)).apply { setLocalMatrix(matrix) }
                    arc(c, cx, cy, r, gap, 0f, p, l.thick, Color.BLACK, Paint.Cap.BUTT)
                    paint.shader = null
                    dot(c, cx, cy, r, angle(p, gap), l.thick / 2, tip)
                }
            }
            RingStyle.SEGMENT -> {
                val n = 12
                val pad = (l.thick * 0.16f) / (r * PI.toFloat() * 2 * (360 - gap) / 360)
                for (i in 0 until n) {
                    val from = i / n.toFloat() + pad
                    val to = (i + 1) / n.toFloat() - pad
                    val lit = (p * n - i).coerceIn(0f, 1f)
                    arc(c, cx, cy, r, gap, from, to, l.thick, track, Paint.Cap.BUTT)
                    if (lit > 0) arc(c, cx, cy, r, gap, from, to, l.thick, fade(color, 0.3f + 0.7f * lit), Paint.Cap.BUTT)
                }
            }
            RingStyle.DOUBLE -> {
                val w = l.thick * 0.38f
                val out = r + l.thick / 2 - w / 2
                val inn = r - l.thick / 2 + w / 2
                arc(c, cx, cy, out, gap, 0f, 1f, w, track)
                arc(c, cx, cy, inn, gap, 0f, 1f, w, track)
                arc(c, cx, cy, out, gap, 0f, p, w, color)
                arc(c, cx, cy, inn, gap, 0f, p, w, mix(color, Color.WHITE, 0.55f))
            }
            RingStyle.DOTS -> {
                val len = r * 2 * PI.toFloat() * (360 - gap) / 360
                val n = (len / (l.thick * if (l.mini) 1.5f else 1.22f)).toInt().coerceAtLeast(8)
                for (i in 0 until n) {
                    val f = (i + 0.5f) / n
                    dot(c, cx, cy, r, angle(f, gap), l.thick * if (l.mini) 0.5f else 0.42f, if (f <= p || (i == 0 && p > 0)) color else track)
                }
            }
            RingStyle.GLOW -> {
                for (i in 0 until 8) arc(c, cx, cy, r, gap, 0f, p, l.thick * (if (l.mini) 1.95f - i * 0.16f else 2.6f - i * 0.23f), fade(color, 0.04f + 0.018f * i))
                arc(c, cx, cy, r, gap, 0f, 1f, l.thick * 0.42f, track)
                arc(c, cx, cy, r, gap, 0f, p, l.thick * if (l.mini) 0.6f else 0.5f, mix(color, Color.WHITE, if (l.mini) 0.25f else 0.5f))
            }
            RingStyle.WAVE -> {
                arc(c, cx, cy, l.hole / 2 + l.thick * SEA / 2, gap, p, 1f, l.thick * SEA, track)
                wave(c, cx, cy, l, r, gap, p, time * 1.4f - 2f, fade(color, 0.45f), 1.15f)
                wave(c, cx, cy, l, r, gap, p, time * 2.6f, color, 0.85f)
            }
            RingStyle.SNOW -> {
                arc(c, cx, cy, r, gap, 0f, 1f, l.thick, track)
                arc(c, cx, cy, r, gap, 0f, p, l.thick, color)
                snow(c, cx, cy, l, r, time)
            }
            else -> { c.save(); c.translate(cx, cy); art.draw(c, l, gap, p, color, track, time); c.restore() }
        }
        if (l.bars) signal(c, cx, cy, l, r, color, track)
        if (l.lamp) {
            dot(c, cx, cy, r, -90f, l.thick * 0.82f, Color.BLACK)
            dot(c, cx, cy, r, -90f, l.thick * 0.56f, mix(color, Color.WHITE, 0.35f))
        }
    }

    /** 소리·밝기: 왼쪽 아래에서 시작해 오른쪽 아래까지 도는 손잡이 모양 */
    fun drawGauge(c: Canvas, cx: Float, cy: Float, l: RingLook, percent: Float) {
        val r = l.hole / 2 + l.thick / 2
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        // 흰 앱 위에서도 흰 게이지가 보이게 어두운 띠를 조금 더 넓게 깐다
        paint.strokeWidth = l.thick * 1.18f
        paint.color = 0xF24A525E.toInt()
        c.drawArc(cx - r, cy - r, cx + r, cy + r, 135f, 270f, false, paint)
        if (percent <= 0f) return
        paint.strokeWidth = l.thick * 0.72f
        paint.color = Color.WHITE
        c.drawArc(cx - r, cy - r, cx + r, cy + r, 135f, 270f * percent.coerceAtMost(1f), false, paint)
    }

    /** 비율(0..1) → 각도. 아래 [gap] 도의 왼쪽 끝에서 시계 방향으로 돌아 오른쪽 끝에서 멈춘다. 절반이면 꼭대기 */
    private fun angle(f: Float, gap: Float) = 90 + gap / 2 + f * (360 - gap)

    private fun arc(c: Canvas, cx: Float, cy: Float, r: Float, gap: Float, from: Float, to: Float, w: Float, color: Int, cap: Paint.Cap = Paint.Cap.ROUND) {
        if (to <= from) return
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = w
        paint.strokeCap = cap
        paint.color = color
        if (gap == 0f && from == 0f && to == 1f) return c.drawCircle(cx, cy, r, paint)
        c.drawArc(cx - r, cy - r, cx + r, cy + r, angle(from, gap), (to - from) * (360 - gap), false, paint)
    }

    /** 신호 세기: 틈에 왼쪽부터 키가 커지는 막대 네 칸. 바닥은 링 바깥쪽을 따라 휜다 */
    private fun signal(c: Canvas, cx: Float, cy: Float, l: RingLook, r: Float, on: Int, off: Int) {
        val out = max(r + l.barTall / 2, l.hole / 2 + l.barTall)   // 가는 링에서도 막대가 렌즈를 덮지 않게
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.BUTT
        for (i in 0..3) {
            val tall = l.barTall * (0.34f + 0.22f * i)
            val at = out - tall / 2
            val mid = 90 + Math.toDegrees(((1.5f - i) * (BAR_WIDE + BAR_APART) * l.barTall / r).toDouble()).toFloat()
            val wide = Math.toDegrees((BAR_WIDE * l.barTall / r).toDouble()).toFloat()
            paint.strokeWidth = tall
            paint.color = if (i < l.signal) on else off
            c.drawArc(cx - at, cy - at, cx + at, cy + at, mid - wide / 2, wide, false, paint)
        }
    }

    private fun dot(c: Canvas, cx: Float, cy: Float, r: Float, deg: Float, size: Float, color: Int) {
        val a = Math.toRadians(deg.toDouble())
        paint.style = Paint.Style.FILL
        paint.color = color
        c.drawCircle(cx + r * cos(a).toFloat(), cy + r * sin(a).toFloat(), size, paint)
    }

    /** 가는 쪽으로 기운 파도. 두 끝은 잔잔해지며 바탕 띠와 같은 굵기로 둥글게 맺어, 어디까지 찼는지 또렷하다 */
    private fun wave(c: Canvas, cx: Float, cy: Float, l: RingLook, r: Float, gap: Float, p: Float, phase: Float, color: Int, size: Float) {
        val total = (360 - gap) * p
        if (total <= 0) return
        val inner = l.hole / 2
        val sea = l.thick * SEA
        val calm = Math.toDegrees((l.thick * 1.6f / r).toDouble()).toFloat()
        val start = angle(0f, gap)
        val waves = if (l.mini) 4 else WAVES
        paint.style = Paint.Style.FILL
        paint.color = color
        path.rewind()
        val n = ceil(total / 2).toInt().coerceAtLeast(2)
        for (i in 0..n) {
            val a = total * i / n
            val e = min(1f, min(a, total - a) / calm)
            val w = a / 180 * PI.toFloat() * waves - phase
            val h = inner + sea + l.thick * 0.36f * size * e * e * (3 - 2 * e) * sin(w - 0.55f * sin(w))
            val rad = Math.toRadians((start + a).toDouble())
            val x = cx + h * cos(rad).toFloat()
            val y = cy + h * sin(rad).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.arcTo(cx - inner, cy - inner, cx + inner, cy + inner, start + total, -total.coerceAtMost(359.9f), false)
        path.close()
        for (k in 0..1) {
            val rad = Math.toRadians((start + total * k).toDouble())
            path.addCircle(cx + (inner + sea / 2) * cos(rad).toFloat(), cy + (inner + sea / 2) * sin(rad).toFloat(), sea / 2, Path.Direction.CW)
        }
        c.drawPath(path, paint)
    }

    private fun snow(c: Canvas, cx: Float, cy: Float, l: RingLook, r: Float, time: Float) {
        // 링 위에 쌓인 눈: 가운데가 두툼하고 양쪽으로 얇아지는 초승달
        val top = l.hole / 2 + l.thick
        paint.style = Paint.Style.FILL
        path.rewind()
        for (i in 0..48) {
            val t = i / 24f - 1
            val rad = Math.toRadians((-90 + t * 58).toDouble())
            val h = top + l.thick * (0.34f * (1 - t * t) + 0.06f * sin(t * 11f + 1) * (1 - t * t))
            val x = cx + h * cos(rad).toFloat(); val y = cy + h * sin(rad).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        for (i in 48 downTo 0) {
            val t = i / 24f - 1
            val rad = Math.toRadians((-90 + t * 58).toDouble())
            val h = top - l.thick * 0.36f * (1 - t * t)
            path.lineTo(cx + h * cos(rad).toFloat(), cy + h * sin(rad).toFloat())
        }
        path.close()
        paint.color = SNOW_WHITE
        c.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1f, l.thick * 0.07f)
        paint.color = SNOW_EDGE
        c.drawPath(path, paint)
        paint.style = Paint.Style.FILL

        val box = l.outer
        for (i in 0 until if (l.mini) 0 else FLAKES) {
            val seed = i * 0.618f % 1f
            val size = l.thick * (0.16f + 0.12f * (i * 0.37f % 1f))
            val fall = (seed + time * (0.16f + 0.12f * (i * 0.71f % 1f))) % 1f
            val x = cx + box * ((i + 0.5f) / FLAKES * 2 - 1) * 0.94f + l.thick * 0.35f * sin(time * 1.3f + i * 2f)
            val y = cy - box + size + fall * (box * 2 - size * 2)
            val d = hypot(x - cx, y - cy)
            if (d < l.hole / 2 + size || d > box - size) continue
            paint.color = SNOW_EDGE
            c.drawCircle(x, y, size + max(0.8f, l.thick * 0.07f), paint)
            paint.color = SNOW_WHITE
            c.drawCircle(x, y, size, paint)
        }
    }

    private companion object {
        const val BAR_WIDE = 0.62f   // 신호 막대 폭과 사이. 가장 큰 막대의 키에 대한 비율
        const val BAR_APART = 0.3f
        const val WAVES = 6          // 한 바퀴에 치는 파도 수. 작은 링에서도 하나하나 보이는 만큼
        const val SEA = 0.56f        // 잔잔할 때의 물 높이. 링 굵기에 대한 비율
        const val FLAKES = 16
        const val SNOW_WHITE = 0xFFF4F9FF.toInt()
        const val SNOW_EDGE = 0x8C5B7FA8.toInt()   // 흰 앱 위에서도 눈이 보이게 하는 테
    }
}
