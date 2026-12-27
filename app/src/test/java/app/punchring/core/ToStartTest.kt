package app.punchring.core

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Path
import android.graphics.PathMeasure
import android.media.AudioManager
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import app.punchring.core.ToStart.Move
import app.punchring.model.Hub
import app.punchring.model.Prefs
import app.punchring.model.Tap
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class ToStartTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val made = Robolectric.buildService(RingService::class.java).create()
    private val service: RingService = made.get()
    private val madeScroll = Robolectric.buildService(ScrollService::class.java).create()
    private val scroll: ScrollService = madeScroll.get()
    private val info = AccessibilityServiceInfo().apply { eventTypes = SCROLLS }     // 지난번에 못 되돌리고 죽은 채로 시작한다
    private val gestures get() = shadowOf(scroll).gesturesDispatched

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    /** 누르고, 첫 손짓이 나갈 때까지 */
    private fun tap() { Quick.run(service, Tap.TO_START); idle(501) }
    /** 마지막 손짓이 끝났다고 알린다 */
    private fun lift(ok: Boolean = true) { gestures.last().run { if (ok) callback().onCompleted(description()) else callback().onCancelled(description()) }; idle(1) }
    private fun send(to: AccessibilityService, type: Int, pkg: String, cls: String, edit: AccessibilityEvent.() -> Unit = {}) {
        @Suppress("DEPRECATION") val e = AccessibilityEvent.obtain(type).apply { packageName = pkg; className = cls; edit() }
        to.onAccessibilityEvent(e); idle(1)
    }
    private fun window(pkg: String, cls: String = "$pkg.Main", change: Int = 0) {
        if (cls == "$pkg.Main") shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(pkg, cls))
        send(service, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, pkg, cls) { contentChangeTypes = change }
    }
    /** 알림창이 열렸거나, 위로 알림이 잠깐 떴다 */
    private fun shade() = window("com.android.systemui", "android.widget.FrameLayout")
    private fun scrolled(y: Int, pkg: String = "news") = send(scroll, AccessibilityEvent.TYPE_VIEW_SCROLLED, pkg, "android.widget.ScrollView") { scrollY = y; maxScrollY = 90_000; scrollDeltaX = 0; scrollDeltaY = -40 }
    private fun reach(at: Int) = gestures[at].description().getStroke(0).path.length()
    private fun Path.length() = PathMeasure(this, false).length

    @Before fun connect() {
        // 시스템 대신 답하는 가짜 연결. 받는 이벤트 종류를 들여다보려고
        val type = Class.forName("android.accessibilityservice.IAccessibilityServiceConnection")
        val fake = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, m, args ->
            when (m.name) { "getServiceInfo" -> info; "setServiceInfo" -> { info.eventTypes = (args[0] as AccessibilityServiceInfo).eventTypes; null }; else -> if (m.returnType == Boolean::class.java) false else null }
        }
        ReflectionHelpers.callStaticMethod<Any?>(Class.forName("android.view.accessibility.AccessibilityInteractionClient"), "addConnection",
            ClassParameter(Integer.TYPE, 7), ClassParameter(type, fake), ClassParameter(java.lang.Boolean.TYPE, false))
        ReflectionHelpers.setField(scroll, "mConnectionId", 7)
        shadowOf(scroll).setCanDispatchGestures(true)
        assertFalse(ScrollService.on)
        for (s in listOf(service, scroll)) ReflectionHelpers.callInstanceMethod<Unit>(s, "onServiceConnected")
        idle(50); assertTrue(ScrollService.on)
        assertEquals("붙을 때 바로잡는다", IDLE, info.eventTypes)
        window("news")
    }
    @After fun close() { made.destroy(); madeScroll.destroy(); assertFalse(ScrollService.on) }

    @Test fun decides() {
        fun next(last: Move, index: Int = -1, y: Int = 0, max: Int = 0, dy: Int = -30) = ToStart.next(last, Spot(index, y, max, 0, dy), 8_000f)
        assertNull("안 움직였다", ToStart.next(Move.NUDGE, null, 8_000f))
        assertNull("맨 앞", next(Move.FLICK, y = 0, max = 500))
        assertNull("사람이 거꾸로 넘긴다", next(Move.FLICK, y = 900, max = 9_000, dy = 60))
        assertEquals(Move.FLICK, next(Move.NUDGE, y = 900, max = 9_000)); assertEquals(Move.SWEEP, next(Move.NUDGE, y = 8_001, max = 90_000))
        assertEquals("칸 번호로 아는 목록", Move.SWEEP, next(Move.NUDGE, index = 21)); assertEquals(Move.FLICK, next(Move.SWEEP, index = 20))
        assertEquals("첫 칸이 보여도 덜 왔을 수 있다", Move.NUDGE, next(Move.FLICK, index = 0)); assertEquals(Move.FLICK, next(Move.NUDGE, index = 0))
        assertEquals("아무 숫자도 안 주는 앱은 안 움직일 때까지", Move.FLICK, next(Move.FLICK, dy = -1))
    }

    @Test fun rewindsAndPutsTheEventsBack() {
        tap(); assertEquals(1, gestures.size); assertEquals(SCROLLS, info.eventTypes)
        scrolled(50_000); lift(); idle(310)
        assertEquals("멀면 길게", 2, gestures.size); assertTrue(reach(1) > reach(0) * 5)
        scrolled(3_000); lift(); idle(200); scrolled(1_500); idle(200)
        assertEquals("미끄러지는 동안은 기다린다", 2, gestures.size)
        idle(110); assertEquals(3, gestures.size)
        assertTrue("가까우면 새로 고침이 안 걸리게 짧게", reach(2) < 100 * app.resources.displayMetrics.density)
        send(scroll, AccessibilityEvent.TYPE_VIEW_SCROLLED, "news", "x") { fromIndex = 3; scrollDeltaX = 40; scrollDeltaY = 0 }
        scrolled(0); lift(); idle(310)
        assertEquals("맨 앞에서 멈춘다", 3, gestures.size); assertEquals(IDLE, info.eventTypes)
    }

    @Test fun stopsWhenNothingMovesOrSomethingChanges() {
        val screen = shadowOf(app.getSystemService(PowerManager::class.java))
        fun stopped(why: String, what: () -> Unit) {
            idle(1_000); val before = gestures.size
            tap(); assertEquals(why, before + 1, gestures.size); assertEquals(why, SCROLLS, info.eventTypes)
            what(); assertEquals(why, IDLE, info.eventTypes)
            scrolled(50_000); idle(2_000); assertEquals(why, before + 1, gestures.size)
        }
        stopped("벌써 맨 앞") { lift(); idle(310) }
        stopped("다른 앱의 목록만 움직였다") { scrolled(900, "other"); lift(); idle(310) }
        stopped("다시 눌렀다") { tap() }
        stopped("앱이 바뀌었다") { window("mail"); window("news") }
        stopped("같은 앱의 대화 상자") { window("news", "android.app.AlertDialog"); window("news") }
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName("news", "news.Article"))
        stopped("같은 앱의 다른 화면") { window("news", "news.Article") }
        window("news")
        stopped("알림창을 내렸다") { shade(); window("news") }
        stopped("화면이 꺼졌다") { screen.turnScreenOn(false); app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF)); idle(20); screen.turnScreenOn(true) }
        stopped("답이 안 온다") { idle(15_100) }
        stopped("서비스가 끊겼다") { scroll.onUnbind(null) }
    }

    /** 링에 손을 대는 순간 시스템이 손짓을 끊는다. 그 누르기는 멈추라는 뜻이다 */
    @Test fun touchThatCutsTheGestureDoesNotRestart() {
        tap(); lift(ok = false); assertEquals(IDLE, info.eventTypes)
        idle(100); tap(); assertEquals(1, gestures.size); assertEquals(IDLE, info.eventTypes)
        idle(1_000); tap(); assertEquals(2, gestures.size)
    }

    @Test fun givesUpAfterManyMoves() {
        tap()
        repeat(60) { if (info.eventTypes == SCROLLS) { scrolled(80_000); lift(); idle(301) } }
        assertEquals(IDLE, info.eventTypes); assertTrue("${gestures.size}", gestures.size in 10..30)
    }

    @Test fun neverAtHomeLockOrRecents() {
        val launcher = ComponentName("my.launcher", "my.launcher.Main")
        shadowOf(app.packageManager).run { addActivityIfNotPresent(launcher); addIntentFilterForActivity(launcher, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT) }) }
        window("my.launcher"); tap(); assertEquals("홈", 0, gestures.size)
        window("news"); window("my.launcher", "com.android.quickstep.RecentsActivity"); tap(); assertEquals("최근 앱", 0, gestures.size)
        window("chat", "android.widget.FrameLayout"); tap(); assertEquals("최근 앱 위로 다른 앱의 떠 있는 창", 0, gestures.size)
        window("news", "android.app.AlertDialog"); tap(); assertEquals("대화 상자가 떠 있던 앱으로 돌아왔다", 1, gestures.size); lift(); idle(1_000)
        window("news"); window("com.android.systemui", "com.android.systemui.volume.VolumeDialog")
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true); tap(); assertEquals("잠금 화면", 1, gestures.size)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false); tap(); assertEquals("소리 막대는 가린 것이 아니다", 2, gestures.size)
        Quick.run(service, Tap.PHONE); Quick.run(service, Tap.NONE); idle(501); assertEquals(2, gestures.size)
    }

    /** 창 이벤트가 어떤 순서로 오든, 빠지든, 알림창을 먼저 닫고 나서 손짓이 나간다 */
    @Test fun closesTheShadeFirst() {
        fun closed() = shadowOf(scroll).globalActionsPerformed.count { it == AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE }
        for ((i, before) in listOf<() -> Unit>({ shade(); idle(60_000) }, { shade(); window("chat", "android.widget.FrameLayout") }, {}).withIndex()) {
            before(); Quick.run(service, Tap.TO_START); idle(400)
            assertEquals("$i", i + 1, closed()); assertEquals("닫히길 기다린다 $i", i, gestures.size)
            // 닫히면서 오는 이벤트: 구역이 닫혔다, 앞 앱이 다시 앞에 나왔다
            window("com.android.systemui", "android.widget.FrameLayout", AccessibilityEvent.CONTENT_CHANGE_TYPE_PANE_DISAPPEARED); window("news")
            idle(100); assertEquals("$i", i + 1, gestures.size)
            window("news"); assertEquals("늦게 와도 멈추지 않는다 $i", SCROLLS, info.eventTypes)
            lift(); idle(1_000); assertEquals("$i", IDLE, info.eventTypes)
        }
    }

    /** 숨기기를 꺼서 링이 보여도 */
    @Test fun neverInBankGameOrCall() {
        Prefs(app).run { hideFinance = false; hideGames = false }
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "a.game"; applicationInfo = ApplicationInfo().apply { packageName = "a.game"; category = ApplicationInfo.CATEGORY_GAME } })
        for (pkg in listOf("viva.republica.toss", "a.game")) { window(pkg); tap(); assertEquals(pkg, 0, gestures.size) }
        assertTrue("알림창도 안 건드린다", shadowOf(scroll).globalActionsPerformed.isEmpty())
        window("news")
        val audio = app.getSystemService(AudioManager::class.java)
        for (mode in listOf(AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION)) { audio.mode = mode; tap(); assertEquals("$mode", 0, gestures.size) }
        audio.mode = AudioManager.MODE_NORMAL; tap(); assertEquals(1, gestures.size)
    }

    /** 하나가 끊겨도 다른 하나는 그대로다 */
    @Test fun servicesStandAlone() {
        scroll.onUnbind(null); assertFalse(ScrollService.on)
        tap(); window("mail"); assertEquals(0, gestures.size); assertTrue(Hub.serviceOn); assertEquals("mail", Hub.state.frontApp)
        ReflectionHelpers.callInstanceMethod<Unit>(scroll, "onServiceConnected"); tap(); assertEquals("다시 켜면 된다", 1, gestures.size)
        service.onUnbind(null); assertFalse(Hub.serviceOn); assertTrue(ScrollService.on); assertEquals("링이 끊기면 멈춘다", IDLE, info.eventTypes)
        scrolled(900); scroll.onInterrupt(); assertEquals(1, gestures.size)
    }

    /** 손짓 능력은 따로 켜는 쪽에만 있고, 그쪽은 평소에 아무 이벤트도 안 받는다 */
    @Test fun onlyTheScrollServiceCanGesture() {
        val all = app.packageManager.queryIntentServices(Intent(AccessibilityService.SERVICE_INTERFACE).setPackage(app.packageName), android.content.pm.PackageManager.GET_META_DATA)
            .map { ReflectionHelpers.callConstructor(AccessibilityServiceInfo::class.java, ClassParameter(android.content.pm.ResolveInfo::class.java, it), ClassParameter(android.content.Context::class.java, app)) }
            .associateBy { it.resolveInfo.serviceInfo.name.substringAfterLast('.') }
        assertEquals(setOf("RingService", "ScrollService"), all.keys)
        for ((name, i) in all) {
            assertEquals(name, name == "ScrollService", i.capabilities and AccessibilityServiceInfo.CAPABILITY_CAN_PERFORM_GESTURES != 0)
            assertEquals("화면 글자는 읽지 않는다", 0, i.capabilities and AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT)
        }
        assertEquals(0, all["ScrollService"]!!.eventTypes)
    }

    private companion object {
        const val IDLE = 0
        const val SCROLLS = AccessibilityEvent.TYPE_VIEW_SCROLLED
    }
}
