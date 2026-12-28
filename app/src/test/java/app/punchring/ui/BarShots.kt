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
            override fun press(item: Live, button: Int) { calls += "press ${item.id} $button" }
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

    /** 앱이 붙인 것 같은 그림: [glyph] 를 [color] 로. [back] 을 주면 그 바탕 위에 */
    protected fun mark(color: Int, back: Int = 0, glyph: Int = app.punchring.R.drawable.ic_ring_route, edge: Int = 8) = android.graphics.drawable.BitmapDrawable(service.resources, Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).also { b ->
        Canvas(b).apply { drawRoundRect(0f, 0f, 160f, 160f, 37f, 37f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = back }); service.getDrawable(glyph)!!.mutate().apply { setTint(color); setBounds(edge, edge, 160 - edge, 160 - edge) }.draw(this) }
    })
    private val pictures = HashMap<List<Int>, android.graphics.drawable.Drawable>()
    private fun app(back: Int, glyph: Int) = pictures.getOrPut(listOf(back, glyph)) { mark(Color.WHITE, back, glyph, 34) }     // 값만 바뀐 거리는 같은 그림을 들고 온다
    private val dark by lazy { mark(Color.BLACK) }
    protected val face by lazy { android.graphics.drawable.BitmapDrawable(service.resources, Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).also { b ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG); fun Canvas.dot(color: Int, x: Float, y: Float, r: Float) { p.color = color; drawCircle(x, y, r, p) }
        Canvas(b).apply { clipPath(android.graphics.Path().apply { addRoundRect(0f, 0f, 160f, 160f, 37f, 37f, android.graphics.Path.Direction.CW) }); drawColor(0xFFF3C9A5.toInt()); dot(0xFF2F5D62.toInt(), 80f, 178f, 62f); dot(0xFF3B2A22.toInt(), 80f, 66f, 42f); dot(0xFFFFE3CC.toInt(), 80f, 76f, 32f) }
    }) }

    protected val answer = listOf(LiveButton(LiveButton.Kind.ANSWER), LiveButton(LiveButton.Kind.DECLINE))
    protected val hangUp = listOf(LiveButton(LiveButton.Kind.HANG_UP))
    protected fun apps(vararg names: String) = names.map { LiveButton(LiveButton.Kind.APP, it) }
    protected fun ringingCall(name: String = "한지우") = Live.Call("call", "dialer", "전화", app(0xFF2E9E5B.toInt(), app.punchring.R.drawable.ic_ring_call), name, null, incoming = true, video = false, startedAt = 0, buttons = answer)
    protected fun call(seconds: Int = 192) = ringingCall().copy(incoming = false, startedAt = now - seconds * 1000L, buttons = hangUp)
    protected fun route() = Live.Ongoing("nav", Live.Ongoing.Kind.ROUTE, "map", "산책지도", app(0xFF3D6FE0.toInt(), app.punchring.R.drawable.ic_ring_route), dark, "300 m", "은행나무길로 우회전", "달빛분식 방면", "오후 6:42 도착", -1, apps("안내 끝내기"))
    protected fun delivery() = Live.Ongoing("food", Live.Ongoing.Kind.TRACK, "food", "새참배달", app(0xFFB5482E.toInt(), app.punchring.R.drawable.ic_timer), null, "12분", "라이더가 달빛분식에서 출발했어요", "김밥 두 줄, 떡볶이", "오후 7:05 도착 예정", 65, apps("위치 보기", "라이더에게 전화"))
    protected fun download(percent: Int = 37) = Live.Ongoing("file", Live.Ongoing.Kind.TASK, "files", "파일함", app(0xFF7A5AD6.toInt(), app.punchring.R.drawable.ic_up), null, "", "제주도 가족사진.zip", "${percent * 3}MB / 300MB", "", percent, apps("일시정지", "취소"))

    /** 바의 안쪽 값 */
    protected fun <T> inner(name: String): T = org.robolectric.util.ReflectionHelpers.getField(bar, name)

    /** 짧은 알약: 구멍이 한가운데고, 한쪽이 60dp 를 안 넘고, 그림과 값이 링과 둥근 끝 사이에 겹치지 않고 든다 */
    protected fun balanced(what: String) {
        val d = service.resources.displayMetrics.density; val p = bar.layoutParams as WindowManager.LayoutParams
        val cx = inner<Float>("cx") - p.x; val ring = inner<Float>("ring"); val left = cx; val right = p.width - cx
        // 바탕이 없으면 그림 바깥의 빈 데로 창을 늘이지 않는다
        if (inner<BarShape>("shape") == BarShape.BARE) assertTrue("$what 왼쪽 ${(left - ring) / d}dp", left - ring <= 41 * d) else assertEquals("$what 좌우 폭", left, right, 1f)
        assertTrue("$what 한쪽 ${(right - ring) / d}dp", right - ring <= 60 * d + 1 && right - ring >= 32 * d)
        assertEquals("$what 다 나왔다", 1f, inner<View>("pillIcon").alpha, 0f)
        fun span(name: String) = (inner<View>(name).layoutParams as android.view.ViewGroup.MarginLayoutParams).let { it.leftMargin.toFloat() to it.leftMargin + it.width.toFloat() }
        val (a, b) = span("pillIcon")
        assertTrue("$what 그림 $a..$b, 구멍 $cx", b > a && a >= 9 * d && b <= cx - ring - 4 * d)
        assertTrue("$what 값이 하나", (inner<View>("pillText").layoutParams.width > 0) != (inner<View>("beat").layoutParams.width > 0))
        for (name in listOf("pillText", "beat")) span(name).let { (a, b) -> assertTrue("$what $name $a..$b, 구멍 $cx, 창 ${p.width}", a == b || a >= cx + ring + 5 * d && b <= p.width - 9 * d) }
    }

    /** 진짜 폰처럼 16ms 마다 한 장. 도구는 움직임을 한 번에 끝까지 돌린다 */
    protected fun realFrames() { org.robolectric.shadows.ShadowChoreographer.setPaused(true); org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16)) }

    /** 폰의 애니메이션을 끈 것처럼 바로 바뀌게. 시험마다 저절로 돌아온다 */
    protected fun still() { org.robolectric.util.ReflectionHelpers.callStaticMethod<Any?>(android.animation.ValueAnimator::class.java, "setDurationScale", org.robolectric.util.ReflectionHelpers.ClassParameter.from(Float::class.javaPrimitiveType, 0f)) }

    /** 그 자리(left·right·below)에 실제로 그려지는 글 */
    protected fun seen(row: String, side: View = windows()[0]): List<String> = org.robolectric.util.ReflectionHelpers.getField<List<Any>>(org.robolectric.util.ReflectionHelpers.getField<Any>(side, row), "pieces")
        .map { p -> org.robolectric.util.ReflectionHelpers.getField<String>(p, "text").ifEmpty { "*" } }

    protected val bar get() = windows()[1] as BarView
    protected val ring get() = windows()[2] as RingView
    protected val side get() = windows()[0] as SideView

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
        realFrames()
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

    // ── 0.4: 전화·길 안내·진행 ──

    private fun view(name: String): View = org.robolectric.util.ReflectionHelpers.getField(bar, name)
    private fun words(name: String) = (view(name) as android.widget.TextView).text.toString()
    private val asks get() = (view("asks") as android.view.ViewGroup).let { g -> (0 until g.childCount).map { g.getChildAt(it) as android.widget.TextView } }
    private fun lay() = bar.layoutParams.let { p -> bar.measure(View.MeasureSpec.makeMeasureSpec(p.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(p.height, View.MeasureSpec.EXACTLY)); bar.layout(0, 0, p.width, p.height) }
    /** 창 안에서 그 단추의 가운데 */
    private fun mid(v: View): Pair<Float, Float> { val at = android.graphics.Rect(0, 0, v.width, v.height); bar.offsetDescendantRectToMyCoords(v, at); return at.exactCenterX() to at.exactCenterY() }
    private fun poke(at: Pair<Float, Float>, wait: Long = 0) { touch(0, at.first, at.second); touch(1, at.first, at.second); idle(wait) }
    private fun put(vararg x: Live) { Hub.setLive(x.toList()); idle(); lay() }

    /** 모든 거리의 알약과 카드. 가려진 것, 그림 없는 것, 긴 것도 */
    private fun lives(): List<Pair<String, Live>> {
        val long = "서울특별시 강서구 마곡중앙로 우리동네 큰나무 아래 첫번째 집 김수한무거북이와두루미"
        return listOf(
            "call-in" to ringingCall(), "call-in-photo" to ringingCall().copy(photo = face), "call-in-hidden" to ringingCall("").copy(icon = null),
            "call-in-video" to ringingCall(long).copy(video = true, appName = "메신저"), "call-in-apps" to ringingCall().copy(buttons = apps("받기", "거절", "메시지로 답하기는 다음에")),
            "call-on" to call(), "call-on-hour" to call(3_725), "call-on-no-time" to call().copy(startedAt = 0), "call-on-hidden" to call().copy(name = ""), "call-on-bare" to call().copy(name = "", startedAt = 0, buttons = emptyList(), video = true),
            "route" to route(), "route-white" to route().copy(picture = mark(Color.WHITE)), "route-color" to route().copy(picture = mark(Color.WHITE, 0xFF1B7F4B.toInt()), arrival = "", buttons = emptyList()), "route-hidden" to route().copy(picture = null, icon = null, brief = "", title = "", text = "", arrival = "", buttons = emptyList()),
            "route-long" to route().copy(brief = "toward Seongnam-daero 1234beon-gil", title = long, text = long, arrival = "Arrive tomorrow at 12:39 a.m. (GMT+9)", buttons = apps("안내를 지금 바로 끝내기", "다른 길로 다시 찾아보기", "소리 끄기", "넷째")),
            "track" to delivery(), "track-title" to delivery().copy(brief = "", percent = -1, picture = mark(Color.WHITE, 0xFFE0A03D.toInt(), app.punchring.R.drawable.ic_notice), arrival = ""), "task" to download(), "task-end" to download(100).copy(title = "아주긴파일이름".repeat(8) + ".mp4"), "task-hidden" to download().copy(title = "", text = "", buttons = emptyList()),
        )
    }

    @Test fun livePills() {
        overlay.show()
        Prefs(service).barLength = BarLength.LONG
        still()     // 자라는 동안 통화 시간이 흐르지 않게
        val want = mapOf("call-in" to "한지우", "call-in-hidden" to "전화가 왔어요", "call-on" to "3:12", "call-on-hour" to "1:02:05", "call-on-no-time" to "통화 중", "call-on-hidden" to "3:12", "call-on-bare" to "영상 통화 중",
            "route" to "300 m", "route-hidden" to "산책지도", "track" to "12분", "track-title" to "라이더가 달빛분식에서 출발했어요", "task" to "37%", "task-hidden" to "37%")
        val shots = lives().mapIndexed { i, (name, x) -> put(x); want[name]?.let { assertEquals(name, it, words("pillText")) }; inside(name); snap(56, light = i % 2 == 0) }
        sheet(shots, 3, "live-1-pills")
        for (s in listOf(BarShape.BOX, BarShape.BARE)) { Prefs(service).barShape = s; sheet(lives().flatMap { (_, x) -> put(x); listOf(true, false).map { snap(56, it) } }, 4, "live-1-pills-${s.name.lowercase()}") }
        Prefs(service).textColor = Color.BLACK; sheet(lives().map { (_, x) -> put(x); snap(56, light = true) }, 4, "live-1-pills-bare-black")
    }

    @Test fun liveCards() {
        overlay.show()
        val shots = lives().map { (name, x) ->
            put(x, music()); bar.expand(); idle(400); inside(name); lay()
            for (v in asks) {
                assertTrue("$name ${v.text} 누르는 곳", v.height >= 48 * service.resources.displayMetrics.density - 1 && v.width >= 48 * service.resources.displayMetrics.density)
                assertEquals("android.widget.Button", v.createAccessibilityNodeInfo().className)
                if (x is Live.Call && name != "call-in-apps") assertTrue("$name ${v.text} 가 다 보인다", v.layout.getEllipsisCount(0) == 0)
            }
            assertTrue("$name 단추는 셋까지", asks.size <= 3)
            assertTrue("$name 제목이 비지 않는다", words("title").isNotEmpty())
            snap(270, light = true).also { bar.collapse(); idle(400) }
        }
        sheet(shots, 5, "live-2-cards")
    }

    /** 여러 장을 한 장에 모아 [columns] 줄로 */
    private fun sheet(shots: List<Bitmap>, columns: Int, name: String) {
        val k = 0.6f; val w = (shots[0].width * k).toInt(); val h = (shots[0].height * k).toInt()
        val b = Bitmap.createBitmap((w + 12) * columns, (h + 12) * ((shots.size + columns - 1) / columns), Bitmap.Config.ARGB_8888)
        val c = Canvas(b); c.drawColor(0xFF7F8893.toInt())
        shots.forEachIndexed { i, x -> c.drawBitmap(x, null, android.graphics.Rect(0, 0, w, h).apply { offset(i % columns * (w + 12), i / columns * (h + 12)) }, Paint(Paint.FILTER_BITMAP_FLAG)) }
        save(b, name)
    }

    /** 단추는 보이는 차례가 아니라 알림에 달린 차례로 core 에 간다. 빈 곳은 그 화면을 연다 */
    @Test fun liveButtons() {
        overlay.show(); idle(2000)
        put(ringingCall()); bar.expand(); idle(400); lay()
        assertEquals("거절은 왼쪽, 받기는 오른쪽", listOf("거절", "받기"), asks.map { it.contentDescription.toString() })
        assertTrue("떨어져 있다", asks[1].left - asks[0].right >= 24 * service.resources.displayMetrics.density)
        poke(mid(asks[0]), 1000); poke(mid(asks[1]), 1000)
        assertEquals(listOf("press call 1", "press call 0"), calls); calls.clear()
        put(route().copy(buttons = apps("가", "나", "다", "라"))); idle(1000)
        assertEquals("전화가 끊기면 접힌다", false, bar.expanded)
        bar.expand(); idle(400); lay()
        assertEquals(listOf("가", "나", "다"), asks.map { it.text.toString() })
        poke(mid(asks[2]), 1000); asks[1].performClick(); idle(1000)
        assertEquals(listOf("press nav 2", "press nav 1"), calls); calls.clear()
        assertTrue(bar.expanded)
        poke(mid(view("title"))); idle(400)
        assertEquals("빈 곳", listOf("open nav"), calls); assertFalse(bar.expanded); calls.clear()
        for (x in listOf(ringingCall(), call(), delivery(), download())) { put(x); bar.expand(); idle(1000); lay(); poke(mid(view("title")), 1000) }
        assertEquals(listOf("open call", "open call", "open food", "open file"), calls)
    }

    /** 두 번 눌러도 한 번. 받자마자 같은 자리에 들어선 끊기도, 딴 거리로 바뀐 카드의 빈 곳도 바로는 안 눌린다 */
    @Test fun noSecondPress() {
        overlay.show(); idle(2000)
        put(ringingCall(), music()); bar.expand(); idle(400); lay()
        val at = mid(asks[1])
        poke(at); poke(at)
        assertEquals("두 번 눌러도 한 번", listOf("press call 0"), calls)
        idle(1000); put(call(0), music()); shoot("live-3-answered", 230)
        assertEquals(listOf("끊기"), asks.map { it.contentDescription.toString() })
        poke(at); asks[0].performClick(); idle(100)
        assertEquals("막 바뀐 자리의 끊기", listOf("press call 0"), calls); assertTrue(bar.expanded)
        idle(1000); poke(at)
        assertEquals("조금 뒤에는 눌린다", listOf("press call 0", "press call 0"), calls); calls.clear()
        // 누르고 있는 사이 바뀌면 떼도 안 눌린다
        put(ringingCall(), music()); idle(1000); lay()
        touch(0, at.first, at.second); put(call(0), music()); idle(1000); touch(1, at.first, at.second); idle(100)
        assertTrue("누르는 도중 바뀐 것: $calls", calls.isEmpty())
        // 같은 알림에서 전화 건 사람만 바뀌어도 앞사람을 보고 누른 것이 뒷사람에게 가지 않는다
        put(ringingCall("모르는 번호"), music()); idle(1000); lay()
        val spam = mid(asks[0]); touch(0, spam.first, spam.second); put(ringingCall("엄마"), music()); touch(1, spam.first, spam.second); idle(100)
        poke(mid(asks[0])); assertTrue("딴 사람: $calls", calls.isEmpty())
        // 받으려던 전화를 막 울리기 시작한 타이머가 밀어내지 않는다
        idle(1000); val done = Live.Timer(endsAt = now, totalMs = 1000, ringing = true)
        put(ringingCall("엄마"), done, music()); assertEquals("엄마", words("title"))
        put(call(0), done, music()); idle(1000)
        // 상대가 끊으면 접힌다. 바깥을 누르는 것은 언제나 듣는다
        Hub.setLive(listOf(music())); idle(400)
        assertFalse(bar.expanded); assertEquals("밤편지", words("pillText"))
        put(delivery(), music()); bar.expand(); idle(1000); lay(); Hub.setLive(listOf(music())); idle(); lay()
        poke(mid(view("play"))); assertTrue("딴 거리로 막 바뀐 카드", calls.isEmpty() && bar.expanded)
        touch(android.view.MotionEvent.ACTION_OUTSIDE, 0f, 0f); idle(400); assertFalse(bar.expanded)
    }

    /** 1초에 여러 번 바뀌는 내려받기: 단추도 그림도 그대로고, 누르던 손짓이 살아 있다 */
    @Test fun steadyProgress() {
        overlay.show(); idle(2000)
        put(download(1)); bar.expand(); idle(400); lay()
        val held = asks.toList(); val picture = (view("art") as android.widget.ImageView).drawable; val at = mid(asks[0]); val box = (bar.layoutParams as WindowManager.LayoutParams).run { listOf(x, y, width, height) }
        touch(0, at.first, at.second)
        for (p in 2..99) {
            put(download(p))
            assertEquals("$p%", words("pillText")); assertEquals("$p%", words("total")); assertEquals(p * 10, (view("progress") as android.widget.ProgressBar).progress)
        }
        asks.zip(held).forEach { (a, b) -> assertSame(b, a) }; assertSame(picture, (view("art") as android.widget.ImageView).drawable)
        assertEquals("카드 크기도 그대로", box, (bar.layoutParams as WindowManager.LayoutParams).run { listOf(x, y, width, height) })
        touch(1, at.first, at.second); idle(100)
        assertEquals(listOf("press file 0"), calls)
        // 바탕 없는 바로 바꾸면 값이 그대로여도 그림 색은 따라온다
        bar.collapse(); idle(400); put(route())
        for ((shape, ink) in listOf(BarShape.BARE to Color.BLACK, BarShape.PILL to Color.WHITE)) { Prefs(service).apply { barShape = shape; textColor = Color.BLACK }; idle(100); assertEquals(ink, (view("pillIcon") as android.widget.ImageView).imageTintList!!.defaultColor) }
    }

    /** 저절로 펼치지 않는다. 펼쳐 놓은 카드에는 걸려 온 전화가 바로 들어오되, 밀어서 딴 것을 보면 되돌리지 않는다 */
    @Test fun callWhileOpen() {
        overlay.show(); idle(2000)
        put(music(), download()); put(ringingCall(), music(), download())
        assertFalse("저절로 안 펼친다", bar.expanded); assertEquals("한지우", words("pillText"))
        put(music(), download()); bar.expand(); idle(400); lay()
        put(download(), music()); assertEquals("차례가 바뀌어도 보던 것", "밤편지", words("title")); assertEquals("2/2", words("count"))
        put(ringingCall(), download(), music()); shoot("live-3-call-while-open", 230)
        assertEquals("한지우", words("title")); assertEquals("1/3", words("count"))
        poke(mid(asks[1])); assertTrue("음악을 누르려던 손가락이 전화를 받지 않는다", calls.isEmpty())
        idle(1000); swipe(-300f, 0f); assertEquals("파일함", words("source"))
        put(ringingCall(), download(80), music()); assertEquals("되돌리지 않는다", "파일함", words("source"))
        Hub.setLive(listOf(ringingCall(), Live.Timer(endsAt = now, totalMs = 1000, ringing = true), download(81))); idle()
        assertEquals("막 울리기 시작한 타이머도 바로", "타이머", words("source"))
        // 목록을 보는 중이면 목록 그대로, 접으면 전화
        bar.collapse(true); put(music()); bar.openShelf(many); idle(400); put(ringingCall(), music()); idle()
        assertEquals("쌓인 알림", words("source")); assertEquals(View.GONE, view("asks").visibility)
        bar.collapse(); idle(400); assertEquals("한지우", words("pillText"))
    }

    /** 통화 시간은 접었을 때도 흐르고, 읽어 주는 말에 걸려 온 전화와 진행이 들어간다 */
    @Test fun callClockAndSpeech() {
        overlay.show(); put(call(58)); assertEquals("0:58", words("pillText"))
        idle(3100); assertEquals("1:01", words("pillText")); assertEquals("1:01", words("body")); assertEquals("한지우", words("title"))
        overlay.setHidden(true); idle(60_000); overlay.setHidden(false); idle(); assertEquals("2:01", words("pillText"))
        put(call().copy(startedAt = 0)); assertEquals("통화 중", words("pillText")); assertEquals("통화 중", words("body"))
        put(ringingCall()); assertEquals("전화가 왔어요, 한지우. 누르면 펼쳐요", bar.contentDescription)
        put(ringingCall("")); assertEquals("전화, 전화가 왔어요. 누르면 펼쳐요", bar.contentDescription)
        put(delivery()); assertEquals("새참배달, 라이더가 달빛분식에서 출발했어요, 김밥 두 줄, 떡볶이, 오후 7:05 도착 예정, 12분", view("card").contentDescription)
        put(download()); assertEquals("파일함, 제주도 가족사진.zip, 111MB / 300MB, 37%", view("card").contentDescription)
    }

    // ── 0.5: 짧은 알약 ──

    /** 알약에 뜨는 거리 모두 */
    private fun briefs(): List<Pair<String, Live>> = listOf(
        "music" to music(), "music-off" to music(false), "notice" to notice(), "notice-long" to notice().copy(title = "김수한무거북이와두루미"), "notice-four" to notice().copy(title = "선우은숙"),
        "timer" to Live.Timer(endsAt = now + 161_000, totalMs = 180_000), "timer-paused" to Live.Timer(endsAt = 0, totalMs = 180_000, pausedLeft = 161_000), "timer-day" to Live.Timer(endsAt = now + 86_300_000, totalMs = 86_400_000), "timer-end" to Live.Timer(endsAt = now, totalMs = 1000, ringing = true),
        "record" to Live.Recording(startedAt = now - 83_000), "charge" to Live.Charging(watts = 25f, minutesToFull = 42), "charge-slow" to Live.Charging(watts = 7.5f, minutesToFull = 42), "charge-unknown" to Live.Charging(watts = 0f, minutesToFull = -1), "low" to Live.LowBattery(percent = 15), "low-one" to Live.LowBattery(percent = 5),
    ) + lives() + listOf("route-km" to route().copy(brief = "12.4 km"), "track-percent" to delivery().copy(brief = ""), "task-one" to download(3),
        "notice-number" to notice().copy(title = "3월 정산 내역을 보냈습니다"), "call-number" to ringingCall("010-1234-5678"))

    /** 거리마다 오른쪽에 나오는 것. "~" 는 오르내리는 막대 */
    @Test fun shortPills() {
        overlay.show(); still()
        val want = mapOf("music" to "~", "music-off" to "~", "notice" to "민지", "timer" to "2:41", "timer-paused" to "2:41", "timer-end" to "시간 끝", "record" to "1:23", "charge" to "25W", "charge-unknown" to "충전 중", "low" to "15%", "call-in" to "한지우", "call-in-hidden" to "전화", "call-on" to "3:12", "call-on-hour" to "1:02:05", "call-on-no-time" to "통화 중", "call-on-bare" to "통화 중",
            "route" to "300 m", "route-hidden" to "산책지도", "track" to "12분", "track-percent" to "65%", "track-title" to "라이더가 달빛분식에서 출발했어요", "task" to "37%", "task-hidden" to "37%", "task-end" to "100%")
        val cut = setOf("notice-long", "call-in-video", "route-long", "track-title", "notice-number", "call-number")
        for (shape in BarShape.entries) {
            Prefs(service).barShape = shape; idle()
            val shots = briefs().mapIndexed { i, (name, x) ->
                put(x); balanced("$shape $name"); inside(name)
                val text = view("pillText") as android.widget.TextView
                want[name]?.let { assertEquals(name, it, if (text.width == 0) "~" else words("pillText")) }
                if (text.width > 0) assertEquals("$name 줄임표 ${text.paint.measureText(text.text.toString())} / ${text.width}", name in cut, text.paint.measureText(text.text.toString()) > text.width + 0.5f)
                assertTrue("$name 글자 ${text.textSize}", text.textSize >= 11 * service.resources.displayMetrics.density)
                snap(56, light = i % 2 == 0)
            }
            sheet(shots, 4, if (shape == BarShape.PILL) "short-1-pills" else "short-1-pills-${shape.name.lowercase()}")
        }
        // 줄여 쓴 말도 읽어 줄 때는 다 읽는다
        put(ringingCall("")); assertEquals("전화, 전화가 왔어요. 누르면 펼쳐요", bar.contentDescription)
        put(Live.LowBattery(percent = 15)); assertEquals("배터리, 15% 남음. 누르면 펼쳐요", bar.contentDescription)
        put(delivery().copy(brief = "")); assertEquals("새참배달, 라이더가 달빛분식에서 출발했어요, 65%. 누르면 펼쳐요", bar.contentDescription)
        put(music()); assertEquals("음악, 밤편지. 누르면 펼쳐요", bar.contentDescription)
        for (lang in listOf("ko", "en")) for (id in listOf(app.punchring.R.string.bar_brief_done, app.punchring.R.string.bar_brief_charging, app.punchring.R.string.bar_brief_call_in, app.punchring.R.string.bar_brief_call_on)) {
            val c = service.createConfigurationContext(android.content.res.Configuration(service.resources.configuration).apply { setLocale(java.util.Locale.forLanguageTag(lang)) })
            val w = (view("pillText") as android.widget.TextView).run { paint.textSize = 13 * resources.displayMetrics.density; paint.measureText(c.getString(id)) / resources.displayMetrics.density }
            assertTrue("${c.getString(id)} 가 보통 크기로 들어간다: $w", w <= 44)
        }
        for (on in listOf(true, false)) { Prefs(service).barWave = on; idle(); assertTrue("막대는 스위치와 상관없다", view("beat").layoutParams.width > 0) }
    }

    /** 긴 알약은 0.4 그대로다. 숫자는 0.4 에서 잰 것: 구멍에서 왼쪽 끝, 오른쪽 끝까지(px). 상단바 자리의 시각은 자릿수로 폭이 달라져 12:34 로 둔다 */
    @Test fun longStays() {
        Prefs(service).barLength = BarLength.LONG; overlay.show(); still()
        val was = listOf(
            "CAMERA: music 139 189, notice 139 158, notice-long 139 401, timer 139 162, timer-end 139 197, charge 139 164, charge-unknown 139 197, low 139 229, call-in-hidden 139 290, call-on-bare 139 267, route 139 191, track-title 139 401, track-percent 139 401, task 139 159",
            "CAMERA~: music 139 249",
            "BAR_START: music 39 353, notice 39 322, notice-long 39 601, timer 39 326, timer-end 39 361, charge 39 328, charge-unknown 39 361, low 39 393, call-in-hidden 39 454, call-on-bare 39 431, route 39 355, track-title 39 733, track-percent 39 733, task 39 323",
            "BAR_START~: music 39 413",
            "BAR_END: music 342 39, notice 311 39, notice-long 590 39, timer 315 39, timer-end 350 39, charge 317 39, charge-unknown 350 39, low 382 39, call-in-hidden 443 39, call-on-bare 420 39, route 344 39, track-title 722 39, track-percent 722 39, task 312 39",
            "BAR_END~: music 402 39",
        )
        val got = Mount.entries.flatMap { mount -> listOf(false, true).map { wave ->
            Prefs(service).apply { this.mount = mount; barWave = wave }; idle()
            "$mount${if (wave) "~" else ""}: " + (if (wave) listOf("music") else listOf("music", "notice", "notice-long", "timer", "timer-end", "charge", "charge-unknown", "low", "call-in-hidden", "call-on-bare", "route", "track-title", "track-percent", "task")).joinToString { name ->
                put(briefs().toMap()[name]!!); if (mount != Mount.CAMERA) bar.clock = "12:34"; val cx = Math.round(inner<Float>("cx"))
                (bar.layoutParams as WindowManager.LayoutParams).run { "$name ${cx - x} ${x + width - cx}" }
            }
        } }
        assertEquals(was.joinToString("\n"), got.joinToString("\n"))
        put(Live.LowBattery(percent = 15)); assertEquals("15% 남음", words("pillText")); put(briefs().toMap()["track-percent"]!!); assertEquals("라이더가 달빛분식에서 출발했어요", words("pillText"))
    }

    // ── 자라고 줄기 ──

    private val pane get() = bar.layoutParams as WindowManager.LayoutParams
    private val passes get() = pane.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0
    private class Frame(val pill: android.graphics.RectF, val window: android.graphics.Rect, val shot: Bitmap?)
    /** realFrames 에서는 시계를 조금씩 옮겨야 다음 장이 온다 */
    private fun play(ms: Int) = repeat(ms / 16 + 1) { idle(16) }
    /** [ms] 동안 16ms 마다 한 장씩. 장마다 알약이 창 안에 있고 구멍에서 좌우가 같은지 본다 */
    private fun film(ms: Int, shoot: Boolean = false, even: Boolean = true): List<Frame> = (0 until ms / 16).map {
        val pill = android.graphics.RectF(inner<android.graphics.RectF>("pill")); val cx = inner<Float>("cx")
        val w = pane.run { android.graphics.Rect(x, y, x + width, y + height) }
        if (!pill.isEmpty) assertTrue("$it 장째 알약 $pill 이 창 $w 밖", android.graphics.RectF(w).apply { inset(-0.5f, -0.5f) }.contains(pill))
        if (even && !pill.isEmpty) assertEquals("$it 장째 좌우", cx - pill.left, pill.right - cx, 0.1f)
        val f = Frame(pill, w, if (shoot) snap(56, light = true) else null)
        idle(16); f
    }
    private fun List<Frame>.widths() = map { it.pill.width() }

    /** 구멍에서 좌우로 같이 자라 살짝 튕기고, 0.4초 안에 멎고, 없어질 때는 구멍으로 줄어든다 */
    @Test fun growsFromHole() {
        val d = service.resources.displayMetrics.density
        realFrames(); overlay.show(); play(500)
        val ring = 2 * inner<Float>("ring")
        Hub.setLive(listOf(notice()))
        assertEquals("링 뒤에서 시작한다", ring, inner<android.graphics.RectF>("pill").width(), 1f)
        val grow = film(480, shoot = true); val full = inner<android.graphics.RectF>("pillBox").width()
        val w = grow.widths()
        assertTrue("도중이 보인다 $w", w.count { it > ring + 1 && it < full - 1 } >= 6)
        assertTrue("살짝 튕긴다 ${w.max()} / $full", w.max() > full + 1 && w.max() < full + 8 * d)
        assertEquals("0.4초 뒤에는 멎어 있다", full, w[25], 0f)
        for (f in grow) assertTrue("창이 다 자란 알약보다 넓지 않다 ${f.window}", f.window.width() <= full + 8 * d && f.window.height() <= inner<android.graphics.RectF>("pillBox").height() + 2 * d)
        assertEquals("멎으면 창은 알약만 하다", full, pane.width.toFloat(), 2f)
        // 이름이 길어지면 이어서 넓어진다
        val was = pane.width
        Hub.setLive(listOf(notice().copy(title = "김수한무거북이와두루미")))
        val wide = film(480, shoot = true); val next = wide.widths()
        assertEquals("보던 폭에서 이어진다", full, next[0], 0f); assertTrue(next.last() > was + 10 * d)
        assertTrue("뚝 끊기지 않는다 $next", next.zipWithNext { a, b -> kotlin.math.abs(b - a) }.max() < 10 * d)
        // 줄어드는 동안 누름은 아래 앱으로 간다
        assertFalse(passes)
        Hub.setLive(emptyList())
        assertTrue("벌써 비켜 준다", passes); assertTrue(bar.isShown); assertFalse(bar.showing)
        bar.performClick(); assertFalse("사라지는 알약은 안 펼쳐진다", bar.expanded)
        assertFalse("옆 글자가 줄어드는 알약과 겹친다", side.showSides)
        val leave = film(240, shoot = true); val out = leave.widths().filter { it > 0 }
        assertTrue("다 줄어들면 옆 글자가 돌아온다", side.showSides)
        assertTrue("줄기만 한다 $out", out.zipWithNext { a, b -> b <= a }.all { it } && out.last() < ring + 20 * d)
        assertFalse(bar.isShown); assertFalse(passes); assertEquals("창도 치운다", 1, pane.width)
        sheet(listOf(0, 3, 5, 7, 9, 13, 16, 24).map { grow[it].shot!! } + listOf(0, 3, 5, 7, 9, 13, 16, 24).map { wide[it].shot!! } + listOf(0, 3, 5, 6, 7, 8, 9, 12).map { leave[it].shot!! }, 4, "short-2-motion")
    }

    /** 자라거나 줄어드는 도중에 일어나는 일: 새 거리, 누르기, 숨기, 잠금, 자리 옮기기 */
    @Test fun midway() {
        val d = service.resources.displayMetrics.density
        realFrames(); overlay.show(); play(500)
        fun pill() = inner<android.graphics.RectF>("pill")
        fun rest(what: String) { assertEquals(what, inner<android.graphics.RectF>("pillBox"), pill()); assertNull(what, inner<Any?>("grow")); assertEquals(what, pill().width(), pane.width.toFloat(), 2f); assertFalse(what, passes) }
        // 줄어드는 도중 새 거리가 오면 그 폭에서 다시 자란다
        Hub.setLive(listOf(notice())); play(500); rest("다 자람"); Hub.setLive(emptyList()); play(80)
        val half = pill().width(); assertTrue(half < pane.width - 2 * d)
        Hub.setLive(listOf(music())); assertEquals(half, pill().width(), 0f); assertFalse("다시 눌린다", passes); play(480); rest("다시 자람")
        // 자라는 도중 펼치면 그 모습에서 이어진다
        Hub.setLive(emptyList()); play(500); Hub.setLive(listOf(notice())); play(64); val young = pill().width(); assertTrue(young < inner<android.graphics.RectF>("pillBox").width() - 10 * d)
        bar.expand(); assertEquals("뚝 커지지 않는다", young, pill().width(), 0f)
        assertTrue(film(480, even = false).widths().zipWithNext { a, b -> b - a }.max() < 20 * d); assertTrue(bar.expanded); bar.collapse(); play(500); rest("펼쳤다 접음")
        // 자라는 도중 누르면 펼쳐진다
        Hub.setLive(emptyList()); play(500); Hub.setLive(listOf(notice())); play(64); lay()
        touch(0, pane.width / 2f, 40f); touch(1, pane.width / 2f, 40f); play(500); assertTrue(bar.expanded); bar.collapse(); play(800); rest("접음")
        // 읽던 알림을 접으면 카드가 알약으로, 알약이 구멍으로. 그동안 카드만 한 창이 터치를 막지 않는다
        bar.expand(); play(500); Hub.setLive(emptyList()); idle(); assertTrue(bar.expanded); bar.collapse()
        var seen = false; repeat(40) { if (bar.leaving) { seen = true; assertTrue(passes) }; idle(16) }
        assertTrue(seen); assertFalse(bar.isShown || bar.leaving || passes)
        // 숨기거나 잠그면 바로 끝난다. 다시 나오면 다 자란 채다
        Hub.setLive(listOf(notice())); play(48); overlay.setHidden(true); assertNull(inner<Any?>("grow")); assertFalse(bar.isShown); overlay.setHidden(false); idle(16); assertTrue(bar.isShown); rest("숨었다 나옴")
        Hub.setLive(emptyList()); play(48); assertTrue(bar.leaving); overlay.setHidden(true); assertFalse(bar.leaving); overlay.setHidden(false); idle(16); assertFalse(bar.isShown)
        Hub.setLive(listOf(notice())); play(500); Hub.setLive(emptyList()); overlay.fold(); assertFalse("잠기면 이름이 남지 않는다", bar.isShown || bar.leaving)
        // 자리가 바뀌면 옛 자리에서 미끄러지지 않는다
        Hub.setLive(listOf(notice())); play(48); Prefs(service).setFit("cover", Fit(60, 20, 6, 9)); idle(16); rest("자리 옮김"); balanced("자리 옮김")
        Prefs(service).setFit("cover", Fit(50, 20, 6, 9)); idle(16); rest("멈춰 있다 옮김"); balanced("멈춰 있다 옮김")
        // 길이를 바꿔도, 떼어도 남는 움직임이 없다
        Hub.setLive(listOf(music())); play(48); Prefs(service).barLength = BarLength.LONG; idle(16); rest("긴 알약")
        Prefs(service).barLength = BarLength.SHORT; idle(16); balanced("도로 짧게")
        Hub.setLive(listOf(notice())); play(48); val old = bar; overlay.release(); assertNull(org.robolectric.util.ReflectionHelpers.getField<Any?>(old, "grow")); overlay.show(); play(500); rest("다시 붙임")
    }

    /** 한쪽에 모으는 자리, 바탕 없는 바, 자라는 도중의 누름을 그림으로도 남긴다. 모아 놓은 자리에서는 그림이 글 위를 지나가지 않는다 */
    @Test fun growsElsewhere() {
        realFrames(); overlay.show(); play(500)
        val at = listOf(0, 3, 5, 7, 9, 13, 16, 24); val rows = ArrayList<Bitmap>()
        fun film(what: String) { val shots = ArrayList<Bitmap>(); repeat(30) { i ->
            shots += snap(56, light = true)
            val icon = view("pillIcon"); val text = view("pillText")
            if (!inner<Boolean>("split") && icon.alpha > 0) assertTrue("$what $i 장째 그림 ${icon.x}..${icon.x + icon.width}, 글 ${text.x}", icon.x + icon.width <= text.x)
            idle(16)
        }; rows += at.map { shots[it] } }
        fun next(x: Live) { Hub.setLive(emptyList()); play(500); Hub.setLive(listOf(x)) }
        next(notice()); film("가운데")
        Prefs(service).setFit("cover", Fit(400, 20, 6, 9)); play(100); next(notice().copy(title = "선우은숙")); assertFalse(inner("split")); film("화면 오른쪽 끝")
        Prefs(service).setFit("cover", Fit(0, 20, 6, 9)); Prefs(service).mount = Mount.BAR_END; play(100); next(notice().copy(title = "선우은숙")); film("상단바 오른쪽 끝")
        Prefs(service).mount = Mount.CAMERA; Prefs(service).barShape = BarShape.BARE; play(100); next(notice()); film("바탕 없이")
        Hub.setLive(emptyList()); assertFalse(side.showSides); film(240, shoot = true, even = false).let { f -> rows += listOf(0, 2, 4, 5, 6, 8, 10, 14).map { f[it].shot!! } }
        sheet(rows, 8, "short-2-motion-more")
        Prefs(service).barShape = BarShape.PILL; play(100); next(notice()); play(64); bar.expand()
        sheet((0 until 24).map { snap(150, light = true).also { idle(16) } }.filterIndexed { i, _ -> i < 12 || i % 3 == 2 }, 4, "short-2-motion-press")
    }

    /** 카드나 목록에 가려 안 보이는 막대는 그리지 않고, 접으면 다시 움직인다 */
    @Test fun hiddenBeatRests() {
        overlay.show(); Hub.setLive(listOf(music())); idle(500); assertTrue(view("beat").isShown)
        for (open in listOf({ bar.expand() }, { bar.openShelf(many) })) {
            open(); idle(500); assertFalse("투명한 채 계속 그린다", view("beat").isShown)
            bar.collapse(); idle(500); assertTrue(view("beat").isShown)
        }
    }

    /** 0.1초마다 오는 값: 자릿수가 바뀔 때만 폭이 바뀌고, 그 밖에는 가만히 있다 */
    @Test fun steadyPill() {
        realFrames(); overlay.show(); play(500)
        Hub.setLive(listOf(download(1))); play(500)
        val widths = ArrayList<Float>(); val moved = ArrayList<Int>()
        for (p in 2..100) { Hub.setLive(listOf(download(p))); val w = film(96).widths(); widths += w; if (w.distinct().size > 1) moved += p }
        play(500); balanced("다 받음")
        assertTrue("움직인 때 $moved", moved.isNotEmpty() && moved.all { it in 10..14 || it == 100 })
        assertTrue("넓어지다 튕긴 만큼만 줄어든다", widths.zipWithNext { a, b -> a - b }.max() < 2 * service.resources.displayMetrics.density)
        // 거리도 자릿수가 그대로면 가만히
        Hub.setLive(listOf(route().copy(brief = "950 m"))); play(500)
        for (m in 940 downTo 110 step 10) { Hub.setLive(listOf(route().copy(brief = "$m m"))); assertEquals("$m m", 1, film(96).widths().distinct().size) }
        // 글자 폭이 조금 달라도 칸은 4dp 씩만 바뀐다
        val step = Math.round(4 * service.resources.displayMetrics.density)
        for (brief in listOf("110 m", "1.2 km", "3분", "12분", "곧 도착")) {
            Hub.setLive(listOf(route().copy(brief = brief))); play(500)
            val cell = inner<android.graphics.RectF>("pillBox").right - inner<Float>("cx") - inner<Float>("ring")
            assertEquals("$brief 칸 $cell", 0f, cell % step, 0f)
        }
    }

    /** 애니메이션을 껐거나 절전이면 바로 바뀌고, 막대도 안 움직인다 */
    @Test fun withoutMotion() {
        realFrames(); overlay.show(); play(500)
        fun check(what: String) {
            for (x in listOf(music(), notice(), notice().copy(title = "김수한무거북이와두루미"))) { Hub.setLive(listOf(x)); assertEquals("$what ${x.id}", inner<android.graphics.RectF>("pillBox"), inner<android.graphics.RectF>("pill")); assertNull(inner<Any?>("grow")); balanced(what) }
            Hub.setLive(emptyList()); assertFalse("$what 바로 없어진다", bar.isShown || bar.leaving)
            // 막대: 시간이 흘러도 그림이 같다
            Hub.setLive(listOf(music())); val a = snap(56, true); play(300); assertTrue("$what 막대", a.sameAs(snap(56, true)))
            Hub.setLive(emptyList()); play(100)
        }
        Hub.setLive(listOf(music())); play(500); val a = snap(56, true); play(300); assertFalse("평소에는 막대가 움직인다", a.sameAs(snap(56, true))); Hub.setLive(emptyList()); play(500)
        Hub.update { it.copy(powerSave = true) }; play(100); check("절전"); Hub.update { it.copy(powerSave = false) }; play(100)
        still(); check("애니메이션 끔")
    }
}
