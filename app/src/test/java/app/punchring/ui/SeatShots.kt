package app.punchring.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.Display
import android.view.DisplayCutout
import android.view.RoundedCorner
import android.view.View
import android.view.WindowManager
import app.punchring.R
import app.punchring.core.Fact
import app.punchring.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDisplay
import kotlin.math.hypot

/** 진짜 폰처럼 모서리가 둥근 화면. Display 는 시험끼리 나눠 쓰므로 robolectric.properties 에서 모두에게 씌우고, 처음에는 네모다 */
@Implements(Display::class)
class RoundDisplay : ShadowDisplay() {
    @Implementation fun getRoundedCorner(at: Int): RoundedCorner? = (each?.get(at) ?: radius).let { if (it > 0) RoundedCorner(at, it, 0, 0) else null }
    /** 모서리마다 다르게 하려면 [each] */
    companion object { var radius = 0; var each: List<Int>? = null }
}

/** 0.3 에서 더한 자리: 옆 글자 여럿, 아래 자리, 상단바 끝, 폴드8 안쪽을 돌렸을 때 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "ko-rKR-w360dp-h760dp-420dpi", shadows = [RealTextUtils::class])
class SeatShots : Rig() {
    @org.junit.After fun square() { RoundDisplay.radius = 0; RoundDisplay.each = null }
    private val d get() = service.resources.displayMetrics.density
    private val w get() = service.resources.displayMetrics.widthPixels
    private val h get() = service.resources.displayMetrics.heightPixels

    /** 이름, 화면, 구멍 가운데(화면에 대한 비율이나 끝에서 dp) */
    private class Screen(val name: String, val q: String, val at: (Float, Float) -> Pair<Float, Float>)
    private val narrow = Screen("360", "w360dp-h760dp-port") { w, _ -> w / 2 to 17f }
    private val out = Screen("out", "w475dp-h751dp-port") { w, _ -> w / 2 to 18f }
    private val land = Screen("land", "w932dp-h699dp-land") { w, _ -> w * 0.53f to 18f }
    private val tall = Screen("tall", "w699dp-h932dp-port") { _, h -> 18f to h * 0.47f }
    private val tallRight = Screen("tall-right", "w699dp-h932dp-port") { w, h -> w - 18f to h * 0.53f }
    private val turned = Screen("turned", "w932dp-h699dp-land") { w, h -> w * 0.47f to h - 18f }
    private val all = listOf(narrow, out, land, tall, tallRight, turned)

    private fun on(s: Screen, lang: String = "ko-rKR", radius: Int = 36) {
        overlay.release()
        RuntimeEnvironment.setQualifiers("$lang-${s.q}-420dpi")
        val (x, y) = s.at(w / d, h / d)
        val r = Rect(((x - 12) * d).toInt(), ((y - 12) * d).toInt(), ((x + 12) * d).toInt(), ((y + 12) * d).toInt())
        lens = RectF(r)
        val none = Rect()
        shadowOf(service.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0))
            .setDisplayCutout(DisplayCutout(Insets.NONE, none, r, none, none, Insets.NONE))
        RoundDisplay.radius = (radius * d).toInt()
        Prefs(service).setFit(Prefs.screenOf(service), Fit(0, 0, 6, 9), Mount.CAMERA)
        overlay.show(); idle()
    }

    private fun params(i: Int) = windows()[i].layoutParams as WindowManager.LayoutParams
    private fun shot(i: Int): Bitmap {
        val v = windows()[i]; val p = params(i)
        v.measure(View.MeasureSpec.makeMeasureSpec(p.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(p.height, View.MeasureSpec.EXACTLY)); v.layout(0, 0, p.width, p.height)
        return Bitmap.createBitmap(p.width, p.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
    }

    /** 창이 화면 안이고, 그림이 창 끝에서 안 잘리고, 둥근 모서리에 안 깎이고, 링과 카메라에 안 겹친다 */
    private fun clean(what: String, i: Int, alone: Boolean = true) {
        if (windows()[i].visibility != View.VISIBLE) return
        val p = params(i); val b = shot(i)
        assertTrue("$what 창 $i 가 화면 안: ${p.x},${p.y} ${p.width}x${p.height} / ${w}x$h", p.x >= 0 && p.x + p.width <= w)
        val ring = params(2); val look = (windows()[2] as RingView).look!!
        val rx = ring.x + field(2, "cx"); val ry = ring.y + field(2, "cy")
        val r = RoundDisplay.radius
        for (y in 0 until b.height) for (x in 0 until b.width) {
            if (Color.alpha(b.getPixel(x, y)) < 60) continue
            val sx = x + p.x; val sy = y + p.y
            val at = "$what 창 $i 의 그림 $sx,$sy"
            assertTrue("$at 이 화면 밖", sy in 0 until h)
            assertTrue("$at 이 창 끝에 닿았다", i == 2 || x > 0 && y > 0 && x < b.width - 1 && y < b.height - 1)
            val ox = maxOf(r - sx, sx - (w - r), 0); val oy = maxOf(r - sy, sy - (h - r), 0)
            assertTrue("$at 이 둥근 모서리에 깎인다", hypot(ox.toFloat(), oy.toFloat()) <= r + 1)
            if (alone && i == 0) assertTrue("$at 이 링에 겹친다", hypot(sx - rx, sy - ry) >= look.hole / 2 + look.thick)
            if (alone && i == 0) assertTrue("$at 이 카메라에 겹친다", lens!!.run { hypot(sx - centerX(), sy - centerY()) } >= lens!!.width() / 2)
        }
    }
    private fun field(i: Int, name: String) = org.robolectric.util.ReflectionHelpers.getField<Float>(windows()[i], name)

    private fun full() = Prefs(service).apply {
        leftItems = listOf(SideItem.CLOCK, SideItem.FULL_DATE, SideItem.CONNECTION_ICON, SideItem.CARRIER)
        rightItems = listOf(SideItem.BATTERY, SideItem.DATA_SPEED, SideItem.STATUS_ICONS, SideItem.HEAT)
        belowItems = listOf(SideItem.DAYS_LEFT, SideItem.SOUND, SideItem.NOTICE_COUNT, SideItem.WEEKDAY)
        dayDate = java.time.LocalDate.now().toEpochDay().toInt() + 12; dayName = "제주도 가족 여행"; myText = "오늘도 천천히 그러나 끝까지"
        Hub.update { it.copy(noticeCount = 7, carrier = "SKT", dnd = true, btAudio = true, bytesPerSec = 1_234_567, tempC = 31f) }
    }

    @Test fun rows() {
        full()
        for (s in all) for (size in listOf(13, 24)) {
            Prefs(service).textSize = size; on(s)
            val name = "${s.name}-$size"
            clean(name, 0); clean(name, 2)
            shoot("seat-1-$name", if (s in listOf(narrow, out, land)) 110 else (h / d).toInt(), light = size == 13)
            assertTrue("$name 아래 자리는 늘 쓸모 있다", seen("below").isNotEmpty())
            if (size == 13 && s == narrow) { assertEquals(4, seen("below").size); assertTrue(seen("left").size in 2..3) }
            if (size == 13 && s == land) assertEquals(listOf(4, 4, 4), listOf("left", "right", "below").map { seen(it).size })
            if (s == tall) assertEquals("왼쪽에는 자리가 없다", emptyList<String>(), seen("left"))
        }
    }

    /** 내려오는 아이콘이 아래 글과 안 겹치고, 화면 끝에서도 안 잘린다 */
    @Test fun drops() {
        full(); Prefs(service).barCharging = false
        for (s in listOf(narrow, tall, tallRight, turned)) for (mount in if (s == narrow) Mount.entries else listOf(Mount.CAMERA)) {
            Prefs(service).mount = mount; on(s); idle(500)
            Hub.blip(Blip.ChargeStart(68, 25f)); idle(500)
            clean("${s.name} $mount 와트", 0); shoot("seat-2-drop-${s.name}-${mount.name.lowercase()}", if (s == narrow) 110 else (h / d).toInt())
            idle(2000); clean("${s.name} $mount 돌아온 글", 0)
        }
    }

    // ── 상단바 끝 ──

    private val looks get() = (windows()[2] as RingView).look!!

    /** 저장된 위치·크기가 어떻든 링은 제 쪽 화면 안에, 상단바보다 크지 않게 */
    @Test fun barBounds() {
        for (bar in listOf(63f, 84f, 110f)) for (width in listOf(945f, 1247f, 1835f, 2447f)) for (corner in listOf(0f, 60f, 130f)) for (style in RingStyle.entries) for (bars in listOf(true, false)) for (end in listOf(true, false))
            for (dx in listOf(-2000, -60, 0, 60, 2000)) for (dy in listOf(-300, 0, 300)) for (grow in listOf(-60, 0, 80)) for (thick in listOf(2, 7, 30)) {
                val s = barSeat(end, Fit(dx, dy, grow, thick), style, bars, width, bar, corner, 2.625f)
                val r = RingLook(style, 0, s.hole, s.thick, 0f, bars, 0, mini = true).outer
                val what = "$style 끝 $end 막대 $bars 폭 $width 상단바 $bar 모서리 $corner $dx,$dy,$grow,$thick → ${s.cx},${s.cy} $r"
                assertTrue(what, r * 2 <= bar + 0.01f && s.hole >= 15 && s.cx - r >= 0 && s.cx + r <= width && s.cy - r >= 0)
                assertTrue(what, if (end) s.cx - r > width / 2 else s.cx + r < width / 2)
                if (dy == 0) assertTrue(what, s.cy + r <= bar + 0.01f)
                val x = if (end) width - s.cx else s.cx
                if (corner > s.cy && corner > x) assertTrue("$what 모서리", hypot(corner - x, corner - s.cy) + r <= corner + 0.1f)
            }
    }

    /** 눈금 안에서는 1 만 밀어도 링이 그만큼 움직이고, 눈금을 벗어난 값은 눈금 끝과 같다 */
    @Test fun barReach() {
        for (bar in listOf(63f, 90f)) for (corner in listOf(0f, 95f)) for (style in RingStyle.entries) for (end in listOf(true, false)) for (from in listOf(Fit(0, 0, 0, 7), Fit(60, -40, 30, 3), Fit(-900, 900, -90, 90))) {
            fun at(f: Fit) = barSeat(end, f, style, true, 945f, bar, corner, 2.625f)
            fun check(name: String, r: IntRange, put: (Int) -> Fit, read: (RingSeat) -> Float) {
                val what = "$name $style 끝 $end 상단바 $bar 모서리 $corner $from → $r"
                for (v in listOf(r.first, r.last - 1)) assertEquals("$what, $v 에서 한 칸", 1f, kotlin.math.abs(read(at(put(v + 1))) - read(at(put(v)))), 0.01f)
                for ((last, over) in listOf(r.first to r.first - 500, r.last to r.last + 500)) assertEquals("$what, 벗어난 $over", read(at(put(last))), read(at(put(over))), 1.01f)
            }
            val r = at(from).reach!!
            check("좌우", r.dx, { from.copy(dx = it) }) { it.cx }; check("위아래", r.dy, { from.copy(dy = it) }) { it.cy }
            check("크기", r.grow, { from.copy(grow = it) }) { it.hole }; check("굵기", r.thick, { from.copy(thick = it) }) { it.thick }
        }
    }

    /** 배터리 숫자가 링 가운데에 있으면 옆 글자에서는 빠진다. 아래 자리와 카메라 둘레는 그대로고, 미리보기도 같다 */
    @Test fun batteryOnce() {
        Prefs(service).apply { leftItems = listOf(SideItem.BATTERY, SideItem.WEEKDAY); rightItems = leftItems; belowItems = listOf(SideItem.BATTERY) }
        for (mount in Mount.entries) for (inside in Inside.entries) {
            Prefs(service).apply { this.mount = mount; this.inside = inside }; on(land)
            val stage = StageView(service); stage.layout(0, 0, (328 * d).toInt(), (116 * d).toInt())
            stage.show(Hub.state, Prefs(service))
            for ((what, side) in listOf("링" to windows()[0], "미리보기" to org.robolectric.util.ReflectionHelpers.getField<View>(stage, "side"))) {
                val beside = seen("left", side) + seen("right", side)
                assertEquals("$what $mount $inside $beside", when { mount == Mount.CAMERA -> 2; inside == Inside.BATTERY -> 0; else -> 1 }, beside.count { it == "68%" })
                assertEquals("$what $mount $inside 나머지는 그대로", if (mount == Mount.CAMERA) 2 else 1, beside.count { it.endsWith("요일") })
                assertEquals("$what $mount $inside", listOf("68%"), seen("below", side))
            }
        }
    }

    /** README 에 싣는 그림: 상단바 끝에 놓은 링, 옆·아래 글자, 폰 상태 카드 */
    @Test fun doc() {
        val at = java.time.ZonedDateTime.of(2026, 12, 23, 20, 48, 0, 0, java.time.ZoneId.systemDefault())
        Prefs(service).apply { dayDate = at.toLocalDate().toEpochDay().toInt() + 12; dayName = "제주도"; tap = Tap.PHONE }
        Hub.update { it.copy(noticeCount = 3, btAudio = true) }
        fun scene(mount: Mount, left: List<SideItem>, right: List<SideItem>, below: List<SideItem>) {
            Prefs(service).apply { this.mount = mount; leftItems = left; rightItems = right; belowItems = below }
            on(narrow); idle(100)
            fun labels(items: List<SideItem>) = items.map { sideLabel(service, it, Hub.state, Prefs(service), at.toInstant().toEpochMilli()) }
            (windows()[0] as SideView).texts(labels(left), labels(right), labels(below), Color.WHITE)   // 시각을 늘 같게
        }
        val wide = 564; val zoom = wide / w.toFloat(); val gap = 24; val line = 60
        scene(Mount.CAMERA, listOf(), listOf(), listOf())
        bar.openFacts { facts(charging = false).filter { it.label != service.getString(R.string.core_fact_volts) } }; idle(400)
        val card = snap(((params(1).y + params(1).height) / d).toInt() + 14, light = true)
        val tall = (card.height * zoom).toInt(); val half = (tall - line) / 2
        scene(Mount.BAR_START, listOf(), listOf(SideItem.CLOCK, SideItem.FULL_DATE), listOf()); val corner = snap((half / zoom / d).toInt() + 1, light = true)
        scene(Mount.CAMERA, listOf(SideItem.CLOCK, SideItem.WEEKDAY), listOf(SideItem.BATTERY, SideItem.NOTICE_COUNT, SideItem.CONNECTION_ICON), listOf(SideItem.DAYS_LEFT, SideItem.STATUS_ICONS)); val many = snap((half / zoom / d).toInt() + 1, light = false)

        val b = Bitmap.createBitmap(1200, gap + tall + line, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 1200f, b.height.toFloat(), 0xFFBBD3E6.toInt(), 0xFFF1E3D3.toInt(), Shader.TileMode.CLAMP) })
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF16181C.toInt(); textSize = 26f; textAlign = Paint.Align.CENTER }
        fun put(shot: Bitmap, x: Int, y: Int, high: Int, name: String) = c.frame(shot, x, y, wide, high, name, ink)
        put(corner, gap, gap, half, "화면 왼쪽 위에 놓은 링"); put(many, gap, gap + half + line, half, "옆과 아래에 여러 글자"); put(card, gap * 2 + wide, gap, tall, "링을 누르면 나오는 폰 상태")
        save(b, "doc-new")
    }

    private fun Canvas.frame(shot: Bitmap, x: Int, y: Int, wide: Int, high: Int, name: String, ink: Paint) {
        val zoom = wide / shot.width.toFloat()
        save(); clipPath(Path().apply { addRoundRect(x.toFloat(), y.toFloat(), x + wide.toFloat(), y + high.toFloat(), 32f, 32f, Path.Direction.CW) })
        translate(x.toFloat(), y.toFloat()); scale(zoom, zoom); drawBitmap(shot, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG)); restore()
        drawText(name, x + wide / 2f, y + high + 39f, ink)
    }

    /** README 에 싣는 그림: 진행 중인 일의 알약과 카드 */
    @Test fun docLive() {
        Prefs(service).apply { leftItems = listOf(); rightItems = listOf() }
        on(narrow); idle(100)
        val wide = 564; val gap = 24; val line = 60; val low = 52; val highs = listOf(198, 230)     // 줄마다 카드 키
        val shots = listOf(Triple(ringingCall().copy(photo = face), "걸려 온 전화", true), Triple(call().copy(photo = face), "통화", false), Triple(route(), "길 안내", false), Triple(delivery(), "배달", true)).mapIndexed { i, (x, name, light) ->
            Hub.setLive(listOf(x)); idle(); val pill = snap(low, light); bar.expand(); idle(400); val card = snap(highs[i / 2], light); bar.collapse(true); idle(); Triple(pill, card, name)
        }
        fun px(dp: Int) = (dp * d * wide / w).toInt()
        val b = Bitmap.createBitmap(1200, gap + highs.sumOf { px(low) + 12 + px(it) + line }, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 1200f, b.height.toFloat(), 0xFFBBD3E6.toInt(), 0xFFF1E3D3.toInt(), Shader.TileMode.CLAMP) })
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF16181C.toInt(); textSize = 26f; textAlign = Paint.Align.CENTER }
        shots.forEachIndexed { i, (pill, card, name) ->
            val x = gap + i % 2 * (wide + gap); val y = gap + highs.take(i / 2).sumOf { px(low) + 12 + px(it) + line }; val high = highs[i / 2]
            c.frame(pill, x, y, wide, px(low), "", ink); c.frame(card, x, y + px(low) + 12, wide, px(high), name, ink)
        }
        save(b, "doc-live")
    }

    /** 전화·길 안내·진행의 알약과 카드가 어느 자리, 어느 말, 큰 글자에서도 안 잘린다 */
    @Test fun liveCards() {
        for (scale in listOf(1f, 1.5f)) for (lang in listOf("ko-rKR", "en-rUS")) for (s in listOf(narrow, out, land, tall, tallRight, turned)) for (mount in if (s in listOf(narrow, land)) Mount.entries else listOf(Mount.CAMERA)) {
            RuntimeEnvironment.setFontScale(scale); Prefs(service).mount = mount; on(s, lang)
            for (place in CardPlace.entries) for (x in listOf(ringingCall(), call(), route(), delivery(), download())) {
                Prefs(service).cardPlace = place; Hub.setLive(listOf(x, notice())); idle()
                val name = "$lang $scale ${s.name} $mount $place ${x.id}"
                inScreen("$name 알약"); if (scale == 1f && lang == "ko-rKR" && place == CardPlace.OVER_RING && x.id in listOf("nav", "call")) shoot("live-4-pill-${s.name}-${mount.name.lowercase()}-${x.id}${if ((x as? Live.Call)?.incoming == true) "-in" else ""}", if (s in listOf(narrow, out, land)) 60 else (h / d).toInt())
                bar.expand(); idle(400); inScreen("$name 카드")
                val v = windows()[1]; val p = params(1); v.measure(View.MeasureSpec.makeMeasureSpec(p.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(p.height, View.MeasureSpec.EXACTLY)); v.layout(0, 0, p.width, p.height)
                val asks = org.robolectric.util.ReflectionHelpers.getField<android.view.ViewGroup>(bar, "asks"); val card = asks.parent as View
                assertTrue("$name 단추가 카드 안", asks.childCount > 0 && asks.bottom <= card.height - 16 * d + 1)
                if (scale == 1f && lang == "ko-rKR" && (place == CardPlace.OVER_RING || s == tall) && x.id in listOf("call", "nav")) shoot("live-4-${s.name}-${mount.name.lowercase()}-${place.name.lowercase()}-${x.id}${if ((x as? Live.Call)?.incoming == true) "-in" else ""}", if (s in listOf(narrow, out, land)) 260 else (h / d).toInt())
                if (scale == 1.5f && lang == "en-rUS" && s == narrow && mount == Mount.CAMERA && place == CardPlace.OVER_RING) shoot("live-5-big-en-${x.id}${if ((x as? Live.Call)?.incoming == true) "-in" else ""}", 340)
                bar.collapse(true); idle()
            }
            Hub.setLive(emptyList()); idle()
        }
        RuntimeEnvironment.setFontScale(1f)
    }

    /** 짧은 알약이 어느 화면, 어느 자리, 어떤 링 크기, 큰 글자에서도 규칙대로다: 양옆에 자리가 있으면 구멍이 한가운데, 없으면 넓은 쪽에 모은다 */
    @Test fun shortPills() {
        still()
        val near = Screen("near", "w360dp-h760dp-port") { w, _ -> w / 2 + 14f to 17f }        // 구멍이 가운데서 조금 벗어난 폰
        val side = Screen("side", "w360dp-h760dp-port") { w, _ -> w - 78f to 17f }            // 60dp 는 안 되지만 나눌 수는 있는 자리
        val edge = Screen("edge", "w360dp-h760dp-port") { w, _ -> 24f to 17f }
        val shots = LinkedHashMap<String, Bitmap>()
        for (scale in listOf(1f, 1.5f)) for (s in all + near + side + edge) for (mount in if (s in listOf(narrow, land)) Mount.entries else listOf(Mount.CAMERA)) for ((size, fit) in listOf("" to Fit(0, 0, 6, 9), " 큰 링" to Fit(0, 0, 60, 20), " 작은 링" to Fit(0, 0, -14, 3))) {
            val both = mount == Mount.CAMERA && s != tall && s != tallRight && s != edge
            if (size != "" && (!both || s == side)) continue
            RuntimeEnvironment.setFontScale(scale); Prefs(service).mount = mount; on(s)
            if (mount == Mount.CAMERA) { Prefs(service).setFit(Prefs.screenOf(service), fit); idle(100) }
            for (x in listOf(music(), notice(), notice().copy(title = "김수한무거북이와두루미"), ringingCall(), call(3725), route(), delivery(), download(100), Live.Timer(endsAt = now + 86_300_000, totalMs = 86_400_000))) for (time in if (mount == Mount.CAMERA) listOf("") else listOf("12:34", "1:19")) {
                Hub.setLive(listOf(x)); idle(); bar.clock = time       // 상단바 자리에서는 시각의 자릿수가 값의 자리를 바꾼다
                val name = "$scale ${s.name} $mount$size ${x.id} $time"
                inScreen(name)
                if (both) balanced(name) else assertTrue("$name 글 한도", inner<View>("pillText").layoutParams.width <= 44 * d + 1)
                lens?.takeIf { mount != Mount.CAMERA }?.let { l -> assertTrue("$name 카메라를 덮지 않는다", params(1).let { p -> p.x + p.width <= l.left || p.x >= l.right }) }
                val text = inner<android.widget.TextView>("pillText"); val wide = text.paint.measureText(text.text.toString())
                if (x !is Live.Notice && x !is Live.Music && (both || text.text[0].isDigit())) assertTrue("$name 가 잘렸다: ${text.text} $wide / ${text.layoutParams.width}", wide <= text.layoutParams.width + 0.5f || !both && text.layoutParams.width == 0)
                if (x.id in listOf("music", "nav", "call") && s != turned && s != out && s != land) snap(if (s == tall || s == tallRight) (h / d).toInt() else 60, light = true).let { b ->
                    // 링 둘레만 오려 모은다
                    val ww = (300 * d).toInt(); val hh = (60 * d).toInt(); val c = Bitmap.createBitmap(ww, hh, Bitmap.Config.ARGB_8888)
                    Canvas(c).drawBitmap(b, -(inner<Float>("cx") - ww / 2).coerceIn(0f, (b.width - ww).toFloat()), -(inner<Float>("cy") - hh / 2).coerceIn(0f, (b.height - hh).toFloat()), null)
                    shots["$name"] = c
                }
            }
            Hub.setLive(emptyList()); idle()
        }
        RuntimeEnvironment.setFontScale(1f)
        for ((n, part) in listOf("1" to shots.filterKeys { it.startsWith("1.0") }, "big" to shots.filterKeys { it.startsWith("1.5") })) {
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 24f; color = Color.BLACK }; val ww = (300 * d).toInt(); val hh = (60 * d).toInt()
            val b = Bitmap.createBitmap(3 * (ww + 10), (hh + 40) * ((part.size + 2) / 3), Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(0xFFB9C0C8.toInt())
            part.entries.forEachIndexed { i, (name, x) -> c.drawBitmap(x, i % 3 * (ww + 10f), i / 3 * (hh + 40f) + 32, null); c.drawText(name, i % 3 * (ww + 10f) + 6, i / 3 * (hh + 40f) + 24, ink) }
            save(b, "short-3-seats-$n")
        }
    }

    /** README 에 실을 만한 그림: 위는 짧은 알약, 아래는 긴 알약 */
    @Test fun docPills() {
        Prefs(service).apply { leftItems = listOf(); rightItems = listOf() }; still()
        on(narrow); idle(100)
        val song = music().copy(art = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).also { b -> Canvas(b).drawRoundRect(0f, 0f, 300f, 300f, 75f, 75f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = android.graphics.BitmapShader(art(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }) })
        val xs = listOf(song.copy(title = "봄비 내리는 저녁"), notice().copy(icon = mark(Color.WHITE, 0xFF2F7DD1.toInt(), R.drawable.ic_notice, 34), title = "김민지 팀장님"))
        val wide = 564; val gap = 24; val line = 60; val low = 52; val high = (low * d * wide / w).toInt()
        val b = Bitmap.createBitmap(1200, gap + 2 * (high + line), Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 1200f, b.height.toFloat(), 0xFFBBD3E6.toInt(), 0xFFF1E3D3.toInt(), Shader.TileMode.CLAMP) })
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF16181C.toInt(); textSize = 26f; textAlign = Paint.Align.CENTER }
        for ((row, length) in BarLength.entries.withIndex()) {
            Prefs(service).barLength = length; idle(100)
            xs.forEachIndexed { i, x -> Hub.setLive(listOf(x)); idle(); c.frame(snap(low, light = i == 0), gap + i * (wide + gap), gap + row * (high + line), wide, high, service.getString(length.label), ink) }
        }
        save(b, "doc-pills")
    }

    @Test fun barRows() {
        full()
        for (mount in listOf(Mount.BAR_START, Mount.BAR_END)) for (s in listOf(narrow, out, land, tall)) for (size in listOf(13, 24)) {
            Prefs(service).apply { this.mount = mount; textSize = size; inside = if (size == 13) Inside.BATTERY else Inside.LINK }
            on(s)
            val name = "${s.name}-${mount.name.lowercase()}-$size"
            clean(name, 0); clean(name, 2); shoot("seat-3-$name", 110, light = size == 13)
            val clock = Regex("\\d+:\\d\\d")
            val row = seen(if (mount == Mount.BAR_START) "right" else "left")
            assertTrue("$name 시각은 링 바로 옆에 한 번만: $row", (if (mount == Mount.BAR_START) row.first() else row.last()).matches(clock) && row.count { it.matches(clock) } == 1)
            assertTrue("바깥쪽 자리는 비운다", seen(if (mount == Mount.BAR_START) "left" else "right").isEmpty())
            assertTrue(looks.mini && looks.outer * 2 <= barHeight(service))
            assertTrue("누르는 자리는 48dp", params(2).width >= 48 * d - 1 || params(2).x == 0)
        }
    }

    private val song get() = music().copy(title = "아주 긴 제목의 노래 이름이 들어갑니다", shuffle = Knob.ON, repeat = Knob.OFF)

    /** 알약에는 시각이 남고, 알약·카드·목록이 화면 안쪽으로만 펼쳐지며 카메라 밑으로 글이 안 들어간다 */
    @Test fun barCards() {
        full(); Prefs(service).barWave = true
        for (mount in listOf(Mount.BAR_START, Mount.BAR_END)) for (s in listOf(narrow, land)) for (place in CardPlace.entries) {
            Prefs(service).apply { this.mount = mount; cardPlace = place }
            on(s)
            val name = "${s.name}-${mount.name.lowercase()}"
            Hub.setLive(listOf(song, notice())); idle()
            inScreen("$name 알약"); assertTrue("$name 알약이 카메라를 덮지 않는다", params(1).run { x + width <= lens!!.left || x >= lens!!.right })
            if (place == CardPlace.OVER_RING) shoot("seat-4-pill-$name", 60)
            bar.expand(); idle(400); inScreen("$name $place 카드")
            if (place == CardPlace.OVER_RING) {
                shoot("seat-4-card-$name", 300)
                for (v in listOf("source", "count")) org.robolectric.util.ReflectionHelpers.getField<View>(bar, v).let { v -> val l = params(1).x + v.left; assertTrue("$name 머리글이 카메라 밑", v.width == 0 || l + v.width <= lens!!.left || l >= lens!!.right) }
            }
            bar.collapse(); idle(400)
            Hub.setLive(emptyList()); idle()
            bar.openShelf(listOf(notice(), notice().copy(id = "n2"))); idle(400); inScreen("$name $place 목록"); bar.collapse(); idle(400)
        }
    }
    private fun inScreen(what: String) = params(1).run { assertTrue("$what $x,$y ${width}x$height / ${w}x$h", x >= 0 && y >= 0 && x + width <= w && y + height <= h && height > 20 * d) }

    /** 펼친 화면을 돌려도 카드가 온전하다. 구멍이 맨 아래로 가면 위로 자란다 */
    @Test fun turnedCards() {
        full(); Prefs(service).belowItems = listOf(SideItem.DAYS_LEFT)
        for (s in listOf(tall, tallRight, turned)) for (place in CardPlace.entries) {
            Prefs(service).cardPlace = place; on(s)
            Hub.setLive(listOf(song, notice())); idle(); inScreen("${s.name} 알약"); if (place == CardPlace.OVER_RING) shoot("seat-5-pill-${s.name}", (h / d).toInt())
            bar.expand(); idle(400); inScreen("${s.name} $place 카드"); shoot("seat-5-${s.name}-${place.name.lowercase()}", (h / d).toInt())
            val card = org.robolectric.util.ReflectionHelpers.getField<View>(bar, "card")
            assertTrue("${s.name} $place 카드가 안 눌렸다 ${card.height / d}", card.height > 200 * d)
            assertEquals("${s.name} $place 카드에 덮인 아래 글이 비치지 않는다", place == CardPlace.BOTTOM && s != turned, org.robolectric.util.ReflectionHelpers.getField<Boolean>(windows()[0], "showBelow"))
            bar.collapse(); idle(400); Hub.setLive(emptyList()); idle()
            assertTrue(org.robolectric.util.ReflectionHelpers.getField<Boolean>(windows()[0], "showBelow"))
        }
    }

    /** 숨기기·자국 막기·게이지·충전 움직임·길게 누르기·아래로 쓸기가 상단바 끝에서도 같다 */
    @Test fun barWorks() {
        Prefs(service).apply { mount = Mount.BAR_START; longPress = LongPress.NOTICES }
        on(narrow); idle(100); val ring = windows()[2] as RingView
        ring.measure(View.MeasureSpec.makeMeasureSpec(params(2).width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(params(2).height, View.MeasureSpec.EXACTLY)); ring.layout(0, 0, params(2).width, params(2).height)
        Hub.blip(Blip.Gauge(Blip.Gauge.Kind.VOLUME, 100)); idle(600); shoot("seat-6-gauge", 90); idle(2000)
        Hub.blip(Blip.ChargeStart(68, 25f)); idle(100); assertTrue(ring.ticks); idle(3000); shoot("seat-6-bar", 90); idle(100); assertFalse(ring.ticks)
        ring.performLongClick(); idle(400); assertTrue(bar.expanded); inScreen("쌓인 알림"); shoot("seat-6-shelf", 260); bar.collapse(); idle(400)
        val opened = shadowOf(service).globalActionsPerformed
        fun drag(end: Int) { touch(0, 30f, 10f, ring); for (i in 1..6) touch(2, 30f, 10f + 30 * i, ring); touch(end, 30f, 190f, ring); idle(500) }
        drag(3); assertTrue("시스템이 넘겨받으면 우리는 안 연다", opened.isEmpty() && !bar.expanded)
        drag(1); assertEquals(1, opened.size); assertFalse(bar.expanded)
        overlay.setHidden(true); idle(); assertTrue(windows().all { it.visibility == View.GONE }); overlay.setHidden(false); idle()
        assertTrue(windows()[0].isShown && ring.isShown)
        Prefs(service).antiBurn = true; idle(); clean("자국 막기", 2); clean("자국 막기", 0)
    }

    /** 24가지 모양을 상단바 크기로: 진짜 크기의 4배, 밝고 어두운 바탕, 낮은 상단바와 높은 상단바 */
    @Test fun barStyles() {
        full(); Prefs(service).mount = Mount.BAR_START; on(narrow)
        for ((name, high) in listOf("24dp" to 63f, "34dp" to 90f)) {
            val cw = 290; val ch = high.toInt() + 8
            val b = Bitmap.createBitmap(cw * 4, ch * 24, Bitmap.Config.ARGB_8888); val c = Canvas(b)
            RingStyle.entries.forEachIndexed { row, style -> for (col in 0..3) {
                val light = col % 2 == 1
                val s = RingState(battery = listOf(12, 50, 68, 100)[col], signal = 3, link = Link.WIFI, charging = col == 3)
                Prefs(service).style = style; Prefs(service).textColor = if (col == 1) Color.BLACK else Color.WHITE
                val seat = barSeat(false, Fit(0, 0, 0, 7), style, true, 945f, high, 0f, d)
                val v = RingView(service); v.look = ringLook(s, Prefs(service), seat.hole, seat.thick); v.inside(insideLabel(service, s, Prefs(service)), Prefs(service).textColor)
                v.center(50f, high / 2); v.layout(0, 0, 100, high.toInt())
                val side = SideView(service); side.show(s, Prefs(service)); side.place(50f, high / 2, v.look!!.beside, Span(0f, 280f), Span(0f, 280f))
                side.layout(0, 0, cw, high.toInt())
                c.save(); c.translate(col * cw.toFloat(), row * ch.toFloat()); c.clipRect(0, 0, cw, ch); c.drawColor(if (light) Color.WHITE else 0xFF16181C.toInt())
                c.translate(0f, 4f); side.draw(c); v.draw(c); c.restore()
            } }
            save(b, "seat-7-styles-$name")
        }
        Prefs(service).apply { style = RingStyle.SOLID; textColor = Color.WHITE }
    }

    /** 상단바 크기에서도 찬 만큼 켜진 자리가 늘고, 링 밖으로 안 넘치고, 가운데 숫자 자리를 안 덮는다 */
    @Test fun barStyleReads() {
        val painter = RingPainter(); val size = 120; val mid = size / 2f
        val wrong = LinkedHashSet<String>()
        for (style in RingStyle.entries) for (bars in listOf(true, false)) for (bar in listOf(63f, 90f)) for (thick in listOf(5, 7, 10)) for (time in listOf(0.3f, 0.9f, 7.7f)) {
            val seat = barSeat(false, Fit(0, 0, 0, thick), style, bars, 945f, bar, 0f, 2.625f)
            var last = -1
            for (p in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
                val l = RingLook(style, 0xFF4F8CFF.toInt(), seat.hole, seat.thick, p, bars, 0, mini = true)
                val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888); painter.draw(Canvas(b), mid, mid, l, time)
                var lit = 0; var over = 0f; var into = 0f
                for (y in 0 until size) for (x in 0 until size) {
                    val c = b.getPixel(x, y); if (Color.alpha(c) < 40) continue
                    val r = hypot(x + 0.5f - mid, y + 0.5f - mid)
                    if (r > l.outer + 0.7f) over = maxOf(over, r - l.outer)
                    if (r < l.hole / 2) into = maxOf(into, l.hole / 2 - r)
                    if (Color.blue(c) > 170 && Color.blue(c) - Color.red(c) > 40) lit++
                }
                val what = "$style 막대 $bars 상단바 $bar 굵기 $thick, $p, ${time}초"
                if (over > 0) wrong += "$what: 링을 %.1f 넘는다".format(over)
                if (into > 0.3f * l.hole / 2 + 0.5f) wrong += "$what: 가운데를 %.1f 덮는다(반지름 %.1f)".format(into, l.hole / 2)
                if (lit <= last) wrong += "$what: 켜진 자리가 안 늘었다 $lit <= $last"
                last = lit
            }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    // ── 짧게 누르기 ──

    /** 폰에서 나오는 그대로의 글(core/PhoneFacts). 값만 정해 둔다 */
    private fun facts(charging: Boolean = true, battery: Int = 68): List<Fact> {
        fun s(id: Int, vararg a: Any) = service.getString(id, *a)
        fun size(gb: Double) = android.text.format.Formatter.formatShortFileSize(service, (gb * 1e9).toLong())
        return listOfNotNull(
            Fact(s(R.string.core_fact_battery), "$battery%"), if (charging) Fact(s(R.string.core_fact_full_in), minutes(service, 72)) else null,
            Fact(s(if (charging) R.string.core_fact_power_in else R.string.core_fact_power_out), watts(if (charging) 25f else 1.4f)),
            Fact(s(R.string.core_fact_volts), "4.21V"), Fact(s(R.string.core_fact_heat), "31.0°C"),
            Fact(s(R.string.core_fact_storage), s(R.string.core_fact_left, size(128.0), size(256.0))), Fact(s(R.string.core_fact_ram), s(R.string.core_fact_left, size(5.1), size(12.0))),
            Fact(s(R.string.core_fact_link), "Wi-Fi · " + s(R.string.core_fact_signal, 3)), Fact(s(R.string.core_fact_up), s(R.string.core_fact_days, 3, 4)),
        )
    }

    /** 울리는 타이머 > 열린 카드 > 바 > 고른 일. 고른 일이 없고 길게 누르기도 없으면 비켜 준다 */
    @Test fun taps() {
        on(narrow); val ring = windows()[2]
        fun blocked() = params(2).flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0
        Prefs(service).longPress = LongPress.NONE; idle(1000); assertFalse(blocked())
        for (t in listOf(Tap.TO_START, Tap.PHONE)) { Prefs(service).tap = t; idle(); assertTrue("$t", blocked()) }
        if (app.punchring.core.PhoneFacts.read(service).isEmpty()) { ring.performClick(); idle(400); assertFalse("알 수 있는 것이 없으면 안 연다", bar.showing) }
        // 폰 상태 카드
        var now = facts(); var reads = 0
        fun open() { bar.openFacts { reads++; now }; idle(400) }
        open(); assertTrue(bar.showing && bar.expanded); shoot("seat-8-facts", 460); inScreen("폰 상태")
        val rows = org.robolectric.util.ReflectionHelpers.getField<android.widget.LinearLayout>(bar, "rows")
        assertEquals(now.size, rows.childCount); val first = rows.getChildAt(0)
        now = facts(battery = 69); idle(2100)
        assertSame("값만 바꾼다", first, rows.getChildAt(0)); assertEquals("배터리, 69%", first.contentDescription)
        Hub.setLive(listOf(notice())); idle(); assertEquals("알림이 와도 보던 카드는 그대로", View.VISIBLE, org.robolectric.util.ReflectionHelpers.getField<View>(bar, "list").visibility)
        ring.performClick(); idle(400); assertFalse(bar.expanded); val was = reads; idle(5000); assertEquals("닫으면 그만 읽는다", was, reads)
        assertTrue("바가 있으면 그 카드", bar.showing); ring.performClick(); idle(400)
        assertEquals(View.VISIBLE, org.robolectric.util.ReflectionHelpers.getField<View>(bar, "head").visibility); bar.collapse(); idle(400)
        Hub.setLive(emptyList()); idle()
        Hub.update { it.copy(timer = Live.Timer(endsAt = this.now, totalMs = 1000, ringing = true)) }; idle()
        ring.performClick(); idle(400); assertEquals(listOf("silenceTimer"), calls); assertFalse(bar.showing)
        Hub.update { it.copy(timer = null) }
        open(); overlay.setHidden(true); idle(); assertFalse("숨으면 닫힌다", bar.showing); overlay.setHidden(false)
        RuntimeEnvironment.setFontScale(1.5f)
        for ((n, s, m) in listOf(Triple("big", narrow, Mount.CAMERA), Triple("turned", turned, Mount.CAMERA), Triple("bar", narrow, Mount.BAR_END))) {
            Prefs(service).mount = m; on(s, if (n == "bar") "en-rUS" else "ko-rKR")
            now = facts()
            open(); inScreen("폰 상태 $n"); shoot("seat-8-facts-$n", (h / d).toInt(), light = n != "bar"); assertTrue("$n: 화면이 되면 다 보인다", peek() == null); bar.collapse(true); idle()
        }
        // 카드 아래로 자리가 모자라면 넘친다. 줄 하나가 걸쳐 보여 더 있는 줄 안다
        for ((n, s) in listOf("tall" to tall, "low" to Screen("low", "w780dp-h360dp-land") { w, _ -> w / 2 to 17f }, "short" to Screen("short", "w360dp-h560dp-port") { w, _ -> w / 2 to 17f })) {
            Prefs(service).mount = Mount.CAMERA; on(s); now = facts()
            open(); inScreen("폰 상태 $n"); shoot("seat-8-facts-$n", (h / d).toInt()); assertTrue("$n: ${peek()}", peek()!! in 0.3f..0.8f); bar.collapse(true); idle()
        }
        RuntimeEnvironment.setFontScale(1f)
    }

    /** 카드에서 잘려 보이는 줄이 얼마나 보이나(0..1). 다 보이면 null */
    private fun peek(): Float? {
        val list = org.robolectric.util.ReflectionHelpers.getField<android.widget.ScrollView>(bar, "list"); val rows = list.getChildAt(0) as android.view.ViewGroup
        return (0 until rows.childCount).map { rows.getChildAt(it) }.firstOrNull { it.bottom > list.height }?.let { (list.height - it.top).toFloat() / it.height }
    }

    /** 상단바 끝에 놓아 안 그리는 쪽에 타이머가 있으면 매초 깨어나지 않는다 */
    @Test fun idleTimer() {
        val tick = org.robolectric.util.ReflectionHelpers.getField<Runnable>(overlay, "everySecond")
        Prefs(service).apply { leftItems = listOf(SideItem.TIMER_LEFT); rightItems = listOf() }
        for ((mount, want) in listOf(Mount.CAMERA to true, Mount.BAR_START to false, Mount.BAR_END to true)) {
            Prefs(service).mount = mount; on(narrow); Hub.update { it.copy(timer = Live.Timer(endsAt = this.now + 60_000, totalMs = 60_000)) }; idle(100)
            assertEquals("$mount", want, windows()[0].handler.hasCallbacks(tick))
        }
        Hub.update { it.copy(timer = null) }
    }

    /** 손으로 고친 설정 파일의 터무니없는 값: 링은 화면 안에 남고 창 크기가 0 이하(시스템이 화면만큼으로 안다)가 되지 않는다 */
    @Test fun wildFits() {
        full()
        for (s in listOf(narrow, tall)) for (mount in Mount.entries) for (dx in listOf(-5000, 5000)) for (dy in listOf(-5000, 5000)) for (grow in listOf(-500, 500)) {
            Prefs(service).mount = mount; on(s); Prefs(service).setFit(Prefs.screenOf(service), Fit(dx, dy, grow, 100)); idle(100)
            val what = "${s.name} $mount $dx,$dy,$grow"
            for (i in listOf(0, 2)) params(i).run { assertTrue("$what 창 $i ${width}x$height", width > 0 && height > 0) }
            assertTrue(what, params(2).x + field(2, "cx") in 0f..w.toFloat() && params(2).y + field(2, "cy") in 0f..h.toFloat())
        }
    }

    // ── 돌리기 ──

    /** 가로와 세로를 따로 쓰면 돌릴 때 새 값으로, 따로 안 쓰면 그대로. 홈과 함께 나누면 넷 */
    @Test fun splitTall() {
        on(land)
        Prefs(service).style = RingStyle.DOTS; Prefs(service).splitTall = true
        Prefs(service, false, true).apply { style = RingStyle.CAT; mount = Mount.BAR_END; belowItems = listOf(SideItem.WEEKDAY) }; idle(300)
        assertEquals(RingStyle.DOTS, looks.style); assertFalse(looks.mini)
        fun turn(s: Screen) { RuntimeEnvironment.setQualifiers("ko-rKR-${s.q}-420dpi"); overlay.relayout(); idle(300) }
        turn(tall); assertEquals(RingStyle.CAT, looks.style); assertTrue(looks.mini); assertEquals(1, seen("below").size)
        turn(land); assertEquals(RingStyle.DOTS, looks.style); assertFalse(looks.mini); assertEquals(0, seen("below").size)
        Prefs(service).splitHome = true; Prefs(service, true, true).style = RingStyle.GEAR; Prefs(service, true, false).style = RingStyle.PIANO; idle(300)
        Hub.update { it.copy(home = true) }; idle(500); assertEquals(RingStyle.PIANO, looks.style)
        turn(tall); assertEquals(RingStyle.GEAR, looks.style)
        Hub.update { it.copy(home = false) }; idle(500); assertEquals(RingStyle.CAT, looks.style)
        turn(narrow); assertEquals("접은 화면은 세로라도 상관없다", RingStyle.DOTS, looks.style)
    }

    /** 홈에서는 카메라 둘레, 앱에서는 상단바 끝 */
    @Test fun mountByPlace() {
        on(narrow); Prefs(service).splitHome = true; Prefs(service).mount = Mount.BAR_START; idle(500)
        assertTrue(looks.mini); val x = params(2).x
        Hub.update { it.copy(home = true) }; idle(500); assertFalse(looks.mini); assertTrue(params(2).x > x)
        Hub.update { it.copy(home = false) }; idle(500); assertTrue(looks.mini); assertEquals(x, params(2).x)
    }

    // ── 미리보기 ──

    private fun side(stage: StageView) = org.robolectric.util.ReflectionHelpers.getField<View>(stage, "side")
    private fun rowsOf(side: View) = listOf("left", "right", "below").map { seen(it, side) }

    /** 미리보기에는 폰에서 진짜로 나오는 글만 나온다 */
    @Test fun stageIsHonest() {
        full()
        for (s in all) for (mount in Mount.entries) for (size in listOf(13, 24)) {
            Prefs(service).apply { this.mount = mount; textSize = size }; on(s)
            val stage = StageView(service); stage.layout(0, 0, (328 * d).toInt(), (116 * d).toInt()); stage.show(Hub.state, Prefs(service))
            assertEquals("${s.name} $mount $size", rowsOf(windows()[0]), rowsOf(side(stage)))
            assertEquals("${s.name} $mount $size 왼쪽", s == tall && mount == Mount.CAMERA, stage.crowded(true)); assertEquals("${s.name} $mount $size 오른쪽", s == tallRight && mount == Mount.CAMERA, stage.crowded(false))
            if (mount == Mount.CAMERA && size == 13) save(Bitmap.createBitmap(stage.width, stage.height, Bitmap.Config.ARGB_8888).also { stage.draw(Canvas(it)) }, "seat-9-honest-${s.name}")
        }
        // 아직 아무것도 안 골랐어도 안다
        Prefs(service).apply { mount = Mount.CAMERA; leftItems = listOf(); rightItems = listOf() }; on(tall)
        StageView(service).run { show(Hub.state, Prefs(service)); assertTrue(crowded(true)); assertFalse(crowded(false)) }
    }

    /** 안 들고 있는 방향의 탭: 같은 화면을 돌렸을 때의 구멍·모서리로 셈한 것이 정말 돌렸을 때와 같다 */
    @Test fun turnedAhead() {
        full()
        fun now(s: Screen, turn: Int) { on(s); shadowOf(service.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0)).setRotation(turn) }
        for ((from, turn, to) in listOf(Triple(land, 0, tall), Triple(tall, 1, land), Triple(turned, 2, tall), Triple(tallRight, 3, land))) {
            now(from, turn); val ahead = Panel(service, turned = true); val stage = StageView(service).also { it.show(Hub.state, Prefs(service), turned = true) }
            val what = "${from.name}→${to.name}"; val rows = rowsOf(side(stage)); val hole = ahead.hole!!
            on(to); val real = Panel(service)
            assertEquals(what, listOf(real.width, real.height), listOf(ahead.width, ahead.height))
            assertEquals(what, real.hole!!.cx, hole.cx, 2f); assertEquals(what, real.hole!!.cy, hole.cy, 2f); assertEquals(what, rowsOf(windows()[0]), rows)
        }
        // 모서리마다 반지름이 다르면 함께 돈다. 왼쪽으로 눕히면 오른쪽 위였던 모서리가 왼쪽 위로 온다
        RoundDisplay.each = listOf(10, 20, 30, 40)
        now(land, 0); assertEquals(listOf(20f, 30f, 40f, 10f), (0..3).map { Panel(service, true).corner(it) })
        now(tall, 1); assertEquals(listOf(40f, 10f, 20f, 30f), (0..3).map { Panel(service, true).corner(it) }); assertEquals(listOf(10f, 20f, 30f, 40f), (0..3).map { Panel(service).corner(it) })
        RoundDisplay.each = null
    }

    /** 설정 화면의 미리보기에도 여러 글자·아래 자리·상단바 끝이 칸 안에 다 보인다 */
    @Test fun stage() {
        full()
        for (s in listOf(narrow, land)) for (mount in Mount.entries) for (size in listOf(13, 24)) {
            on(s); Prefs(service).apply { this.mount = mount; textSize = size }
            val stage = StageView(service)
            stage.show(Hub.state, Prefs(service))
            val ww = (328 * d).toInt(); val hh = (116 * d).toInt()
            stage.measure(View.MeasureSpec.makeMeasureSpec(ww, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(hh, View.MeasureSpec.EXACTLY)); stage.layout(0, 0, ww, hh)
            val b = Bitmap.createBitmap(ww, hh, Bitmap.Config.ARGB_8888); stage.draw(Canvas(b)); save(b, "seat-9-stage-${s.name}-${mount.name.lowercase()}-$size")
            for (y in 60 until hh - 60) for (x in listOf(8, ww - 9)) assertEquals("${s.name} $mount $size 칸 끝 $x,$y", b.getPixel(x, 60), b.getPixel(x, y))
            for (x in 60 until ww - 60) for (y in listOf(8, hh - 9)) assertEquals("${s.name} $mount $size 칸 끝 $x,$y", b.getPixel(60, y), b.getPixel(x, y))
        }
    }

    @Test fun english() {
        full(); for (m in listOf(Mount.CAMERA, Mount.BAR_START)) { Prefs(service).mount = m; on(out, "en-rUS"); clean("en", 0); shoot("seat-1-en-${m.name.lowercase()}", 110, light = false) }
    }
}
