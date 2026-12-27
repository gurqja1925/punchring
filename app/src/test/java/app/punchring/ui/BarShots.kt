package app.punchring.ui

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import app.punchring.model.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.time.Duration

class FakeService : AccessibilityService() {
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}

/** 시험 도구의 가짜 줄임표(글자 수로 센다) 대신 폰의 진짜 TextUtils 를 쓴다 */
@org.robolectric.annotation.Implements(android.text.TextUtils::class)
class RealTextUtils

/** 창 세 개를 실제로 붙여 화면 좌표대로 겹쳐 찍는 틀 */
abstract class Rig {
    protected val service: FakeService = Robolectric.setupService(FakeService::class.java)
    protected val overlay = RingOverlay(service)
    protected val calls = ArrayList<String>()

    init {
        Hub.actions = object : LiveActions {
            override fun togglePlay() { calls += "toggle" }
            override fun next() { calls += "next" }
            override fun previous() { calls += "previous" }
            override fun open(item: Live) { calls += "open ${item.id}" }
            override fun dismiss(item: Live) { calls += "dismiss ${item.id}" }
            override fun cancelTimer() { calls += "cancelTimer" }
            override fun toggleTimer() { calls += "toggleTimer" }
            override fun extendTimer() { calls += "extendTimer" }
            override fun silenceTimer() { calls += "silenceTimer" }
            override fun toggleShuffle() { calls += "shuffle" }
            override fun cycleRepeat() { calls += "repeat" }
            override fun notices(): List<Live.Notice> = listOf(notice(), notice().copy(id = "n2", title = "아빠"))
        }
        Hub.update { RingState(battery = 68, link = Link.WIFI, netLabel = "Wi-Fi", signal = 3) }
        Hub.setLive(emptyList())
        Prefs(service).setFit("cover", Fit(0, 20, 6, 9))
        Prefs(service).antiBurn = false     // 그림이 찍을 때마다 1px 씩 달라지지 않게
    }

    /** 카메라가 링과 따로 있을 때(상단바에 놓았을 때)의 자리 */
    protected var lens: android.graphics.RectF? = null

    @After fun end() { overlay.release(); Hub.setLive(emptyList()) }

    protected fun windows(): List<View> = org.robolectric.shadow.api.Shadow.extract<ShadowWindowManagerImpl>(service.getSystemService(Context.WINDOW_SERVICE)).views

    protected fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    protected fun shoot(name: String, heightDp: Int = 300, light: Boolean = true) = save(snap(heightDp, light), name)

    /** 화면 위쪽 [heightDp] 만큼 */
    protected fun snap(heightDp: Int, light: Boolean): Bitmap {
        idle()
        val d = service.resources.displayMetrics
        val b = Bitmap.createBitmap(d.widthPixels, (heightDp * d.density).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val bg = Paint().apply { shader = LinearGradient(0f, 0f, 0f, b.height.toFloat(), if (light) 0xFFE9EDF2.toInt() else 0xFF15181D.toInt(), if (light) Color.WHITE else 0xFF24303A.toInt(), Shader.TileMode.CLAMP) }
        c.drawPaint(bg)
        for (v in windows()) {
            if (v.visibility != View.VISIBLE) continue
            val p = v.layoutParams as WindowManager.LayoutParams
            v.measure(View.MeasureSpec.makeMeasureSpec(p.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(p.height, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, p.width, p.height)
            c.save(); c.translate(p.x.toFloat(), p.y.toFloat()); c.clipRect(0, 0, p.width, p.height)
            v.draw(c); c.restore()
        }
        // 렌즈
        lens?.let { c.drawOval(it, Paint(Paint.ANTI_ALIAS_FLAG)); return b }
        val ring = windows().last().layoutParams as WindowManager.LayoutParams
        c.drawCircle(ring.x + ring.width / 2f, ring.y + ring.height / 2f, 10 * d.density, Paint(Paint.ANTI_ALIAS_FLAG))
        return b
    }

    protected fun art(): Bitmap {
        val b = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        Canvas(b).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 300f, 300f, 0xFFFFB35C.toInt(), 0xFF7A3FF2.toInt(), Shader.TileMode.CLAMP) })
        return b
    }

    protected val now get() = SystemClock.elapsedRealtime()
    protected fun music(playing: Boolean = true) = Live.Music("music", "m", "밤편지", "아이유", art(), playing, 83_000, 254_000, now)
    protected fun notice(text: String = "내일 저녁 7시에 만나는 거 맞지? 장소는 역 앞 카페로 할게. 늦으면 미리 말해 줘!") =
        Live.Notice("n1", "talk", "메신저", service.getDrawable(app.punchring.R.mipmap.ic_launcher), "민지", text, System.currentTimeMillis())

    /** 그 자리(left·right·below)에 실제로 그려지는 글 */
    protected fun seen(row: String, side: View = windows()[0]): List<String> = org.robolectric.util.ReflectionHelpers.getField<List<Any>>(org.robolectric.util.ReflectionHelpers.getField<Any>(side, row), "pieces")
        .map { p -> org.robolectric.util.ReflectionHelpers.getField<String>(p, "text").ifEmpty { "*" } }

    protected val bar get() = windows()[1] as BarView
    protected val ring get() = windows()[2] as RingView

    protected fun touch(action: Int, x: Float, y: Float, v: View = bar) {
        val e = android.view.MotionEvent.obtain(0, SystemClock.uptimeMillis(), action, x, y, 0)
        v.dispatchTouchEvent(e); e.recycle(); idle(16)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "ko-rKR-w360dp-h760dp-420dpi", shadows = [RealTextUtils::class])
class BarShots : Rig() {
    @Test fun side() {
        Prefs(service).apply { leftItems = listOf(SideItem.CLOCK); rightItems = listOf(SideItem.BATTERY) }
        overlay.show(); shoot("bar-0-side-light", 80); shoot("bar-0-side-dark", 80, light = false)
        Prefs(service).textColor = Color.BLACK
        shoot("bar-0-side-black-text", 80, light = false)
    }

    @Test fun pills() {
        overlay.show()
        Hub.setLive(listOf(music())); shoot("bar-1-pill-music", 80)
        Hub.setLive(listOf(notice())); shoot("bar-1-pill-notice", 80)
        Hub.setLive(listOf(Live.Timer(endsAt = now + 161_000, totalMs = 180_000))); shoot("bar-1-pill-timer", 80, light = false)
        Hub.setLive(listOf(Live.Charging(watts = 25f, minutesToFull = 42))); shoot("bar-1-pill-charging", 80)
        Hub.setLive(listOf(Live.LowBattery(percent = 15))); shoot("bar-1-pill-low", 80)
    }

    private fun card(name: String, vararg items: Live, light: Boolean = true) {
        Hub.setLive(items.toList()); idle()
        bar.expand(); idle(400); shoot(name, 300, light)
        bar.collapse(); idle(400)
        assertFalse(bar.expanded)
    }

    @Test fun cards() {
        overlay.show()
        card("bar-2-card-music", music(), Live.Timer(endsAt = now + 161_000, totalMs = 180_000))
        card("bar-2-card-notice", notice(), music())
        card("bar-2-card-notice-private", notice("").copy(title = ""), light = false)
        card("bar-2-card-timer", Live.Timer(endsAt = now + 161_000, totalMs = 180_000), light = false)
        card("bar-2-card-charging", Live.Charging(watts = 25f, minutesToFull = 42))
        card("bar-2-card-low", Live.LowBattery(percent = 15))
    }

    @Test fun blips() {
        overlay.show()
        Hub.blip(Blip.Gauge(Blip.Gauge.Kind.VOLUME, 60)); idle(500); shoot("blip-volume", 110)
        idle(2000)
        Hub.blip(Blip.Mode(Blip.Mode.Kind.TORCH, false)); idle(500); shoot("blip-torch-off", 110, light = false)
        idle(2000)
        Prefs(service).barCharging = false
        Hub.blip(Blip.ChargeStart(68, 25f)); idle(500); shoot("blip-charge", 110)
    }

    /** 숨기면 세 창 모두 안 보이고, 움직임도 멈춘다 */
    @Test fun hide() {
        Prefs(service).style = RingStyle.WAVE
        overlay.show(); idle(100)
        assertEquals(3, windows().size)
        assertTrue(ring.ticks)
        Hub.setLive(listOf(music())); idle(); bar.expand(); idle(400)
        overlay.setHidden(true); idle(100)
        assertTrue(windows().all { it.visibility == View.GONE })
        assertFalse(ring.ticks); assertFalse(bar.expanded)
        overlay.setHidden(false); idle(100)
        assertTrue(ring.ticks)
        Hub.update { it.copy(powerSave = true) }; idle(100)
        assertFalse("절전이면 멈춘다", ring.ticks)
        Hub.update { it.copy(powerSave = false) }
        service.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_SCREEN_OFF)); idle(100)
        assertFalse("화면이 꺼지면 멈춘다", ring.ticks)
        overlay.release()
        assertEquals(0, windows().size)
    }

    /** 창이 화면을 넘지 않고, 링 창은 링만 하며, 알약은 링을 가운데 둔다 */
    @Test fun bounds() {
        overlay.show()
        val d = service.resources.displayMetrics
        for (dx in listOf(-600, -380, 0, 380, 600)) {
            Prefs(service).setFit("cover", Fit(dx, 20, 6, 9))
            Hub.setLive(emptyList()); idle()
            Hub.setLive(listOf(notice(), music())); idle()
            val r = ring.layoutParams as WindowManager.LayoutParams
            assertTrue(r.width < 40 * d.density)
            for (open in listOf(false, true)) {
                if (open) { bar.expand(); idle(400) }
                val p = bar.layoutParams as WindowManager.LayoutParams
                if (kotlin.math.abs(dx) < 400) assertTrue("$dx $open ${p.x} ${p.width}", p.x >= 0 && p.x + p.width <= d.widthPixels)
                shoot("bar-3-pos$dx-${if (open) "card" else "pill"}", if (open) 300 else 80)
            }
            bar.collapse(true); idle()
        }
    }

    /** 펼쳐 읽는 알림은 목록에서 빠져도 접을 때까지 남고, 단추는 core 로 간다 */
    @Test fun holdAndActions() {
        overlay.show()
        Hub.setLive(listOf(notice())); idle(); bar.expand(); idle(400)
        Hub.setLive(emptyList()); idle()
        assertTrue(bar.showing && bar.expanded)
        bar.collapse(); idle(400)
        assertFalse(bar.showing)
        assertEquals(View.GONE, windows()[1].visibility)
        Hub.setLive(listOf(music())); idle(); bar.expand(); idle(400)
        val found = ArrayList<View>()
        bar.findViewsWithText(found, "일시정지", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        found.first().performClick()
        assertEquals(listOf("toggle"), calls)
    }

    private fun swipe(dx: Float, dy: Float) {
        touch(0, 400f, 300f)
        for (i in 1..6) touch(2, 400f + dx * i / 6, 300f + dy * i / 6)
        touch(1, 400f + dx, 300f + dy); idle(500)
    }

    @Test fun gestures() {
        overlay.show()
        val timer = Live.Timer(endsAt = now + 161_000, totalMs = 180_000)
        Hub.setLive(listOf(notice(), timer)); idle(); bar.expand(); idle(400); shoot("bar-4-swipe-0")
        swipe(-300f, 0f); shoot("bar-4-swipe-1")
        assertTrue("옆으로 밀면 다음 거리", bar.expanded && calls.isEmpty())
        swipe(300f, 0f); swipe(0f, -200f)
        assertEquals(listOf("dismiss n1"), calls); assertFalse(bar.expanded)
        bar.expand(); idle(400); shoot("bar-4-expand-2")
        touch(android.view.MotionEvent.ACTION_OUTSIDE, 0f, 0f); idle(400)
        assertFalse("바깥을 누르면 접힘", bar.expanded)
        calls.clear(); Hub.setLive(listOf(notice().copy(id = "n2"))); idle(); bar.expand(); idle(400)
        touch(0, 400f, 300f); touch(1, 400f, 300f); idle(500)
        assertEquals(listOf("open n2"), calls); assertFalse(bar.expanded)
    }

    /** 길게 누르기도 바도 없으면 링 창은 터치를 막지 않는다 */
    @Test fun passThrough() {
        overlay.show()
        fun blocked() = (ring.layoutParams as WindowManager.LayoutParams).flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0
        assertTrue(blocked())
        Prefs(service).longPress = LongPress.NONE; idle()
        assertFalse(blocked())
        Hub.setLive(listOf(music())); idle()
        assertTrue(blocked())
        assertTrue((windows()[0].layoutParams as WindowManager.LayoutParams).flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
    }

    /** 접기·펼치기나 화면·글자 크기 설정으로 배율이 바뀌면 글자도 새 배율로, 보이던 거리와 숨김은 그대로 */
    @Test fun rescale() {
        overlay.show(); Hub.setLive(listOf(music())); idle()
        fun sizes() = org.robolectric.util.ReflectionHelpers.getField<Paint>(windows()[0], "fill").textSize to
            org.robolectric.util.ReflectionHelpers.getField<android.widget.TextView>(bar, "pillText").textSize
        for (change in listOf({ RuntimeEnvironment.setQualifiers("+560dpi") }, { RuntimeEnvironment.setFontScale(1.5f) })) {
            val old = bar
            change(); overlay.relayout(); idle()
            assertNotSame(old, bar); assertEquals(3, windows().size)
            val m = service.resources.displayMetrics
            assertEquals(13 * m.density, sizes().first, 0.6f)
            assertEquals(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 13f, m), sizes().second, 0.6f)
            assertTrue(bar.showing && bar.isShown && ring.isShown)
        }
        val same = bar
        overlay.relayout(); assertSame("배율이 그대로면 새로 만들지 않는다", same, bar)
        overlay.setHidden(true); RuntimeEnvironment.setQualifiers("+420dpi"); overlay.relayout(); idle()
        assertTrue(windows().all { it.visibility == View.GONE })
        RuntimeEnvironment.setFontScale(1f)
    }

    /** 손을 뗀 직후 숨김이 먼저 처리되고 누름이 늦게 와도, 돌아왔을 때 카드가 남지 않는다 */
    @Test fun expandWhileHidden() {
        overlay.show(); Hub.setLive(listOf(music())); idle(1000)
        overlay.setHidden(true); ring.performClick(); idle(50)
        overlay.setHidden(false); idle(1000)
        assertTrue(bar.isShown); assertFalse(bar.expanded)
        assertEquals("카드 그림이 남지 않는다", View.INVISIBLE, org.robolectric.util.ReflectionHelpers.getField<View>(bar, "card").visibility)
        ring.performClick(); idle(400)
        assertTrue(bar.expanded)
    }

    /** 접힌 링·알약에서 아래로 쓸면 알림창. 누르기·길게 누르기·펼친 카드와는 섞이지 않는다. */
    @Test fun pullDown() {
        overlay.show(); Hub.setLive(listOf(music())); idle()
        val opened = shadowOf(service).globalActionsPerformed
        fun drag(v: View, dx: Float, dy: Float, hold: Long = 0, back: Boolean = false, end: Int = 1) {
            val p = v.layoutParams
            v.measure(View.MeasureSpec.makeMeasureSpec(p.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(p.height, View.MeasureSpec.EXACTLY)); v.layout(0, 0, p.width, p.height)
            touch(0, 30f, 30f, v); idle(hold)
            for (i in 1..6) touch(2, 30f + dx * i / 6, 30f + dy * i / 6, v)
            assertTrue("손을 떼기 전에는 안 연다(시스템 쓸기와 부딪힌다)", opened.isEmpty())
            if (back) touch(2, 30f, 32f, v)
            if (back) touch(end, 30f, 32f, v) else touch(end, 30f + dx, 30f + dy, v)
            idle(500)
        }
        Prefs(service).longPress = LongPress.APP   // 고른 앱이 없어 길게 눌러도 아무 일이 없다
        for (v in listOf(ring, bar)) {
            drag(v, 10f, 200f)
            assertEquals(listOf(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS), opened.toList())
            assertFalse("쓸기는 누르기가 아니다", bar.expanded)
            opened.clear()
            for ((dx, dy) in listOf(200f to 20f, 0f to -200f)) { drag(v, dx, dy); bar.collapse(true) }
            drag(v, 0f, 200f, hold = 1000)
            assertTrue("옆·위·길게 누른 뒤에는 안 연다", opened.isEmpty())
            assertFalse(bar.expanded)
            drag(v, 0f, 200f, end = 3)
            assertTrue("시스템이 넘겨받으면(CANCEL) 우리는 안 연다", opened.isEmpty())
            drag(v, 0f, 200f, back = true)
            assertTrue("제자리로 되돌아와 떼면 안 연다", opened.isEmpty())
            assertFalse("되돌아온 것도 누르기가 아니다", bar.expanded)
            drag(v, 0f, 4f)
            assertTrue("살짝 흔들린 누르기는 누르기", bar.expanded && opened.isEmpty())
            drag(bar, 0f, 200f)
            assertTrue("펼친 카드에서는 안 연다", opened.isEmpty())
            bar.collapse(true); idle(500)
        }
    }

    // ── 0.2 ──

    private fun screens(block: (String) -> Unit) {
        for ((name, q) in listOf("360" to "ko-rKR-w360dp-h760dp-port-420dpi", "fold8-out" to "ko-rKR-w475dp-h751dp-port-420dpi", "fold8-in" to "ko-rKR-w932dp-h699dp-land-420dpi")) {
            RuntimeEnvironment.setQualifiers(q); overlay.release(); overlay.show(); idle(); block(name)
        }
    }
    private fun inside(what: String) {
        val d = service.resources.displayMetrics
        val p = bar.layoutParams as WindowManager.LayoutParams
        assertTrue("$what ${p.x},${p.y} ${p.width}x${p.height} / ${d.widthPixels}x${d.heightPixels}", p.x >= 0 && p.y >= 0 && p.x + p.width <= d.widthPixels && p.y + p.height <= d.heightPixels)
    }
    private val knobs get() = music().copy(shuffle = Knob.ON, repeat = Knob.OFF)
    private val many get() = (0..9).map { notice().copy(id = "n$it", appName = listOf("메신저", "메일", "은행", "달력")[it % 4], title = listOf("민지", "주간 회의 자료를 보냈습니다. 확인 부탁드려요", "", "치과")[it % 4], text = if (it % 4 == 2) "" else notice().text, postedAt = System.currentTimeMillis() - it * it * 1_500_000L) }

    /** 바 모양 셋: 알약과 카드를 밝은·어두운 바탕에서 */
    @Test fun shapes() {
        Prefs(service).barWave = true
        overlay.show()
        for (s in BarShape.entries) for (light in listOf(true, false)) {
            Prefs(service).barShape = s
            val name = "bar-5-${s.name.lowercase()}-${if (light) "light" else "dark"}"
            Hub.setLive(listOf(music())); shoot("$name-music", 70, light)
            Hub.setLive(listOf(notice())); shoot("$name-notice", 70, light)
            if (light) { Hub.setLive(listOf(knobs)); card("$name-card", knobs) }
        }
    }

    /** 카드 자리 셋을 세 화면에서. 어디서도 화면을 넘지 않고, 링 밖 창은 카드만 하다 */
    @Test fun places() = screens { screen ->
        val high = (service.resources.displayMetrics.run { heightPixels / density }).toInt()
        for (place in CardPlace.entries) for (dx in listOf(0, 300)) {
            Prefs(service).cardPlace = place
            Prefs(service).setFit(Prefs.screenOf(service), Fit(dx, 20, 6, 9))
            Hub.setLive(listOf(knobs, notice())); idle(); inside("$screen $place pill")
            bar.expand(); idle(400); inside("$screen $place card")
            if (dx == 0) shoot("bar-6-$screen-${place.name.lowercase()}", if (place == CardPlace.BOTTOM) high else 300)
            if (place != CardPlace.OVER_RING) {
                val r = ring.layoutParams as WindowManager.LayoutParams; val p = bar.layoutParams as WindowManager.LayoutParams
                assertTrue("카드가 링을 덮지 않는다", p.y >= r.y + r.height / 2 && p.width <= 401 * service.resources.displayMetrics.density)
            }
            bar.collapse(); idle(400); inside("$screen $place back")
            assertTrue((bar.layoutParams as WindowManager.LayoutParams).height < 60 * service.resources.displayMetrics.density)
            bar.openShelf(many); idle(400); inside("$screen $place shelf")
            if (dx == 0) shoot("bar-7-$screen-${place.name.lowercase()}-shelf", if (place == CardPlace.BOTTOM) high else 520)
            bar.collapse(); idle(400)
        }
    }

    /** 길게 눌러 쌓인 알림. 바를 꺼 두어도 열리고, 누르면 그 알림을 연다 */
    @Test fun shelf() {
        Prefs(service).apply { longPress = LongPress.NOTICES; bar = false }
        overlay.show(); idle()
        assertFalse(bar.showing)
        ring.performLongClick(); idle(400)
        assertTrue(bar.showing && bar.expanded); shoot("bar-7-shelf-two", 300)
        val rows = org.robolectric.util.ReflectionHelpers.getField<android.widget.LinearLayout>(bar, "rows")
        assertEquals(2, rows.childCount)
        bar.refreshShelf { emptyList() }; shoot("bar-7-shelf-empty", 200, light = false)
        bar.refreshShelf { many }; idle()
        // 누르고 있는 사이 음악이 바뀌어도 그 줄이 살아 있다
        val held = rows.getChildAt(1)
        Hub.setLive(listOf(music())); Hub.setLive(listOf(music(false))); idle()
        assertSame(held, rows.getChildAt(1))
        held.performClick(); idle(400); Hub.setLive(emptyList()); idle()
        assertEquals(listOf("open n1"), calls)
        assertFalse(bar.showing); assertEquals(View.GONE, windows()[1].visibility)
        // 바에 거리가 있으면 목록을 접은 뒤 그 거리로 돌아온다
        Hub.setLive(listOf(music())); idle(); ring.performLongClick(); idle(400)
        assertEquals(View.VISIBLE, org.robolectric.util.ReflectionHelpers.getField<View>(bar, "list").visibility)
        bar.collapse(); idle(400)
        assertTrue(bar.showing && !bar.expanded)
        assertEquals(View.GONE, org.robolectric.util.ReflectionHelpers.getField<View>(bar, "list").visibility)
        // 잠긴 화면에서는 우리가 펼치지 않는다
        shadowOf(service.getSystemService(android.app.KeyguardManager::class.java)).setKeyguardLocked(true)
        ring.performLongClick(); idle(400)
        assertFalse(bar.expanded)
        assertEquals(listOf(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS), shadowOf(service).globalActionsPerformed.toList())
    }

    private fun press(text: String) { val f = ArrayList<View>(); bar.findViewsWithText(f, text, View.FIND_VIEWS_WITH_TEXT); f.first { it.isShown }.performClick(); idle(400) }

    @Test fun timers() {
        overlay.show()
        val t = Live.Timer(endsAt = now + 161_000, totalMs = 180_000)
        fun put(x: Live.Timer) { Hub.update { it.copy(timer = x) }; Hub.setLive(listOf(x)); idle() }
        put(t); bar.expand(); idle(400); shoot("timer-1-running", 260)
        press("일시정지"); press("1분 더")
        put(t.copy(pausedLeft = 161_000)); shoot("timer-2-paused", 260, light = false)
        press("이어서")
        assertEquals(listOf("toggleTimer", "extendTimer", "toggleTimer"), calls); calls.clear()
        put(t.copy(pausedLeft = null, ringing = true)); shoot("timer-3-ringing", 260)
        press("1분 더"); assertEquals("울리는 카드에서도 늘린다", listOf("extendTimer"), calls); assertTrue(bar.expanded); calls.clear()
        press("멈추기"); assertEquals(listOf("silenceTimer"), calls); assertFalse(bar.expanded); calls.clear()
        shoot("timer-3-ringing-pill", 70)
        assertTrue("울리는 동안 링이 깜빡인다", ring.ticks)
        ring.performClick(); idle(400); bar.performClick(); idle(400)
        assertEquals("링도 알약도 누르면 멈춘다", listOf("silenceTimer", "silenceTimer"), calls); assertFalse(bar.expanded)
        // 바도 길게 누르기도 없으면 링은 터치를 비켜 주지만, 울릴 때는 받는다
        Prefs(service).longPress = LongPress.NONE; Hub.setLive(emptyList()); idle()
        fun touchable() = (ring.layoutParams as WindowManager.LayoutParams).flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0
        assertTrue(touchable())
        Hub.update { it.copy(timer = null) }; idle()
        assertFalse(touchable()); assertFalse(ring.ticks)
    }

    /** 남은 시간만큼 줄어드는 링. 켰을 때만, 부족·충전 색을 안 쓰고 */
    @Test fun timerRing() {
        overlay.show()
        Hub.update { it.copy(battery = 12, timer = Live.Timer(endsAt = now + 90_000, totalMs = 180_000)) }; idle()
        assertNull("꺼 두면 배터리 그대로", ring.timer); assertEquals(Prefs(service).lowColor, ring.look!!.color)
        Prefs(service).timerRing = true; idle()
        assertNotNull(ring.timer); assertEquals(Prefs(service).ringColor, ring.look!!.color)
        shoot("timer-ring-half", 80)
        idle(60_000); shoot("timer-ring-later", 80)
        Hub.update { it.copy(timer = it.timer!!.copy(pausedLeft = 120_000)) }; idle(); shoot("timer-ring-paused", 80)
        Hub.update { it.copy(timer = null) }; idle()
        assertNull(ring.timer)
    }

    /** 새 옆 글자. 긴 글도 화면을 안 넘는다 */
    @Test fun sideItems() {
        val today = java.time.LocalDate.now().toEpochDay().toInt()
        val wall = System.currentTimeMillis()
        Hub.update { it.copy(noticeCount = 7, carrier = "아주 긴 이름의 통신사 주식회사", vpn = true, dnd = true, ringer = Ringer.VIBRATE, btAudio = true, nextAlarmAt = wall + 3_600_000, powerSave = false, torch = true,
            timer = Live.Timer(endsAt = now + 161_000, totalMs = 180_000)) }
        Prefs(service).apply { dayDate = today + 12; dayName = "제주도 가족 여행"; myText = "오늘도\n 천천히, 그러나 끝까지 가 보자" }
        overlay.show()
        val pairs = listOf(SideItem.FULL_DATE to SideItem.NOTICE_COUNT, SideItem.TIMER_LEFT to SideItem.CONNECTION_ICON, SideItem.CARRIER to SideItem.VPN, SideItem.STATUS_ICONS to SideItem.DAYS_LEFT, SideItem.MY_TEXT to SideItem.MY_TEXT)
        for ((i, x) in pairs.withIndex()) { Prefs(service).apply { leftItems = listOf(x.first); rightItems = listOf(x.second) }; shoot("side-1-$i", 60, light = i % 2 == 0) }
        Prefs(service).apply { leftItems = listOf(SideItem.CLOCK); rightItems = listOf(SideItem.STATUS_ICONS) }
        for ((size, weight) in listOf(10 to 400, 18 to 800, 24 to 900)) { Prefs(service).apply { textSize = size; textWeight = weight }; shoot("side-2-size$size", 60) }
        Hub.update { it.copy(link = Link.MOBILE, signal = 2) }
        Prefs(service).apply { leftItems = listOf(SideItem.CONNECTION_ICON); rightItems = listOf(SideItem.DAYS_LEFT); textSize = 13; textWeight = 600; dayDate = today; setFit("cover", Fit(-330, 20, 6, 9)) }; shoot("side-3-edge", 60)
        Prefs(service).apply { leftItems = listOf(SideItem.MY_TEXT); rightItems = listOf(SideItem.MY_TEXT); setFit("cover", Fit(330, 20, 6, 9)) }; shoot("side-3-edge-right", 60)
        fun label(item: SideItem, c: Context = service) = sideLabel(c, item, Hub.state, Prefs(service))
        assertEquals("D-day 제주도 가족 여행", label(SideItem.DAYS_LEFT).text)
        Prefs(service).dayDate = today - 3; assertEquals("D+3 제주도 가족 여행", label(SideItem.DAYS_LEFT).text)
        Prefs(service).dayDate = 0; assertTrue(label(SideItem.DAYS_LEFT).isEmpty)
        assertEquals("오늘도 천천히, 그러나 끝까지 가 보자", label(SideItem.MY_TEXT).text)
        val en = service.createConfigurationContext(android.content.res.Configuration(service.resources.configuration).apply { setLocale(java.util.Locale.ENGLISH) })
        assertTrue(label(SideItem.FULL_DATE, en).text, label(SideItem.FULL_DATE, en).text.matches(Regex("[A-Z][a-z]{2}, [A-Z][a-z]{2} \\d+")))
    }

    /** 타이머 남은 시간은 옆 글자에서도 1초마다 준다. 숨으면 쉰다 */
    @Test fun sideTimerTicks() {
        Hub.update { it.copy(timer = Live.Timer(endsAt = now + 100_000, totalMs = 100_000)) }
        overlay.show(); idle()
        Prefs(service).belowItems = listOf(SideItem.WEEKDAY, SideItem.TIMER_LEFT); idle()
        seen("below").last().let { was -> idle(5_000); assertNotEquals("아래 자리에서도", was, seen("below").last()) }
        Prefs(service).belowItems = emptyList(); Prefs(service).leftItems = listOf(SideItem.TIMER_LEFT); idle()
        fun text() = seen("left").single()
        val a = text(); idle(5_000)
        assertNotEquals(a, text())
        overlay.setHidden(true); idle(); val b = text(); idle(5_000); assertEquals(b, text())
        overlay.setHidden(false); assertNotEquals(b, text())
    }

    /** 홈과 앱의 모습이 다르면 흐려졌다 바뀌고, 나누지 않았으면 아무 일도 없다 */
    @Test fun homeAndApp() {
        // 시험 도구는 움직임을 한 번에 끝까지 돌린다. 여기서는 진짜처럼 16ms 마다 한 장
        org.robolectric.shadows.ShadowChoreographer.setPaused(true); org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        overlay.show(); idle(500)
        val x = (ring.layoutParams as WindowManager.LayoutParams).x
        Hub.update { it.copy(home = true) }; idle(500)
        assertEquals(x, (ring.layoutParams as WindowManager.LayoutParams).x)
        Prefs(service).splitHome = true
        Prefs(service, true).apply { style = RingStyle.CAT; ringColor = 0xFFFFD23F.toInt(); setFit("cover", Fit(40, 20, 10, 12)) }; idle(500)
        assertEquals(RingStyle.CAT, ring.look!!.style); shoot("home-1", 80)
        Hub.update { it.copy(home = false) }; idle(40)
        assertEquals("아직 흐려지는 중", RingStyle.CAT, ring.look!!.style)
        Hub.update { it.copy(battery = 60) }; idle(500)
        assertEquals(RingStyle.SOLID, ring.look!!.style); assertEquals(1f, ring.alpha, 0f); assertEquals(1f, windows()[0].alpha, 0f)
        assertEquals(x, (ring.layoutParams as WindowManager.LayoutParams).x); shoot("home-2-app", 80)
        // 갈아입는 도중에 숨거나 다시 붙어도 투명한 채로 남지 않는다
        Hub.update { it.copy(home = true) }; idle(30); overlay.setHidden(true); idle(500); overlay.setHidden(false); idle(500)
        assertEquals(1f, ring.alpha, 0f); assertEquals(RingStyle.CAT, ring.look!!.style)
        Hub.update { it.copy(home = false) }; idle(30); overlay.release(); overlay.show(); idle(500)
        assertEquals(1f, ring.alpha, 0f); assertEquals(RingStyle.SOLID, ring.look!!.style)
        Hub.update { it.copy(home = false) }
    }

    /** 링 다시 그리기: 창 셋을 새로 붙이고 맨 위로 */
    @Test fun redraw() {
        Prefs(service).longPress = LongPress.REDRAW
        overlay.show(); idle()
        val old = windows().toList()
        ring.performLongClick(); idle(100)
        assertEquals(3, windows().size); assertTrue(windows().none { it in old }); assertTrue(ring.isShown)
        assertTrue("다시 그렸다고 차오르는 움직임을 보인다", ring.ticks)
        idle(1500); shoot("redraw", 60); idle(100); assertFalse(ring.ticks)
    }

    /** 설정 파일을 불러오면 키마다 알림이 와도 창은 다음 장에 한 번만 다시 놓는다 */
    @Test fun manyPrefsAtOnce() {
        overlay.show(); idle()
        val look = ring.look; val x = (ring.layoutParams as WindowManager.LayoutParams).x
        Prefs(service).apply { style = RingStyle.LOCK; ringColor = 0xFFFFD23F.toInt(); setFit("cover", Fit(40, 20, 10, 12)) }
        assertEquals("그 자리에서는 아직 그대로", look, ring.look); assertEquals(x, (ring.layoutParams as WindowManager.LayoutParams).x)
        idle(20)
        assertEquals(RingStyle.LOCK, ring.look!!.style); assertTrue((ring.layoutParams as WindowManager.LayoutParams).x > x)
        Prefs(service).ringColor = 0xFFFFFFFF.toInt(); overlay.release(); idle(20)   // 떼는 사이 남은 일이 새 창을 붙이지 않는다
        assertEquals(0, windows().size)
    }

    /** 화면 자국 막기: 창은 그대로 두고 그림만 돈다. 한 걸음은 1px, 가운데에서 2px 안 */
    @Test fun antiBurn() {
        for (r in 1..2) {
            val path = (0L until 8L * r).map { drift(it, r) }
            assertEquals(8 * r, path.toSet().size)
            for (i in path.indices) {
                val (a, b) = path[i] to path[(i + 1) % path.size]
                assertEquals(1f, kotlin.math.abs(a.first - b.first) + kotlin.math.abs(a.second - b.second), 0f)
                assertEquals(r.toFloat(), maxOf(kotlin.math.abs(a.first), kotlin.math.abs(a.second)), 0f)
            }
        }
        Prefs(service).antiBurn = true
        overlay.show(); idle()
        fun shift() = org.robolectric.util.ReflectionHelpers.getField<Float>(ring, "driftX") to org.robolectric.util.ReflectionHelpers.getField<Float>(ring, "driftY")
        assertNotEquals(0f to 0f, shift())
        Prefs(service).antiBurn = false; idle()
        assertEquals(0f to 0f, shift())
    }

    /** 앱별 색과 배경 색의 순서 */
    @Test fun colors() {
        val p = Prefs(service).apply { appColors = mapOf("a.b" to 0xFF112233.toInt()) }
        val s = RingState(battery = 60, frontApp = "a.b", backdrop = 0xFF203040.toInt())
        assertEquals(0xFF112233.toInt(), ringColor(s, p))
        assertEquals(p.lowColor, ringColor(s.copy(battery = 10), p)); assertEquals(p.chargeColor, ringColor(s.copy(charging = true), p)); assertEquals(PRIVACY_COLOR, ringColor(s.copy(micInUse = true), p))
        assertEquals(p.ringColor, ringColor(s.copy(frontApp = "c", backdrop = 0), p))
        assertEquals(against(0xFF203040.toInt()), ringColor(s.copy(frontApp = "c"), p))
        for (bg in listOf(0xFFFFFFFF, 0xFF000000, 0xFFFFE34D, 0xFF1A73E8, 0xFFE8F0FE, 0xFF03C75A, 0xFF7F7F7F, 0xFFFF3B30, 0xFF3A1F5D, 0xFFB0BEC5, 0xFF8BC34A, 0xFF4F8CFF)) {
            val c = against(bg.toInt()); assertTrue("%x → %x %.1f".format(bg, c, contrast(c, bg.toInt())), contrast(c, bg.toInt()) >= 3f)
        }
        // 색은 번지듯 바뀐다
        overlay.show(); idle(500)
        assertFalse(ring.ticks)
        Prefs(service).ringColor = 0xFFFF6FA5.toInt(); idle(60)
        assertTrue(ring.ticks); shoot("color-fade", 60)
        idle(1000); shoot("color-faded", 60); idle(100)
        assertFalse(ring.ticks)
    }

    @Test fun recording() {
        overlay.show()
        val x = Live.Recording(startedAt = now - 83_000)
        Hub.setLive(listOf(x)); shoot("rec-pill", 70)
        card("rec-card", x)
        assertTrue(calls.isEmpty())
    }
}
