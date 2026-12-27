package app.punchring.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import app.punchring.model.RingStyle
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

fun save(b: Bitmap, name: String) {
    val f = File("../shots/$name.png").apply { parentFile!!.mkdirs() }
    f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

/** 링 모양을 진짜 크기(폴드 겉화면 구멍 약 66px)와 5배로 그려 shots/ 에 남긴다 */
@RunWith(RobolectricTestRunner::class)
class RingShots {
    private val painter = RingPainter()
    private fun name(s: RingStyle) = org.robolectric.RuntimeEnvironment.getApplication().getString(s.label)
    private val base = RingLook(RingStyle.SOLID, 0xFF4F8CFF.toInt(), 72f, 9f, 0.68f, true, 3)

    private fun sheet(name: String, looks: List<Pair<String, RingLook>>, draw: (Canvas, Float, Float, RingLook) -> Unit) {
        val cell = 700
        val rows = (looks.size + 3) / 4
        val b = Bitmap.createBitmap(cell * 4, cell * rows, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f }
        looks.forEachIndexed { i, (label, l) ->
            val x = i % 4 * cell.toFloat(); val y = i / 4 * cell.toFloat()
            val light = (i / 4 + i) % 2 == 1
            val bg = Paint().apply { color = if (light) Color.WHITE else 0xFF16181C.toInt() }
            c.drawRect(x, y, x + cell, y + cell, bg)
            c.save(); c.translate(x + 320, y + 330); c.scale(5f, 5f)
            c.drawCircle(0f, 0f, l.hole / 2 - 3, Paint(Paint.ANTI_ALIAS_FLAG))
            draw(c, 0f, 0f, l); c.restore()
            c.drawCircle(x + 630, y + 70, l.hole / 2 - 3, Paint(Paint.ANTI_ALIAS_FLAG))
            draw(c, x + 630, y + 70, l)
            text.color = if (light) Color.BLACK else Color.WHITE
            c.drawText(label, x + 24, y + 676, text)
        }
        save(b, name)
    }

    @Test fun styles() = sheet("ring-styles", RingStyle.entries.map { name(it) to base.copy(style = it) }) { c, x, y, l -> painter.draw(c, x, y, l, 0.9f) }

    @Test fun full() = sheet("ring-styles-full", RingStyle.entries.map { name(it) + " 100%, 신호 끔" to base.copy(style = it, percent = 1f, bars = false, color = 0xFF35C46A.toInt()) }) { c, x, y, l -> painter.draw(c, x, y, l, 2.4f) }

    @Test fun states() = sheet("ring-states", listOf(
        "보통 68%" to base,
        "충전 82%" to base.copy(color = 0xFF35C46A.toInt(), percent = 0.82f, signal = 4),
        "부족 12%" to base.copy(color = 0xFFFF5247.toInt(), percent = 0.12f, signal = 1),
        "카메라·마이크" to base.copy(color = PRIVACY_COLOR, lamp = true),
        "3%" to base.copy(color = 0xFFFF5247.toInt(), percent = 0.03f, signal = 0),
        "48%" to base.copy(percent = 0.48f), "52%" to base.copy(percent = 0.52f), "굵기 20" to base.copy(thick = 20f),
    )) { c, x, y, l -> painter.draw(c, x, y, l, 0.9f) }

    @Test fun gauge() = sheet("ring-gauge", listOf(0, 7, 55, 100).map { "$it%" to base.copy(percent = it / 100f) }) { c, x, y, l -> painter.drawGauge(c, x, y, l, l.percent) }

    /** 신호 0~4, 아주 작은 구멍, 가늘거나 굵은 링, 막대를 끈 링 */
    @Test fun signals() = sheet("ring-signal", (0..4).map { "신호 $it" to base.copy(signal = it) } +
        (0..4).map { "작은 구멍 40px, 신호 $it" to base.copy(hole = 40f, thick = 6f, signal = it) } + listOf(
        "굵기 3" to base.copy(thick = 3f), "굵기 30" to base.copy(thick = 30f),
        "막대 끔 68%" to base.copy(bars = false), "막대 끔 3%" to base.copy(bars = false, percent = 0.03f),
        "막대 끔 97%" to base.copy(style = RingStyle.GRADIENT, bars = false, percent = 0.97f), "막대 끔 1%" to base.copy(style = RingStyle.GRADIENT, bars = false, percent = 0.01f),
    )) { c, x, y, l -> painter.draw(c, x, y, l, 0.9f) }

    /** docs/styles.png 의 밑그림. 이름과 함께 한 장에, 밝은·어두운 바탕을 번갈아. 폭을 1400 으로 줄여 싣는다 */
    @Test fun doc() {
        val colors = longArrayOf(
            0xFF4F8CFF, 0xFFA678FF, 0xFF1FC7B0, 0xFF35C46A, 0xFFFF9248, 0xFF4F8CFF, 0xFF35C2F0, 0xFF4F8CFF, 0xFFFF6FA5, 0xFFFFD23F, 0xFFFF9248, 0xFFFFD23F,
            0xFF1FC7B0, 0xFFFF5247, 0xFFA678FF, 0xFFFF9248, 0xFFFF6FA5, 0xFFFF5247, 0xFF35C2F0, 0xFFA6D93B, 0xFF4F8CFF, 0xFFFF6FA5, 0xFF1FC7B0, 0xFFA678FF,
        )
        val b = Bitmap.createBitmap(2100, 1680, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 38f; textAlign = Paint.Align.CENTER }
        for ((i, s) in RingStyle.entries.withIndex()) {
            val x = i % 6 * 350f; val y = i / 6 * 420f; val light = (i / 6 + i) % 2 == 1
            c.drawRect(x, y, x + 350, y + 420, Paint().apply { color = if (light) Color.WHITE else 0xFF16181C.toInt() })
            c.save(); c.translate(x + 175, y + 178); c.scale(2.35f, 2.35f)
            c.drawCircle(0f, 0f, 33f, Paint(Paint.ANTI_ALIAS_FLAG)); painter.draw(c, 0f, 0f, base.copy(style = s, color = colors[i].toInt()), 0.9f); c.restore()
            text.color = if (light) 0xFF16181C.toInt() else Color.WHITE
            c.drawText(name(s), x + 175, y + 386, text)
        }
        save(b, "doc-styles")
    }

    /** 고를 수 있는 색 어느 것으로도 찬 끝이 보이는지 */
    @Test fun gradients() = sheet("ring-gradient-colors", listOf(
        "하늘" to 0xFF35C2F0, "청록" to 0xFF1FC7B0, "초록" to 0xFF35C46A, "연두" to 0xFFA6D93B, "노랑" to 0xFFFFD23F, "귤색" to 0xFFFF9248,
        "빨강" to 0xFFFF5247, "분홍" to 0xFFFF6FA5, "보라" to 0xFFA678FF, "흰색" to 0xFFFFFFFF, "검정" to 0xFF000000, "파랑 6%" to 0xFF4F8CFF,
    ).map { (name, color) -> name to base.copy(style = RingStyle.GRADIENT, color = color.toInt(), percent = if ('%' in name) 0.06f else 0.68f) }) { c, x, y, l -> painter.draw(c, x, y, l, 0.9f) }

    @Test fun waves() = sheet("ring-waves", listOf(0.04f, 0.3f, 0.68f, 1f).flatMap { p -> listOf(0f, 0.8f).map { "${(p * 100).toInt()}%, ${it}초" to base.copy(style = RingStyle.WAVE, percent = p, signal = (it * 10).toInt()) } }) { c, x, y, l -> painter.draw(c, x, y, l, l.signal / 10f) }

    // ── 0.2 새 모양 ──

    private val arts = RingStyle.entries.filter { it > RingStyle.SNOW }
    private fun at(style: RingStyle, percent: Float) = base.copy(style = style, percent = percent, color = when { percent <= 0.2f -> 0xFFFF5247; percent == 1f -> 0xFF35C46A; else -> 0xFF4F8CFF }.toInt())

    /** 줄마다 모양 하나. [cells] 는 배터리·시각·밝은 바탕인지. 5배 아래에 진짜 크기를 같이 둔다 */
    private fun table(name: String, styles: List<RingStyle>, cells: List<Triple<Float, Float, Boolean>>, zoom: Float = 5f) {
        val cell = (126 * zoom).toInt(); val high = cell + 130
        val b = Bitmap.createBitmap(cell * cells.size, high * styles.size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val lens = Paint(Paint.ANTI_ALIAS_FLAG)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 34f }
        styles.forEachIndexed { row, s -> cells.forEachIndexed { col, (percent, time, light) ->
            val x = col * cell.toFloat(); val y = row * high.toFloat()
            c.drawRect(x, y, x + cell, y + high, Paint().apply { color = if (light) Color.WHITE else 0xFF16181C.toInt() })
            for ((cx, cy, k) in listOf(Triple(x + cell / 2f, y + cell / 2f, zoom), Triple(x + cell - 70, y + high - 66, 1f))) {
                c.save(); c.translate(cx, cy); c.scale(k, k)
                c.drawCircle(0f, 0f, 33f, lens); painter.draw(c, 0f, 0f, at(s, percent), time); c.restore()
            }
            text.color = if (light) Color.BLACK else Color.WHITE
            c.drawText("${name(s)} ${(percent * 100).toInt()}%" + if (time != 0.9f) " ${time}초" else "", x + 20, y + high - 30, text)
        } }
        save(b, name)
    }

    @Test fun artLevels() = arts.chunked(4).forEachIndexed { i, four ->
        table("art-levels-${i + 1}", four, listOf(0.05f to false, 0.5f to false, 1f to false, 0.05f to true, 0.5f to true, 1f to true).map { (p, light) -> Triple(p, 0.9f, light) })
    }

    @Test fun artMotion() = arts.filter { it.pace > 0 }.chunked(4).forEachIndexed { i, four ->
        table("art-motion-${i + 1}", four, listOf(0.3f, 1.1f, 2.4f).flatMap { listOf(Triple(0.68f, it, false), Triple(0.68f, it, true)) }.sortedBy { it.third })
    }

    /** 신호 막대를 꺼서 틈이 닫힌 링(위젯도 이 모습) */
    @Test fun artClosed() = sheet("art-closed", arts.map { name(it) + " 68%" to at(it, 0.68f).copy(bars = false) }) { c, x, y, l -> painter.draw(c, x, y, l, 0.9f) }

    /** 찬 만큼 켜진 자리가 늘고, 그림이 창(outer)을 넘거나 카메라 구멍을 덮지 않는다 */
    @Test fun artReads() {
        val size = 260; val mid = size / 2f
        val wrong = LinkedHashSet<String>()
        for (style in arts) for (bars in listOf(true, false)) for (thick in listOf(5f, 9f, 20f)) for (time in listOf(0.3f, 0.9f, 7.7f)) {
            var last = -1
            for (p in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
                val l = base.copy(style = style, percent = p, bars = bars, thick = thick, signal = 0)
                val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                painter.draw(Canvas(b), mid, mid, l, time)
                var lit = 0; var over = 0.0; var into = 0.0
                for (y in 0 until size) for (x in 0 until size) {
                    val c = b.getPixel(x, y); if (Color.alpha(c) < 40) continue
                    val d = Math.hypot(x + 0.5 - mid, y + 0.5 - mid)
                    val far = maxOf(Math.abs(x + 0.5 - mid), Math.abs(y + 0.5 - mid))
                    if (far > l.outer + 0.5) over = maxOf(over, far - l.outer)
                    if (d < 33) into = maxOf(into, 33 - d)
                    // 켜진 자리: 고른 색 계열(파랑)이 또렷한 점
                    if (Color.blue(c) > 170 && Color.blue(c) - Color.red(c) > 40) lit++
                }
                if (over > 0) wrong += "$style 굵기 $thick, $p, ${time}초: 창을 %.1f 넘는다".format(over)
                if (into > 0.12 * thick) wrong += "$style 굵기 $thick, $p, ${time}초: 구멍을 %.1f 덮는다".format(into)
                if (lit <= last) wrong += "$style 막대 $bars 굵기 $thick, ${time}초: $p 에서 켜진 자리가 안 늘었다 $lit <= $last"
                last = lit
            }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** 진짜 크기만 모은 표. 그대로 보면 폰에서 보는 크기다 */
    @Test fun artRealSize() {
        val b = Bitmap.createBitmap(120 * 8, 110 * RingStyle.entries.size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFF16181C.toInt()); c.drawRect(480f, 0f, 960f, b.height.toFloat(), Paint().apply { color = Color.WHITE })
        RingStyle.entries.forEachIndexed { row, s -> for (col in 0 until 8) {
            val x = col * 120 + 60f; val y = row * 110 + 55f
            c.drawCircle(x, y, 33f, Paint(Paint.ANTI_ALIAS_FLAG))
            painter.draw(c, x, y, at(s, listOf(0.05f, 0.3f, 0.5f, 1f)[col % 4]), 0.9f)
        } }
        save(b, "art-real-size")
    }

    /** 한 칸 늘 때마다 켜진 자리가 넓어지고, 끄면 틈까지 링이 이어진다 */
    @Test fun signalReads() {
        fun lit(l: RingLook): Int {
            val size = 200; val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            painter.draw(Canvas(b), 100f, 100f, l, 0f)
            return (0 until size * size).count { b.getPixel(it % size, it / size) == l.color }
        }
        for (hole in listOf(40f, 72f)) for (thick in listOf(3f, 9f, 30f)) {
            val counts = (0..4).map { lit(base.copy(hole = hole, thick = thick, signal = it, percent = 0f)) }
            assertEquals(0, counts[0])
            for (i in 1..4) assertTrue("구멍 $hole 굵기 $thick: $counts", counts[i] > counts[i - 1])
        }
        val b = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        painter.draw(Canvas(b), 100f, 100f, base.copy(bars = false, percent = 1f), 0f)
        for (a in 0 until 360 step 5) assertEquals("$a", base.color, Math.toRadians(a.toDouble()).let { b.getPixel((100 + 40.5 * Math.cos(it)).toInt(), (100 + 40.5 * Math.sin(it)).toInt()) })
    }
}
