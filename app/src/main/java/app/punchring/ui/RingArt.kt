package app.punchring.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import app.punchring.model.RingStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 링 밖으로 더 나오는 키. 링 굵기에 대한 비율 */
val RingStyle.over: Float get() = when (this) {
    RingStyle.SNOW -> 1.3f
    RingStyle.GLOW -> 0.85f
    RingStyle.WAVE -> 0.45f
    RingStyle.BLOSSOM -> 1.15f
    RingStyle.SUNFLOWER -> 0.95f
    RingStyle.BULBS -> 1.2f
    RingStyle.CAT, RingStyle.DUCKS, RingStyle.STARS -> 1.35f
    RingStyle.TRAIN -> 1.75f
    RingStyle.ROCKET -> 1f
    RingStyle.LOCK -> 1.3f
    RingStyle.ZIPPER -> 1.1f
    RingStyle.PULSE -> 1f
    RingStyle.GEAR, RingStyle.TWIST, RingStyle.PIANO -> 0.45f
    RingStyle.DONUT, RingStyle.PATCH -> 0.35f
    else -> 0.1f
}

/** 상단바에 놓는 작은 링에서 링 밖으로 더 나오는 키. 크기가 정해져 있어 덜 나올수록 가운데가 넓다 */
val RingStyle.miniOver: Float get() = when (this) {
    RingStyle.CAT, RingStyle.LOCK -> 0.75f
    RingStyle.DUCKS, RingStyle.STARS, RingStyle.PULSE -> 0.65f
    RingStyle.TRAIN, RingStyle.ROCKET -> 0.6f
    RingStyle.BLOSSOM, RingStyle.SUNFLOWER, RingStyle.GLOW, RingStyle.ZIPPER -> 0.5f
    RingStyle.SNOW, RingStyle.WAVE, RingStyle.BULBS, RingStyle.GEAR, RingStyle.TWIST, RingStyle.PIANO -> 0.45f
    else -> over
}

/** 움직이는 모양이 다음 장을 그리기까지의 틈(ms). 0 이면 멈춘 그림. 천천히 움직이는 것은 성기게 그려 배터리를 아낀다 */
val RingStyle.pace: Long get() = when (this) {
    RingStyle.WAVE, RingStyle.SNOW, RingStyle.ROCKET, RingStyle.PULSE -> 34
    RingStyle.CAT, RingStyle.DUCKS, RingStyle.TRAIN, RingStyle.GEAR, RingStyle.TWIST, RingStyle.LOCK -> 50
    RingStyle.BLOSSOM, RingStyle.STARS, RingStyle.BULBS, RingStyle.PIANO -> 66
    else -> 0
}

/**
 * 0.2 에서 더한 모양 열여섯. 그리는 동안 객체를 만들지 않는다: 붓과 길은 돌려쓰고 자리는 캔버스를 돌려서 잡는다.
 * 길이는 링 굵기를 1 로 센다. 높이 0 은 링 안쪽 가장자리, 1 은 바깥 가장자리. 비율 0..1 은 왼쪽 아래에서 시계 방향.
 * 상단바의 작은 링([mini])은 굵기 하나가 2~3dp 뿐이라, 뜻이 되는 것(머리·탈것·찬 만큼)만 크게 남기고 잔 무늬는 뺀다.
 */
internal class RingArt {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
    private val path = Path()

    private var inner = 0f
    private var t = 0f
    private var gap = 0f
    private var sweep = 0f
    private var u = 0f          // 굵기 하나가 링 둘레에서 차지하는 비율
    private var p = 0f
    private var time = 0f
    private var mini = false
    private var ink = 0
    private var pale = 0
    private var deep = 0
    private var off = 0

    /** [c] 의 원점은 링 가운데 */
    fun draw(c: Canvas, l: RingLook, gap: Float, percent: Float, color: Int, track: Int, time: Float) {
        inner = l.hole / 2; t = l.thick; this.gap = gap; sweep = 360 - gap
        u = t / ((inner + t / 2) * sweep / 180 * PI.toFloat())
        p = percent; this.time = time; ink = color; off = track; mini = l.mini
        pale = mix(color, Color.WHITE, 0.55f); deep = mix(color, Color.BLACK, 0.42f)
        when (l.style) {
            RingStyle.BLOSSOM -> blossom(c, l.outer)
            RingStyle.SUNFLOWER -> sunflower(c)
            RingStyle.CAT -> cat(c)
            RingStyle.DUCKS -> ducks(c)
            RingStyle.TRAIN -> train(c)
            RingStyle.ROCKET -> rocket(c)
            RingStyle.STARS -> stars(c)
            RingStyle.BULBS -> bulbs(c)
            RingStyle.LOCK -> lock(c)
            RingStyle.PULSE -> pulse(c)
            RingStyle.GEAR -> gear(c)
            RingStyle.TWIST -> twist(c)
            RingStyle.PIANO -> piano(c)
            RingStyle.DONUT -> donut(c)
            RingStyle.ZIPPER -> zipper(c)
            RingStyle.PATCH -> patch(c)
            else -> {}
        }
    }

    // ── 붓과 자리 ──

    private fun deg(f: Float) = 90 + gap / 2 + f * sweep
    private fun rad(f: Float) = deg(f) / 180 * PI.toFloat()
    private fun x(f: Float, h: Float) = (inner + h * t) * cos(rad(f))
    private fun y(f: Float, h: Float) = (inner + h * t) * sin(rad(f))

    private fun fill(color: Int) = paint.apply { style = Paint.Style.FILL; this.color = color }
    private fun line(color: Int, w: Float, cap: Paint.Cap = Paint.Cap.ROUND) = paint.apply { style = Paint.Style.STROKE; strokeWidth = w; strokeCap = cap; this.color = color }

    /** 비율 [f], 높이 [h] 에 원점을 두고 링 굵기를 1 로 그린다. 위(-y)는 링 바깥, 오른쪽(+x)은 차오르는 쪽 */
    private inline fun at(c: Canvas, f: Float, h: Float, block: () -> Unit) {
        c.save()
        c.rotate(deg(f) + 90); c.translate(0f, -(inner + h * t)); c.scale(t, t)
        block()
        c.restore()
    }

    /** 링을 따라 휜 띠. 비율은 0..1 로, 높이는 [lo]..[hi] */
    private fun band(c: Canvas, from: Float, to: Float, lo: Float, hi: Float, color: Int, cap: Paint.Cap = Paint.Cap.BUTT) {
        val a = max(from, 0f)
        val b = min(to, 1f)
        if (b <= a) return
        val r = inner + (lo + hi) / 2 * t
        line(color, (hi - lo) * t, cap)
        if (gap == 0f && a == 0f && b == 1f) c.drawCircle(0f, 0f, r, paint) else c.drawArc(-r, -r, r, r, deg(a), (b - a) * sweep, false, paint)
    }

    /** 끝에 탈것·머리가 붙는 모양: 0% 와 100% 에서도 [tail]·[nose] 만큼은 링 안에 들게 */
    private fun ride(tail: Float, nose: Float) = tail * u + p * (1 - (tail + nose) * u)

    private fun wave(speed: Float, shift: Float = 0f) = sin(time * speed + shift)

    // ── 자연 ──

    private val petal = Path().apply { moveTo(0f, 0f); cubicTo(-0.5f, -0.22f, -0.42f, -0.86f, -0.1f, -0.88f); lineTo(0f, -0.76f); lineTo(0.1f, -0.88f); cubicTo(0.42f, -0.86f, 0.5f, -0.22f, 0f, 0f); close() }

    /** 벚꽃 아홉 송이. 핀 만큼 배터리, 남은 가지는 봉오리. 꽃잎이 바람에 진다 */
    private fun blossom(c: Canvas, box: Float) {
        val n = if (mini) 7 else 9
        band(c, 0f, 1f, 0.38f, 0.56f, off, Paint.Cap.ROUND)
        band(c, 0f, p, 0.34f, 0.6f, BARK, Paint.Cap.ROUND)
        val soft = mix(ink, Color.WHITE, 0.42f)
        for (i in 0 until n) {
            val f = (i + 0.5f) / n
            val open = (p * n - i).coerceIn(0f, 1f)
            at(c, f, if (mini) 0.5f else if (i % 2 == 0) 0.98f else 0.86f) {
                if (open <= 0f) c.drawCircle(0f, 0f, 0.36f, fill(off))
                else {
                    val s = 0.55f + 0.45f * open
                    c.scale(s, s); c.rotate(i * 25f + 4 * wave(1.1f, i.toFloat()))
                    for (k in 0..4) { c.drawPath(petal, fill(soft)); c.drawPath(petal, line(ink, 0.09f)); c.rotate(72f) }
                    c.drawCircle(0f, 0f, 0.2f, fill(deep))
                }
            }
        }
        if (p <= 0 || mini) return
        for (i in 0 until 5) {
            val go = (time * 0.2f + i * 0.2f) % 1f
            val f = (i * 0.382f + 0.13f) % 1f * p
            val px = x(f, 1.75f) + go * t * 2.6f + t * 0.4f * wave(2f, i * 1.7f)
            val py = y(f, 1.75f) + go * t * 4.2f
            val d = hypot(px, py)
            if (d < inner + t * 0.35f || d > box - t * 0.4f || (py > 0 && abs(px) < d * sin(gap / 360 * PI.toFloat()))) continue   // 구멍과 신호 막대는 비켜 간다
            c.save(); c.translate(px, py); c.rotate(time * 90 + i * 70); c.scale(t * 0.72f, t * 0.72f); c.translate(0f, 0.45f)
            c.drawPath(petal, fill(soft)); c.drawPath(petal, line(ink, 0.14f)); c.restore()
        }
    }

    private val ray = Path().apply { moveTo(0f, 0f); cubicTo(-0.52f, -0.4f, -0.56f, -1.22f, 0f, -1.6f); cubicTo(0.56f, -1.22f, 0.52f, -0.4f, 0f, 0f); close() }

    /** 해바라기 한 송이. 카메라 구멍이 씨앗 자리다. 핀 꽃잎만큼 배터리, 나머지는 덜 핀 꽃잎 */
    private fun sunflower(c: Canvas) {
        val n = if (mini) 13 else 19
        val under = mix(ink, Color.BLACK, 0.3f)
        for (back in (if (mini) 0 else 1) downTo 0) for (i in 0 until n) {
            val f = (i + if (back == 1) 1f else 0.5f) / n
            if (f >= 1f && gap > 0) continue
            val open = (p * n - i).coerceIn(0f, 1f)
            at(c, f, 0.3f) {
                c.scale(0.55f + 0.45f * open, 0.5f + 0.5f * open)
                if (mini) c.scale(1.35f, 0.74f)
                c.drawPath(ray, fill(if (open <= 0f) off else if (back == 1) under else ink))
            }
        }
        band(c, 0f, 1f, 0f, 0.46f, SEED)
        if (mini) return
        val seeds = (1.6f / u).toInt()
        for (i in 0 until seeds) { val f = (i + 0.5f) / seeds; val h = if (i % 2 == 0) 0.13f else 0.33f; c.drawCircle(x(f, h), y(f, h), t * 0.08f, fill(SEED_DOT)) }
    }

    // ── 동물 ──

    /** 링을 감고 누운 긴 고양이. 몸이 배터리만큼 길고, 앞에는 실뭉치가 있다 */
    private fun cat(c: Canvas) {
        val f = ride(0.4f, 0.7f)
        band(c, f, 1f, 0.4f, 0.64f, off, Paint.Cap.ROUND)
        if (f < 1 - 1.9f * u) at(c, 1f, 0.55f) {
            c.drawCircle(-0.15f, 0f, 0.58f, fill(mix(off or OPAQUE, Color.WHITE, 0.18f)))
            if (mini) return@at
            line(off or OPAQUE, 0.12f)
            c.drawLine(-0.5f, -0.25f, 0.2f, 0.35f, paint); c.drawLine(-0.3f, -0.45f, 0.35f, 0.1f, paint)
        }
        val wag = wave(2.4f)
        at(c, 0f, 0.5f) {
            if (mini) c.scale(0.7f, 0.7f)
            path.rewind(); path.moveTo(0.3f, 0f)
            path.cubicTo(-0.6f, -0.05f, -0.75f, -0.9f, -0.2f + 0.2f * wag, -1.1f)
            path.cubicTo(0.1f + 0.2f * wag, -1.2f, 0.15f + 0.3f * wag, -1.4f, 0.05f + 0.42f * wag, -1.55f)
            c.drawPath(path, line(ink, 0.36f))
        }
        band(c, 0f, f, 0.06f, 0.96f, ink, Paint.Cap.ROUND)
        var s = 0.7f * u
        while (!mini && s < f - 1.5f * u) { band(c, s, s + 0.36f * u, 0.46f, 0.96f, deep); s += 1.35f * u }
        at(c, f, if (mini) 0.5f else 0.92f) {
            if (mini) c.scale(0.88f, 0.88f)
            c.rotate((270 - deg(f)) * 0.5f + 7 * wave(1.3f))   // 거꾸로 매달리지 않게 고개를 들고, 갸웃거린다
            path.rewind()
            path.moveTo(-0.84f, -0.1f); path.lineTo(-0.78f, -1.12f); path.lineTo(-0.12f, -0.66f)
            path.lineTo(0.12f, -0.66f); path.lineTo(0.78f, -1.12f); path.lineTo(0.84f, -0.1f); path.close()
            path.addOval(-0.92f, -0.76f, 0.92f, 0.8f, Path.Direction.CW)
            c.drawPath(path, line(deep, 0.16f)); c.drawPath(path, fill(ink))
            if (mini) { c.drawCircle(-0.4f, 0f, 0.24f, fill(INK)); c.drawCircle(0.4f, 0f, 0.24f, paint); return@at }
            c.drawOval(-0.42f, 0.08f, 0.42f, 0.64f, fill(pale))
            if (time % 4.2f < 0.18f) { line(INK, 0.14f); c.drawLine(-0.58f, -0.08f, -0.24f, -0.08f, paint); c.drawLine(0.24f, -0.08f, 0.58f, -0.08f, paint) }
            else { c.drawCircle(-0.4f, -0.08f, 0.18f, fill(INK)); c.drawCircle(0.4f, -0.08f, 0.18f, paint) }
            c.drawCircle(0f, 0.2f, 0.12f, fill(INK))
        }
    }

    private val duck = Path().apply {
        addOval(-0.72f, -1.0f, 0.6f, -0.1f, Path.Direction.CW)
        addCircle(0.42f, -1.22f, 0.4f, Path.Direction.CW)
        moveTo(-0.62f, -0.8f); lineTo(-1.0f, -1.12f); lineTo(-0.2f, -0.98f); close()
    }
    private val beak = Path().apply { moveTo(0.76f, -1.4f); lineTo(1.16f, -1.18f); lineTo(0.74f, -1.04f); close() }

    /** 줄지어 가는 오리 가족. 한 마리가 10%, 맨 앞이 엄마. 아직 안 찬 자리는 알이다 */
    private fun ducks(c: Canvas) {
        val n = if (mini) 5 else 10
        val lit = ceil(p * n - 0.001f).toInt()
        val water = if (mini) 0.36f else 0.26f
        band(c, 0f, 1f, 0.02f, water, off, Paint.Cap.ROUND)
        band(c, 0f, p, 0.02f, water, ink, Paint.Cap.ROUND)
        for (i in 0 until n) at(c, (i + 0.42f) / n, 0.2f) {
            if (i >= lit) c.drawOval(-0.34f, -0.92f, 0.34f, -0.06f, fill(off))
            else {
                val mom = i == lit - 1
                val s = if (mini) 0.9f else if (mom) 1.26f else 0.98f
                c.rotate(8 * wave(6f, i * 1.3f)); c.scale(s, s); c.translate(0f, -0.07f * abs(wave(6f, i * 1.3f)))
                c.drawPath(duck, fill(ink))
                c.drawPath(beak, fill(AMBER))
                c.drawCircle(0.5f, -1.28f, if (mini) 0.16f else 0.1f, fill(INK))
                if (!mini) c.drawArc(-0.45f, -0.95f, 0.2f, -0.35f, 10f, 160f, false, line(if (mom) pale else deep, 0.14f))
            }
        }
    }

    // ── 탈것 ──

    private val engine = Path().apply {
        addRoundRect(-2.2f, -1.02f, -0.06f, -0.3f, 0.2f, 0.2f, Path.Direction.CW)   // 몸통
        addRect(-2.3f, -1.5f, -1.36f, -0.3f, Path.Direction.CW)                     // 운전실
        addRect(-0.82f, -1.4f, -0.44f, -0.9f, Path.Direction.CW)                     // 굴뚝
        addRect(-0.94f, -1.56f, -0.32f, -1.32f, Path.Direction.CW)
        moveTo(-0.3f, -0.5f); lineTo(0.22f, -0.12f); lineTo(-0.4f, -0.12f); close()
    }

    /** 배터리만큼 객차를 달고 달리는 기차. 남은 길은 침목만 보인다 */
    private fun train(c: Canvas) {
        val f = ride(2.4f, 0.1f)
        band(c, 0f, 1f, 0f, 0.13f, off)
        val ties = (0.9f / u).toInt()
        if (!mini) for (i in 0..ties) { val s = (i - time * 1.2f % 1f + 1) / (ties + 1); if (s > f) band(c, s, s + 0.3f * u, 0f, 0.42f, off) }
        var to = f - 2.5f * u
        var i = 0
        while (to > 0.9f * u) {
            val from = to - 1.75f * u
            band(c, from, to, if (mini) 0.12f else 0.3f, 1.14f, if (i % 2 == 0) mix(ink, Color.WHITE, 0.35f) else ink)
            if (mini) { to = from - 0.34f * u; i++; continue }
            for (k in 0..1) band(c, from + (0.36f + 0.62f * k) * u, from + (0.77f + 0.62f * k) * u, 0.68f, 0.95f, INK)
            band(c, to, to + 0.3f * u, 0.36f, 0.5f, WHEEL)
            for (k in 0..1) wheel(c, from + (0.42f + 0.9f * k) * u, 0.2f)
            to = from - 0.28f * u; i++
        }
        at(c, if (mini) f - 1.05f * u else f, 0f) {
            if (mini) { c.scale(0.88f, 0.88f); c.translate(1.05f, 0f) }     // 길고 곧아서, 작은 원에서는 한가운데를 맞대야 꽁무니가 안 들린다
            if (!mini) for (k in 0..3) {
                val go = (time * 0.55f + k * 0.25f) % 1f
                val size = 0.2f + 0.2f * go
                val py = -1.72f - 0.16f * go
                fill(fade(PUFF_EDGE, (1 - go) * 0.7f)); c.drawCircle(-0.63f - go * 1.9f, py, size + 0.08f, paint)
                fill(fade(PUFF, 1 - go)); c.drawCircle(-0.63f - go * 1.9f, py, size, paint)
            }
            c.drawPath(engine, fill(ink))
            c.drawRect(-2.06f, -1.3f, -1.6f, -0.92f, fill(INK))
            if (mini) { c.drawCircle(-1.72f, -0.24f, 0.32f, fill(WHEEL)); c.drawCircle(-0.62f, -0.24f, 0.32f, paint); return@at }
            c.drawRect(-1.2f, -1.02f, -1.0f, -0.3f, fill(pale))
            c.drawCircle(-0.12f, -0.72f, 0.17f, fill(AMBER))
        }
        if (!mini) for (k in 0..2) wheel(c, f - (0.5f + 0.72f * k) * u, 0.24f)
    }

    private fun wheel(c: Canvas, f: Float, r: Float) { if (f > 0) at(c, f, r) { c.drawCircle(0f, 0f, r, fill(WHEEL)); c.drawCircle(0f, 0f, r * 0.4f, fill(INK)) } }

    private val hull = Path().apply { moveTo(1.3f, 0f); cubicTo(0.85f, -0.56f, 0.2f, -0.62f, -0.6f, -0.44f); lineTo(-0.6f, 0.44f); cubicTo(0.2f, 0.62f, 0.85f, 0.56f, 1.3f, 0f); close() }
    private val cone = Path().apply { moveTo(1.3f, 0f); cubicTo(1.08f, -0.27f, 0.88f, -0.4f, 0.6f, -0.49f); lineTo(0.6f, 0.49f); cubicTo(0.88f, 0.4f, 1.08f, 0.27f, 1.3f, 0f); close() }
    private val fins = Path().apply { for (s in intArrayOf(-1, 1)) { moveTo(0.1f, 0.46f * s); lineTo(-0.95f, 0.9f * s); lineTo(-0.62f, 0.2f * s); close() } }

    /** 별 사이를 나는 로켓. 지나온 길이 배터리, 끝에 고리 두른 행성이 있다 */
    private fun rocket(c: Canvas) {
        val f = ride(1.9f, 0.8f)
        val n = if (mini) 0 else (0.8f / u).toInt()
        if (mini) band(c, min(1f, f + 1.6f * u), 1f, 0.36f, 0.6f, off, Paint.Cap.ROUND)    // 별 대신 남은 길
        for (i in 0 until n) {
            val s = (i + 0.5f) / n
            if (s < f + 1.6f * u || s > 1 - 1.3f * u) continue
            c.drawCircle(x(s, 0.45f + 0.8f * (i * 0.618f % 1f)), y(s, 0.45f + 0.8f * (i * 0.618f % 1f)), t * (0.13f + 0.1f * (i * 0.37f % 1f)) * (1 + 0.45f * wave(3f, i * 1.9f)), fill(off or OPAQUE))
        }
        if (!mini && f < 1 - 3f * u) at(c, 1f, 0.8f) {
            c.rotate(-25f)
            c.drawCircle(-0.1f, 0f, 0.46f, fill(off or OPAQUE)); c.drawOval(-0.95f, -0.24f, 0.75f, 0.24f, line(off or OPAQUE, 0.13f))
        }
        val end = f - 1.1f * u
        if (end > 0) {
            path.rewind()
            val k = 90
            val mid = if (mini) 0.48f else 0.85f
            for (i in 0..k) { val s = i / k.toFloat(); val h = mid + 0.12f + 0.3f * s; if (i == 0) path.moveTo(x(0f, h), y(0f, h)) else path.lineTo(x(end * s, h), y(end * s, h)) }
            for (i in k downTo 0) { val s = i / k.toFloat(); val h = mid - 0.12f - 0.3f * s; path.lineTo(x(end * s, h), y(end * s, h)) }
            path.close()
            c.drawPath(path, fill(ink))
        }
        at(c, f, if (mini) 0.48f else 0.88f + 0.1f * wave(2.6f)) {
            c.rotate(7 * wave(2.6f, 1.2f))      // 둥실거리며 난다
            val k = 0.3f * wave(23f) + 0.2f * wave(37f, 1f)
            for (hot in 0..1) {
                val s = if (hot == 0) 1f else 0.55f
                path.rewind(); path.moveTo(-0.5f, -0.4f * s)
                path.quadTo(-1.1f, -0.42f * s, -0.6f - (1.05f + k) * s, 0f); path.quadTo(-1.1f, 0.42f * s, -0.5f, 0.4f * s); path.close()
                c.drawPath(path, fill(if (hot == 0) FLAME else GOLD))
            }
            c.drawPath(fins, fill(deep))
            c.drawPath(hull, line(deep, 0.16f)); c.drawPath(hull, fill(WHITE))
            c.drawPath(cone, fill(ink))
            c.drawCircle(0.12f, 0f, 0.24f, fill(deep))
        }
    }

    // ── 하늘과 불빛 ──

    private val spark = Path().apply {
        moveTo(0f, -1f); quadTo(0.14f, -0.14f, 1f, 0f); quadTo(0.14f, 0.14f, 0f, 1f); quadTo(-0.14f, 0.14f, -1f, 0f); quadTo(-0.14f, -0.14f, 0f, -1f); close()
    }

    /** 별을 이은 별자리. 이어진 만큼 배터리, 별은 저마다 반짝인다 */
    private fun stars(c: Canvas) {
        val high = if (mini) MINI_STAR_H else STAR_H
        val n = high.size - 1
        val edge = if (gap > 0) 0.35f * u else 0f       // 두 끝 별이 신호 막대에 닿지 않게
        val step = (1 - 2 * edge) / n
        for (lit in 0..1) for (i in 0 until n) {
            val part = if (lit == 1) (p * n - i).coerceIn(0f, 1f) else 1f
            if (part <= 0f) continue
            val a = edge + step * i
            val ax = x(a, high[i]); val ay = y(a, high[i])
            val bx = x(a + step, high[i + 1]); val by = y(a + step, high[i + 1])
            c.drawLine(ax, ay, ax + (bx - ax) * part, ay + (by - ay) * part, line(if (lit == 1) ink else off, t * if (lit == 1) 0.2f else 0.15f))
        }
        for (i in 0..n) {
            val on = p > 0 && p >= i / n.toFloat() - 0.001f
            if (gap == 0f && i == n && !on) continue
            val f = edge + step * i
            at(c, f, high[i]) {
                if (!on) c.drawCircle(0f, 0f, 0.26f, fill(off or OPAQUE))
                else {
                    val s = (if (mini) 0.76f else STAR_SIZE[i]) * (0.95f + 0.2f * wave(2.3f, i * 2.4f))
                    c.rotate(-(deg(f) + 90)); c.scale(s, s)
                    c.drawPath(spark, line(ink, 0.3f)); c.drawPath(spark, fill(ink))
                    c.scale(0.55f, 0.55f); c.drawPath(spark, fill(pale))
                }
            }
        }
    }

    private val glass = Path().apply { moveTo(-0.22f, -0.24f); cubicTo(-0.72f, -0.62f, -0.5f, -1.36f, 0f, -1.42f); cubicTo(0.5f, -1.36f, 0.72f, -0.62f, 0.22f, -0.24f); close() }

    /** 줄에 매단 꼬마전구. 켜진 만큼 배터리, 번갈아 밝아진다 */
    private fun bulbs(c: Canvas) {
        val n = if (mini) 8 else 12
        path.rewind()
        for (i in 0..n * 6) {
            val f = i / (n * 6f)
            val h = (if (mini) 0.04f else 0.14f) + 0.26f * abs(sin(f * n * PI.toFloat()))
            if (i == 0) path.moveTo(x(f, h), y(f, h)) else path.lineTo(x(f, h), y(f, h))
        }
        c.drawPath(path, line(CORD, t * 0.17f))
        for (i in 0 until n) at(c, (i + 0.5f) / n, if (mini) 0.16f else 0.4f) {
            if (mini) c.scale(1.1f, 0.9f)
            val lit = (p * n - i).coerceIn(0f, 1f)
            val flash = 0.5f + 0.5f * wave(2.6f, i * 2.1f)
            if (lit > 0 && !mini) c.drawCircle(0f, -0.85f, 0.95f, fill(fade(ink, 0.34f * flash * lit)))
            c.drawPath(glass, fill(if (lit <= 0f) off else mix(mix(off, ink, 0.35f + 0.65f * lit), Color.WHITE, 0.5f * flash * lit)))
            c.drawRoundRect(-0.26f, -0.34f, 0.26f, 0.08f, 0.08f, 0.08f, fill(CORD))
            if (lit > 0 && !mini) c.drawLine(-0.2f, -0.72f, -0.16f, -1.02f, line(fade(Color.WHITE, 0.85f), 0.13f))
        }
    }

    // ── 두근두근 ──

    private val heart = Path().apply { moveTo(0f, 1.12f); cubicTo(-1.45f, 0.2f, -0.95f, -0.92f, 0f, -0.24f); cubicTo(0.95f, -0.92f, 1.45f, 0.2f, 0f, 1.12f); close() }
    private val shackle = Path().apply { moveTo(-0.38f, 0f); lineTo(-0.38f, -0.62f); arcTo(-0.38f, -1f, 0.38f, -0.24f, 180f, 180f, false); lineTo(0.38f, 0f) }

    /** 난간에 채운 사랑의 자물쇠. 물든 사슬이 배터리이고, 그 끝에서 하트 자물쇠가 달랑거린다 */
    private fun lock(c: Canvas) {
        val f = ride(1f, 1f)
        // 앞을 보는 고리와 옆으로 선 고리가 번갈아 온다. 두 끝은 앞을 보게 홀수, 한 바퀴 이어지면 짝수
        val link = if (mini) 1.45f else 1f
        val n = (1.02f / link / u).toInt().let { if ((it % 2 == 0) == (gap > 0)) it + 1 else it }
        val shine = time * 0.45f % 1.6f * f         // 사슬을 타고 도는 빛
        for (side in 0..1) for (i in side until n step 2) {
            val s = (i + 0.5f) / n
            val lit = s < f || p == 1f
            val hot = lit && abs(s - shine) < 1.1f * u
            at(c, s, 0.5f) {
                c.scale(link, 1f)
                if (side == 0) c.drawRoundRect(-0.78f, -0.4f, 0.78f, 0.4f, 0.4f, 0.4f, line(if (hot) pale else if (lit) ink else off, 0.28f))
                else c.drawLine(-0.46f, 0f, 0.46f, 0f, line(if (hot) pale else if (lit) deep else off, 0.34f))
            }
        }
        at(c, f, if (mini) 0.6f else 0.95f) {
            if (mini) c.scale(0.85f, 0.85f)
            c.rotate(-(deg(f) + 90))                // 어디에 있어도 바로 매달린다
            c.translate(0f, -1f); c.rotate(9 * wave(2.2f)); c.translate(0f, 1f)
            c.drawPath(shackle, line(INK, 0.46f)); c.drawPath(shackle, line(pale, 0.24f))
            c.drawPath(heart, line(INK, 0.22f)); c.drawPath(heart, fill(ink))
            c.drawCircle(0f, 0.2f, 0.18f, fill(INK)); c.drawLine(0f, 0.25f, 0f, 0.52f, line(INK, 0.16f))
        }
    }

    /** 심장 박동 줄. 배터리가 있는 데까지 뛰고, 없는 데는 평평하다. 밝은 점이 줄을 따라 돈다 */
    private fun pulse(c: Canvas) {
        band(c, p, 1f, BEAT_BASE - 0.11f, BEAT_BASE + 0.11f, off, Paint.Cap.ROUND)
        if (p <= 0) return
        trace(c, 0f, p, line(ink, t * 0.3f))
        val head = time * 0.45f % 1.25f * p
        if (head < p * 1.12f) {
            trace(c, max(0f, head - 0.12f), min(head, p), line(pale, t * 0.34f))
            if (head <= p) { val h = beat(head); c.drawCircle(x(head, h), y(head, h), t * 0.34f, fill(pale)) }
        }
    }

    private val beats get() = if (mini) 4 else BEATS
    private fun swing(j: Int) = BEAT_Y[j] * if (mini) 0.78f else 1f

    private fun beat(f: Float): Float {
        val v = f * beats % 1f
        for (j in 1 until BEAT_X.size) if (v <= BEAT_X[j]) return BEAT_BASE + swing(j - 1) + (swing(j) - swing(j - 1)) * (v - BEAT_X[j - 1]) / (BEAT_X[j] - BEAT_X[j - 1])
        return BEAT_BASE
    }

    private fun trace(c: Canvas, from: Float, to: Float, brush: Paint) {
        if (to <= from) return
        path.rewind(); path.moveTo(x(from, beat(from)), y(from, beat(from)))
        for (k in 0 until beats) for (j in BEAT_X.indices) { val f = (k + BEAT_X[j]) / beats; if (f > from && f < to) path.lineTo(x(f, BEAT_BASE + swing(j)), y(f, BEAT_BASE + swing(j))) }
        path.lineTo(x(to, beat(to)), y(to, beat(to)))
        c.drawPath(path, brush)
    }

    // ── 물건 ──

    private val cog = Path().apply { moveTo(-0.66f, 0.03f); lineTo(-0.36f, -0.66f); lineTo(0.36f, -0.66f); lineTo(0.66f, 0.03f); close() }

    /** 천천히 도는 톱니바퀴. 두 끝에서는 톱니가 자라고 줄어들며 드나든다 */
    private fun gear(c: Canvas) {
        val n = max(12, (1 / (1.85f * u)).toInt() / 3 * 3)
        val turn = time * 0.4f
        val from = floor(turn)
        band(c, p, 1f, 0.02f, 0.78f, off)
        band(c, 0f, p, 0.02f, 0.78f, ink)
        for (i in 0 until n) {
            val f = (i + turn - from) / n
            val grown = if (gap > 0) min(1f, (min(f, 1 - f) / u - 0.6f) / 0.5f) else 1f
            if (grown <= 0f) continue
            val lit = f <= p
            at(c, f, 0.79f) { c.scale(1f, grown); c.drawPath(cog, fill(if (lit) ink else off)) }
            if (!mini && Math.floorMod(i - from.toInt(), 3) == 0 && grown == 1f) c.drawCircle(x(f, 0.4f), y(f, 0.4f), t * 0.19f, fill(if (lit) deep else INK))
        }
    }

    /** 두 가닥 꽈배기. 배터리만큼 꼬여 있고 남은 데는 한 줄로 풀려 있다 */
    private fun twist(c: Canvas) {
        band(c, p, 1f, 0.56f, 0.84f, off, Paint.Cap.ROUND)
        if (p <= 0) return
        val spin = time * 0.16f % 1f
        val dark = mix(ink, Color.BLACK, 0.72f)
        strand(0f, p, 1, spin); c.drawPath(path, line(dark, t * 0.58f)); c.drawPath(path, line(ink, t * 0.42f))
        strand(0f, p, -1, spin); c.drawPath(path, line(dark, t * 0.58f)); c.drawPath(path, line(pale, t * 0.4f))
        // 하나 걸러 한 번씩 위로 넘어오는 자리
        for (k in -1..turns) {
            val mid = (k + 0.25f + spin) / turns
            val a = max(0f, mid - 0.15f / turns); val b = min(p, mid + 0.15f / turns)
            if (b <= a) continue
            strand(a, b, 1, spin); c.drawPath(path, line(dark, t * 0.58f, Paint.Cap.BUTT)); c.drawPath(path, line(ink, t * 0.42f, Paint.Cap.BUTT))
        }
    }

    private val turns get() = if (mini) 5 else TURNS

    private fun strand(from: Float, to: Float, side: Int, spin: Float) {
        path.rewind()
        val n = ceil((to - from) * 150).toInt().coerceAtLeast(3)
        for (i in 0..n) {
            val f = from + (to - from) * i / n
            val calm = min(1f, min(f, p - f) / (1.1f * u)).coerceAtLeast(0f)
            val h = 0.7f + side * 0.5f * calm * cos((f * turns - spin) * 2 * PI.toFloat())
            if (i == 0) path.moveTo(x(f, h), y(f, h)) else path.lineTo(x(f, h), y(f, h))
        }
    }

    /** 건반 세 옥타브(작은 링은 한 옥타브). 물든 건반이 배터리이고, 그 안에서 저절로 곡이 흐른다 */
    private fun piano(c: Canvas) {
        val n = if (mini) 7 else 21
        val lit = ceil(p * n).toInt()
        val key = if (lit > 0) TUNE[floor(time / 0.32f).toInt() % TUNE.size] % lit else -1
        val pad = 0.06f * u
        val black = mix(ink, Color.BLACK, 0.7f)
        for (i in 0 until n) {
            val a = i / n.toFloat() + pad
            val b = (i + 1f) / n - pad
            band(c, a, b, 0f, 1.4f, off)
            band(c, a, min(b, p), if (i == key) 0.12f else 0f, 1.4f, if (i == key) mix(ink, Color.WHITE, if (mini) 0.45f else 0.75f) else ink)
        }
        val half = (if (mini) 0.42f else 0.29f) * u
        for (i in 1 until n) if (i % 7 != 0 && i % 7 != 3) band(c, i / n.toFloat() - half, i / n.toFloat() + half, 0.6f, 1.44f, black)
    }

    /** 설탕 옷 입은 도넛. 옷이 덮인 만큼 배터리 */
    private fun donut(c: Canvas) {
        band(c, 0f, 1f, 0f, 1.32f, CRUST, Paint.Cap.ROUND)
        band(c, 0f, 1f, 0.14f, 1.12f, DOUGH, Paint.Cap.ROUND)
        if (p <= 0) return
        path.rewind()
        val n = ceil(p * 120).toInt().coerceAtLeast(4)
        for (i in 0..n) { val f = p * i / n; val h = 1.08f + 0.13f * sin(f * 88) + 0.05f * sin(f * 41); if (i == 0) path.moveTo(x(f, h), y(f, h)) else path.lineTo(x(f, h), y(f, h)) }
        for (i in n downTo 0) { val f = p * i / n; val h = 0.2f + 0.08f * sin(f * 71 + 1); path.lineTo(x(f, h), y(f, h)) }
        path.close()
        path.addCircle(x(p, 0.64f), y(p, 0.64f), t * 0.46f, Path.Direction.CW)
        path.addCircle(x(0f, 0.64f), y(0f, 0.64f), t * 0.46f, Path.Direction.CW)
        c.drawPath(path, fill(ink))
        val count = ((if (mini) 0.62f else 1.02f) / u).toInt()
        for (i in 0 until count) {
            val f = (i + 0.5f) / count
            if (f > p) break
            at(c, f, 0.42f + 0.46f * (i * 0.618f % 1f)) { c.rotate(i * 67f); c.drawLine(-0.2f, 0f, 0.2f, 0f, line(when (i % 3) { 0 -> WHITE; 1 -> GOLD; else -> pale }, if (mini) 0.26f else 0.2f)) }
        }
    }

    private val slider = Path().apply { moveTo(-0.62f, 0.1f); lineTo(0.72f, -0.12f); lineTo(0.72f, -1.18f); lineTo(-0.62f, -1.34f); close() }

    /** 지퍼. 잠근 데까지가 배터리이고, 그 앞은 벌어져 있다 */
    private fun zipper(c: Canvas) {
        val f = ride(0.6f, 0.7f)
        val step = (if (mini) 1.3f else 0.8f) * u
        val tooth = (if (mini) 0.39f else 0.24f) * u      // 이 하나 폭의 절반
        band(c, 0f, f, 1.06f, 1.3f, deep)
        band(c, 0f, f, 0f, 0.12f, deep)
        var i = 0
        while (true) {
            val s = (i + 0.5f) * step
            if (s > 1f) break
            if (s < f) {
                band(c, s - tooth, s + tooth, 0.5f, 1.08f, ink)
                band(c, s + step / 2 - tooth, s + step / 2 + tooth, 0.1f, 0.72f, pale)
            } else {
                band(c, s - tooth, s + tooth, 0.0f, 0.4f, off)
                val h = part(s - f)
                band(c, s - tooth, s + tooth, 0.72f + h, 1.12f + h, off)
            }
            i++
        }
        at(c, f, 0f) {
            c.translate(0f, -0.04f)
            c.drawPath(slider, line(INK, 0.2f)); c.drawPath(slider, fill(WHITE))
            if (mini) { c.drawCircle(0.04f, -0.64f, 0.34f, fill(ink)); return@at }
            c.drawRoundRect(-0.26f, -2.0f, 0.3f, -0.62f, 0.2f, 0.2f, line(INK, 0.2f)); c.drawRoundRect(-0.26f, -2.0f, 0.3f, -0.62f, 0.2f, 0.2f, fill(ink))
            c.drawCircle(0.02f, -0.86f, 0.12f, fill(INK))
        }
    }

    /** 지퍼 앞이 벌어지는 정도 */
    private fun part(d: Float) = (d / (3f * u)).coerceIn(0f, 1f).let { it * (2 - it) } * if (mini) 0.3f else 0.62f

    /** 세모 헝겊을 이어 붙인 조각보. 물든 조각이 배터리 */
    private fun patch(c: Canvas) {
        val n = if (mini) 14 else 22
        val last = if (gap == 0f) n else n - 1
        for (i in 0 until last) {
            val lit = (p * last - i).coerceIn(0f, 1f)
            path.rewind()
            for (k in 0..2) { val f = (i + k).toFloat() / n; val h = if ((i + k) % 2 == 0) 0.04f else 1.34f; if (k == 0) path.moveTo(x(f, h), y(f, h)) else path.lineTo(x(f, h), y(f, h)) }
            path.close()
            c.drawPath(path, fill(off))
            if (lit > 0) c.drawPath(path, fill(fade(when (i % 5) { 0 -> ink; 1 -> pale; 2 -> deep; 3 -> mix(ink, Color.WHITE, 0.28f); else -> mix(ink, Color.BLACK, 0.2f) }, 0.35f + 0.65f * lit)))
            c.drawPath(path, line(INK, t * 0.1f))
        }
    }

    private companion object {
        const val OPAQUE = 0xFF000000.toInt()
        const val INK = 0xFF14171C.toInt()        // 눈·창문처럼 어떤 색 위에서도 어두운 점
        const val WHITE = 0xFFF6F8FB.toInt()
        const val AMBER = 0xFFFFB02E.toInt()
        const val GOLD = 0xFFFFE08A.toInt()
        const val FLAME = 0xFFFF7A2E.toInt()
        const val BARK = 0xFF8E6A54.toInt()
        const val SEED = 0xFF7A4A24.toInt()
        const val SEED_DOT = 0xFFC08A4A.toInt()
        const val CRUST = 0xFF8A562C.toInt()
        const val DOUGH = 0xFFB98350.toInt()
        const val WHEEL = 0xFF8892A0.toInt()
        const val CORD = 0xFF6F7988.toInt()
        const val PUFF = 0xFFE9EDF2.toInt()
        const val PUFF_EDGE = 0xFF7E8896.toInt()
        const val BEATS = 6
        const val BEAT_BASE = 0.55f
        const val TURNS = 7
        val BEAT_X = floatArrayOf(0f, 0.3f, 0.38f, 0.46f, 0.52f, 0.6f, 0.69f, 0.75f, 0.85f, 0.94f, 1f)
        val BEAT_Y = floatArrayOf(0f, 0f, 0.24f, 0f, -0.12f, 1.24f, -0.42f, 0f, 0.3f, 0f, 0f)
        val STAR_H = floatArrayOf(0.95f, 1.25f, 0.8f, 1.2f, 0.86f, 1.28f, 0.8f, 1.22f, 0.84f, 1.24f, 0.95f)
        val MINI_STAR_H = floatArrayOf(0.48f, 0.65f, 0.42f, 0.65f, 0.42f, 0.65f, 0.48f)
        val STAR_SIZE = floatArrayOf(0.6f, 0.82f, 0.62f, 0.78f, 0.7f, 0.84f, 0.62f, 0.8f, 0.68f, 0.8f, 0.6f)
        val TUNE = intArrayOf(0, 2, 4, 7, 4, 2, 9, 7, 5, 4, 2, 11, 9, 7, 14, 12)
    }
}

/** 안 찬 자리: 색을 살짝 남긴 어두운 띠. 밝은 앱·어두운 앱 위에서 다 보인다. */
internal fun track(color: Int) = fade(mix(color, 0xFF20242C.toInt(), 0.62f), 0.72f)
internal fun fade(color: Int, a: Float) = (color and 0xFFFFFF) or ((a * 255).toInt() shl 24)
internal fun mix(a: Int, b: Int, t: Float) = Color.rgb(
    (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
    (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
    (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
)
