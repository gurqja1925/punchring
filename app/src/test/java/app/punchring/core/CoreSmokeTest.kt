package app.punchring.core

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Handler
import android.os.PowerManager
import android.provider.Settings
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Looper
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView
import app.punchring.model.Blip
import app.punchring.model.Hub
import app.punchring.model.Knob
import app.punchring.model.Live
import app.punchring.model.LongPress
import app.punchring.model.Mount
import app.punchring.model.Prefs
import app.punchring.model.SideItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowNotificationListenerService
import org.robolectric.shadows.ShadowWindowManagerImpl
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.TimeUnit

/** 권한도 알림 접근도 없는 폰에서 서비스가 붙고, 죽고, 다시 붙어도 앱이 죽지 않는지 본다. */
@RunWith(RobolectricTestRunner::class)
class CoreSmokeTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val service = Robolectric.buildService(RingService::class.java).create()
    private val blips = ArrayList<Blip>()
    private val listener = object : Hub.Listener { override fun onBlip(blip: Blip) { blips += blip } }

    private fun connect() = ReflectionHelpers.callInstanceMethod<Unit>(service.get(), "onServiceConnected")
    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    private fun battery(percent: Int, plugged: Int) = app.sendStickyBroadcast(
        Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_LEVEL, percent).putExtra(BatteryManager.EXTRA_SCALE, 100)
            .putExtra(BatteryManager.EXTRA_PLUGGED, plugged).putExtra(BatteryManager.EXTRA_VOLTAGE, 4400)
            .putExtra(BatteryManager.EXTRA_STATUS, if (plugged > 0) BatteryManager.BATTERY_STATUS_CHARGING else BatteryManager.BATTERY_STATUS_DISCHARGING),
    )

    private fun screen(on: Boolean, locked: Boolean) {
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(on)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(locked)
        app.sendBroadcast(Intent(if (on) Intent.ACTION_SCREEN_ON else Intent.ACTION_SCREEN_OFF)); idle(20)
    }
    private fun window(pkg: String, cls: String = "$pkg.Main", to: RingService = service.get()) {
        if (cls == "$pkg.Main") shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(pkg, cls))
        @Suppress("DEPRECATION") val e = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        e.packageName = pkg; e.className = cls
        to.onAccessibilityEvent(e); idle(20)
    }
    /** 붙인 순서대로 양옆, 바, 링 */
    private fun views(of: RingService = service.get()): List<View> =
        Shadow.extract<ShadowWindowManagerImpl>(of.getSystemService(WindowManager::class.java)).views
    private fun labels(v: View): List<TextView> =
        if (v is ViewGroup) (0 until v.childCount).flatMap { labels(v.getChildAt(it)) } else listOfNotNull(v as? TextView)
    private fun ringShown(of: RingService = service.get()) = views(of).last().visibility == View.VISIBLE

    private val notices = Robolectric.buildService(NoticeService::class.java).create().get()
    private fun post(pkg: String, visibility: Int = Notification.VISIBILITY_PRIVATE, override: Int = NotificationListenerService.Ranking.VISIBILITY_NO_OVERRIDE) {
        val n = Notification.Builder(app, "c").setSmallIcon(1).setContentTitle("엄마").setContentText("밥 먹자").setVisibility(visibility).build()
        @Suppress("DEPRECATION") val sbn = StatusBarNotification(pkg, pkg, 1, null, 10_001, 0, 0, n, Process.myUserHandle(), 5L)
        val rank = NotificationListenerService.Ranking().also {
            ReflectionHelpers.setField(it, "mKey", sbn.key)
            ReflectionHelpers.setField(it, "mImportance", NotificationManager.IMPORTANCE_HIGH)
            ReflectionHelpers.setField(it, "mMatchesInterruptionFilter", true)
            ReflectionHelpers.setField(it, "mVisibilityOverride", override)
        }
        val map = ReflectionHelpers.callConstructor(
            NotificationListenerService.RankingMap::class.java,
            ReflectionHelpers.ClassParameter(Array<NotificationListenerService.Ranking>::class.java, arrayOf(rank)),
        )
        notices.onNotificationPosted(sbn, map)
    }
    private fun sbn(pkg: String, id: Int, at: Long, edit: Notification.Builder.() -> Unit = {}) = @Suppress("DEPRECATION") StatusBarNotification(
        pkg, pkg, id, null, 10_001, 0, 0, Notification.Builder(app, "c").setSmallIcon(1).setContentTitle("제목$id").apply(edit).build(), Process.myUserHandle(), at,
    )
    private fun ranks(all: List<StatusBarNotification>, override: Int = NotificationListenerService.Ranking.VISIBILITY_NO_OVERRIDE) = ReflectionHelpers.callConstructor(
        NotificationListenerService.RankingMap::class.java,
        ReflectionHelpers.ClassParameter(
            Array<NotificationListenerService.Ranking>::class.java,
            all.map { n -> NotificationListenerService.Ranking().also { ReflectionHelpers.setField(it, "mKey", n.key); ReflectionHelpers.setField(it, "mVisibilityOverride", override) } }.toTypedArray(),
        ),
    )
    /** 바에 뜬 알림의 글. 알림이 없으면 null */
    private fun words() = Hub.live.filterIsInstance<Live.Notice>().firstOrNull()?.run { title + text }

    @Before fun listen() = Hub.add(listener)
    @After fun close() { Hub.remove(listener); service.destroy() }

    @Test fun connectReconnectDestroy() {
        connect(); idle(3_000)
        assertTrue(Hub.serviceOn)
        assertEquals("처음 값으로는 알리지 않는다", emptyList<Blip>(), blips)
        connect(); idle(3_000)
        Hub.actions!!.apply { togglePlay(); next(); previous(); open(Live.Notice("x", "없는.앱", "", null, "", "", 0)) }
        service.get().onUnbind(null)
        assertFalse(Hub.serviceOn)
        assertNull(Hub.actions)
        connect(); idle(100)
        assertTrue(Hub.serviceOn)
    }

    @Test fun batteryLowAndChargeStart() {
        battery(16, 0)
        connect(); idle(3_000)
        assertEquals(16, Hub.state.battery)
        battery(15, 0); idle(10)
        assertEquals(listOf(Live.LowBattery(percent = 15)), Hub.live)
        battery(14, 0); idle(6_100)
        assertEquals(emptyList<Live>(), Hub.live)

        shadowOf(app.getSystemService(BatteryManager::class.java)).setIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW, 2_000_000)
        battery(14, 1)
        app.sendBroadcast(Intent(Intent.ACTION_POWER_CONNECTED)); idle(1_600)
        assertEquals(Blip.ChargeStart(14, 8.8f), blips.single())
        assertEquals(8.8f, (Hub.live.single() as Live.Charging).watts, 0.01f)
        app.sendBroadcast(Intent(Intent.ACTION_POWER_DISCONNECTED)); idle(10)
        assertEquals(emptyList<Live>(), Hub.live)
    }

    @Test fun timerSurvivesServiceDeathAndRings() {
        connect()
        Prefs(app).timerMinutes = 3
        Quick.run(app, LongPress.TIMER)
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        assertEquals(180_000L, (Hub.live.single() as Live.Timer).totalMs)
        assertEquals(1, alarms.scheduledAlarms.size)
        service.get().onUnbind(null)
        assertEquals(emptyList<Live>(), Hub.live)
        connect()
        assertEquals("다시 붙으면 남은 타이머를 잇는다", 1, Hub.live.size)
        TimerReceiver().onReceive(app, Intent())
        assertEquals(emptyList<Live>(), Hub.live)
        assertEquals(1, shadowOf(app.getSystemService(NotificationManager::class.java)).size())
        Quick.run(app, LongPress.TIMER); Quick.run(app, LongPress.TIMER)
        assertEquals("두 번째는 취소", 0, alarms.scheduledAlarms.size)
        Quick.run(app, LongPress.TIMER)
        Hub.actions!!.dismiss(Hub.live.single())
        assertEquals("밀면 바에서만 빠진다", emptyList<Live>(), Hub.live)
        assertEquals("알람은 그대로", 1, alarms.scheduledAlarms.size)
        assertNotNull(TimerCenter.current(app))
        TimerCenter.start(app, 5)
        assertEquals("새로 시작하면 다시 보인다", 300_000L, (Hub.live.single() as Live.Timer).totalMs)
        labels(views()[1]).single { it.text == "타이머 끄기" }.performClick()
        assertEquals("카드의 타이머 끄기", 0, alarms.scheduledAlarms.size)
        assertEquals(emptyList<Live>(), Hub.live)
        assertNull(TimerCenter.current(app))
        Quick.run(app, LongPress.TORCH); Quick.run(app, LongPress.APP); Quick.run(app, LongPress.NONE)
    }

    /** 액티비티가 아닌 창(키보드, 대화 상자)과 시스템 UI 는 앞에 뜬 앱을 바꾸지 않는다. */
    @Test fun frontAppFollowsActivitiesOnly() {
        connect()
        fun front() = ReflectionHelpers.getField<String?>(service.get(), "front")
        window("viva.republica.toss")
        window("com.samsung.android.honeyboard", "android.inputmethodservice.SoftInputWindow")
        window("com.android.systemui")
        assertEquals("viva.republica.toss", front())
    }

    @Test fun payAppOverLockScreenHides() {
        connect(); idle(50)
        window("viva.republica.toss")
        assertFalse(ringShown())
        screen(false, true); screen(true, true)
        assertTrue("잠금 화면 뒤에 있는 은행 앱은 따지지 않는다", ringShown())
        window("com.samsung.android.spay")
        assertFalse("잠금 화면 위에 뜬 결제 앱", ringShown())
        screen(false, true); screen(true, true)
        window("com.samsung.android.spay")
        assertFalse("같은 앱이 다시 떠도", ringShown())
        screen(true, false); window("com.kakao.talk")
        assertTrue(ringShown())
    }

    /** 가로에서 숨기기는 접은 화면·보통 폰에서만. 폴드8 안쪽은 바로 들어도 가로가 더 길다 */
    @Test fun landscapeHidesOnCoverOnly() {
        for ((q, shown) in listOf("w475dp-h751dp-port" to true, "w751dp-h475dp-land" to false, "w970dp-h728dp-land" to true, "w728dp-h970dp-port" to true)) {
            RuntimeEnvironment.setQualifiers("$q-420dpi")
            connect(); idle(50)
            assertEquals(q, shown, ringShown())
            service.get().onUnbind(null)
        }
    }

    @Test fun reattachedServiceRemembersFrontApp() {
        connect(); window("viva.republica.toss")
        service.get().onUnbind(null)
        fun again(check: (RingService) -> Unit) {
            val next = Robolectric.buildService(RingService::class.java).create()
            ReflectionHelpers.callInstanceMethod<Unit>(next.get(), "onServiceConnected"); idle(50)
            check(next.get())
            next.destroy()
        }
        again { assertFalse("은행 앱이 아직 앞에 있다", ringShown(it)); window("com.kakao.talk", to = it); assertTrue(ringShown(it)); window("viva.republica.toss", to = it) }
        Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, 7)
        again { assertTrue("폰을 껐다 켰으면 잊는다", ringShown(it)) }
    }

    @Test fun timerFromBeforeRebootIsDropped() {
        TimerCenter.start(app, 3)
        assertNotNull(TimerCenter.current(app))
        Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, 7)
        assertNull(TimerCenter.current(app))
        connect()
        assertEquals(emptyList<Live>(), Hub.live)
    }

    @Test fun pollsOnlyWhileVisibleAndNeeded() {
        connect(); idle(3_000)
        val monitor = ReflectionHelpers.getField<Any>(service.get(), "monitor")
        fun running() = ReflectionHelpers.getField<Boolean>(monitor, "running")
        fun polling() = ReflectionHelpers.getField<Handler>(monitor, "handler").hasCallbacks(ReflectionHelpers.getField(monitor, "tick"))
        assertTrue(running()); assertFalse("잴 것이 없다", polling())
        Prefs(app).leftItems = listOf(SideItem.DATA_SPEED); idle(10)
        assertTrue("속도를 고르면 잰다", polling())
        window("viva.republica.toss")
        assertFalse(running()); assertFalse("숨은 동안", polling())
        window("com.kakao.talk")
        assertTrue(running()); assertTrue(polling())
        screen(false, true)
        assertFalse(running()); assertFalse(polling())
        screen(true, false)
        Prefs(app).leftItems = listOf(SideItem.EMPTY); idle(2_100)
        assertFalse(polling())
        battery(50, 1); idle(10)
        assertTrue("충전 중", polling())
        battery(50, 0); idle(2_100)
        assertFalse(polling())
    }

    @Test fun lockingWithScreenOnFoldsTheCard() {
        connect(); idle(50); post("talk")
        views()[1].performClick(); idle(400)
        assertTrue(labels(views()[1]).any { "밥" in it.text })
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        window("com.android.systemui", "android.widget.FrameLayout"); idle(400)
        assertFalse("읽던 카드도 접는다", views()[1].visibility == View.VISIBLE)
    }

    @Test fun lockScreenNeverShowsNoticeText() {
        connect(); idle(50)
        post("talk")
        assertEquals("엄마밥 먹자", words())
        views()[1].performClick(); idle(400)             // 펼쳐 읽는 중
        screen(false, false)
        assertNull("화면이 꺼지면 치운다", words())
        post("talk")
        assertEquals("꺼졌지만 아직 안 잠긴 사이에 온 알림", "", words())
        screen(true, true)
        assertEquals("", words())
        assertEquals("바에 그려 둔 글도 없다", emptyList<String>(), labels(views()[1]).map { "${it.text}" }.filter { "밥" in it || "엄마" in it })

        val secret = Notification.VISIBILITY_SECRET; val hidden = Notification.VISIBILITY_PRIVATE; val public = Notification.VISIBILITY_PUBLIC
        idle(5_100); post("a", public)
        assertEquals("앱이 공개로 정한 알림", "엄마밥 먹자", words())
        idle(5_100); post("b", public, override = hidden)
        assertEquals("사용자가 내용만 숨김", "", words())
        idle(5_100); post("c", public, override = secret)
        assertNull("사용자가 잠금 화면에서 숨김", words())
        post("d", secret)
        assertNull(words())
        screen(true, false); post("c", public, override = secret)
        assertEquals("잠금을 풀면 잠금 화면 설정은 상관없다", "엄마밥 먹자", words())
    }

    @Test fun noticesAndMusic() {
        val session = MediaSession(app, "t").apply {
            setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "노래").build())
            setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
        }
        val music = MediaController(app, session.sessionToken)
        shadowOf(music).setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "노래").build())
        shadowOf(music).setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
        shadowOf(music).setPackageName("com.spotify.music")
        shadowOf(app.getSystemService(MediaSessionManager::class.java)).addController(music)

        notices.onListenerConnected()
        connect()
        assertEquals("노래", (Hub.live.single() as Live.Music).title)

        Prefs(app).mutedApps = setOf("muted.app")
        post("muted.app"); post(app.packageName)
        assertEquals(1, Hub.live.size)
        post("talk")
        assertEquals("밥 먹자", (Hub.live.first() as Live.Notice).text)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        post("talk")
        assertEquals("잠기면 내용을 비운다", "", (Hub.live.first() as Live.Notice).run { title + text })
        idle(5_100)
        assertEquals(listOf(LiveQueue.MUSIC), Hub.live.map { it.id })
        post("talk")
        notices.onDestroy()
        assertEquals("알림 접근이 꺼지면 알림도 음악도 빠진다", emptyList<Live>(), Hub.live)
        post("talk"); Hub.actions!!.togglePlay()
    }

    @Test fun noticeFilter() {
        fun n(edit: Notification.Builder.() -> Unit = {}) = Notification.Builder(app, "c").setSmallIcon(1).apply(edit).build()
        val normal = NotificationManager.IMPORTANCE_DEFAULT
        fun ok(n: Notification, again: Boolean = false, importance: Int = normal, dnd: Boolean = true) = NoticeService.wanted(n, again, importance, dnd)
        assertTrue(ok(n()))
        assertTrue("같은 대화의 새 글", ok(n(), again = true))
        assertFalse(ok(n { setOnlyAlertOnce(true) }, again = true))
        assertFalse(ok(n(), importance = NotificationManager.IMPORTANCE_LOW))
        assertFalse(ok(n(), dnd = false))
        assertFalse(ok(n { setOngoing(true) }))
        assertFalse(ok(n { setGroup("g"); setGroupSummary(true) }))
        assertFalse(ok(n { setProgress(100, 5, false) }))
        val token = MediaSession(app, "t").sessionToken
        assertFalse(ok(n { setStyle(Notification.MediaStyle().setMediaSession(token)) }))
        assertNotNull(token)

        assertTrue(NoticeService.isPrivate(Notification.VISIBILITY_SECRET, locked = false))
        assertTrue(NoticeService.isPrivate(Notification.VISIBILITY_PRIVATE, locked = true))
        assertFalse(NoticeService.isPrivate(Notification.VISIBILITY_PRIVATE, locked = false))
        assertFalse(NoticeService.isPrivate(Notification.VISIBILITY_PUBLIC, locked = true))
    }

    // ── 0.2 ──

    private fun setHome(pkg: String) {
        val launcher = ComponentName(pkg, "$pkg.Main")
        shadowOf(app.packageManager).apply {
            addActivityIfNotPresent(launcher)
            addIntentFilterForActivity(launcher, android.content.IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT) })
        }
    }

    @Test fun homeAndFrontApp() {
        setHome("my.launcher")
        connect(); idle(50)
        window("com.kakao.talk")
        assertEquals("com.kakao.talk", Hub.state.frontApp); assertFalse(Hub.state.home)
        window("my.launcher"); window("com.nhn.search"); idle(2_000)
        assertFalse("쓸어 넘기며 스친 홈", Hub.state.home)
        window("my.launcher"); assertFalse(Hub.state.home); idle(500)
        assertTrue(Hub.state.home); assertEquals("my.launcher", Hub.state.frontApp)
        window("my.launcher", "com.android.launcher3.folder.Folder"); assertTrue("폴더", Hub.state.home)
        window("com.kakao.talk"); assertFalse(Hub.state.home)
        val recents = "com.android.quickstep.RecentsActivity"
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName("my.launcher", recents))
        window("my.launcher", recents); idle(2_000)
        assertFalse("최근 앱 화면", Hub.state.home); assertEquals("com.kakao.talk", Hub.state.frontApp)
        screen(false, true); screen(true, true)
        assertEquals("잠기면 뒤에 있는 앱은 앞 앱이 아니다", "", Hub.state.frontApp)
        screen(true, false); window("my.launcher"); idle(600)
        service.get().onUnbind(null); Hub.update { it.copy(home = false) }
        connect()
        assertTrue("다시 붙으면 바로", Hub.state.home)
        service.get().onAccessibilityEvent(@Suppress("DEPRECATION") AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply { packageName = ""; className = "" })
    }

    @Test fun upsideDownHidesOnMainOnly() {
        for ((q, shown) in listOf("w970dp-h728dp-land" to false, "w475dp-h751dp-port" to true)) {
            RuntimeEnvironment.setQualifiers("$q-420dpi")
            val display = shadowOf(app.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0))
            display.setRotation(android.view.Surface.ROTATION_180)
            connect(); idle(50)
            assertTrue("처음에는 안 숨긴다", ringShown())
            Prefs(app).hideUpsideDown = true; idle(20)
            assertEquals(q, shown, ringShown())
            display.setRotation(android.view.Surface.ROTATION_0); Prefs(app).timerMinutes += 1; idle(20)
            assertTrue(ringShown())
            Prefs(app).hideUpsideDown = false; service.get().onUnbind(null)
        }
    }

    @Test fun speedPollsForHomeSide() {
        setHome("my.launcher"); connect(); idle(3_000)
        val monitor = ReflectionHelpers.getField<Any>(service.get(), "monitor")
        fun polling() = ReflectionHelpers.getField<Handler>(monitor, "handler").hasCallbacks(ReflectionHelpers.getField(monitor, "tick"))
        Prefs(app).splitHome = true; Prefs(app, true).rightItems = listOf(SideItem.DATA_SPEED); idle(2_100)
        assertFalse("앱에서는 안 고름", polling())
        window("my.launcher"); idle(600); assertTrue("홈에서만", polling())
        window("com.kakao.talk"); idle(2_100); assertFalse(polling())
    }

    /** 상단바 끝에 놓으면 그쪽 자리는 안 그리므로 재지도 않는다 */
    @Test fun speedDoesNotPollForAnUndrawnSide() {
        connect(); idle(3_000)
        val monitor = ReflectionHelpers.getField<Any>(service.get(), "monitor")
        for ((mount, drawn) in listOf(Mount.CAMERA to setOf("left", "right", "below"), Mount.BAR_START to setOf("right", "below"), Mount.BAR_END to setOf("left", "below"))) for (at in listOf("left", "right", "below")) {
            Prefs(app).run { this.mount = mount; for (k in listOf("left", "right", "below")) sp.edit().putString(k, if (k == at) "DATA_SPEED" else "EMPTY").apply() }; idle(2_100)
            assertEquals("$mount $at", at in drawn, ReflectionHelpers.getField<Handler>(monitor, "handler").hasCallbacks(ReflectionHelpers.getField(monitor, "tick")))
        }
    }

    /** 펼친 화면을 세로로 들 때만 고른 속도도 잰다 */
    @Test fun speedPollsForTallSide() {
        for ((q, tall) in listOf("w970dp-h728dp-land" to false, "w728dp-h970dp-port" to true)) {
            RuntimeEnvironment.setQualifiers("$q-420dpi")
            Prefs(app).splitTall = true; Prefs(app, tall = true).belowItems = listOf(SideItem.DATA_SPEED)
            connect(); idle(3_000)
            val monitor = ReflectionHelpers.getField<Any>(service.get(), "monitor")
            assertEquals(q, tall, ReflectionHelpers.getField<Handler>(monitor, "handler").hasCallbacks(ReflectionHelpers.getField(monitor, "tick")))
            service.get().onUnbind(null)
        }
    }

    /** 켰을 때만, 바뀐 뒤 한 번, 그 뒤로 드물게. 금융 앱·숨은 동안·꺼진 화면은 찍지 않는다 */
    @Test fun backdropShootsRarely() {
        connect(); idle(100)
        val backdrop = ReflectionHelpers.getField<Any>(service.get(), "backdrop")
        fun waiting() = ReflectionHelpers.getField<Handler>(backdrop, "handler").hasCallbacks(ReflectionHelpers.getField(backdrop, "shoot"))
        window("com.kakao.talk"); assertFalse(waiting())
        Prefs(app).matchBackdrop = true; idle(20); assertTrue(waiting())
        shadowOf(service.get()).setTakeScreenshotErrorCode(android.accessibilityservice.AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR)
        Hub.update { it.copy(backdrop = 5) }
        idle(800); Thread.sleep(200); idle(20)
        assertEquals("실패하면 고른 색으로", 0, Hub.state.backdrop); assertTrue("드물게 다시", waiting())
        Prefs(app).hideFinance = false; window("viva.republica.toss"); assertTrue(ringShown()); assertFalse("금융 앱", waiting())
        window("com.kakao.talk"); assertTrue(waiting())
        screen(false, false); assertFalse(waiting())
        screen(true, false); assertTrue(waiting())
        Hub.update { it.copy(backdrop = 5) }; Prefs(app).matchBackdrop = false; idle(20)
        assertFalse(waiting()); assertEquals(0, Hub.state.backdrop)
    }

    @Test fun stackedNotices() {
        connect(); idle(50)
        val ongoing = sbn("down", 1, 10) { setOngoing(true) }; val old = sbn("talk", 2, 20); val new = sbn("mail", 3, 30); val mine = sbn(app.packageName, 4, 40)
        val secret = sbn("bank", 5, 5) { setVisibility(Notification.VISIBILITY_SECRET) }
        val all = listOf(ongoing, old, new, mine, secret)
        val shadow = shadowOf(notices)
        all.forEach { shadow.addActiveNotification(it) }
        notices.onListenerConnected()
        assertEquals(3, Hub.state.noticeCount)
        ReflectionHelpers.setField(shadow, "emptyRankingMap", ranks(all))
        assertEquals(listOf("제목3", "제목2", ""), Hub.actions!!.notices().map { it.title })
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        assertEquals("잠기면 내용은 비우고, 숨긴 것은 뺀다", listOf("mail", "talk"), Hub.actions!!.notices().map { it.pkg })
        assertEquals("", Hub.actions!!.notices().joinToString("") { it.title + it.text })
        notices.onNotificationRemoved(old); assertEquals(2, Hub.state.noticeCount)
        notices.onDestroy(); assertEquals(0, Hub.state.noticeCount); assertEquals(emptyList<Live>(), Hub.actions!!.notices())
    }

    /** 밀어 치울 때만, 켰을 때만, 지울 수 있는 것만 알림창에서도 지운다 */
    @Test fun swipingTheCardClearsTheRealNotice() {
        connect(); idle(50)
        val cleared = ArrayList<String>()
        fun put(vararg all: StatusBarNotification) {
            notices.activeNotifications.toList().forEach { notices.cancelNotification(it.key) }
            all.forEach { shadowOf(notices).addActiveNotification(it) }
            cleared.clear(); cleared += all.map { it.key }
        }
        fun gone() = cleared - notices.activeNotifications.map { it.key }.toSet()
        fun card(n: StatusBarNotification) = Live.Notice(n.key, n.packageName, "", null, "", "", 0)
        notices.onListenerConnected()
        val a = sbn("talk", 1, 10); val b = sbn("mail", 2, 20)
        put(a, b); Hub.actions!!.dismiss(card(a))
        assertEquals("처음에는 안 지운다", emptyList<String>(), gone())
        Prefs(app).swipeClears = true; idle(20)
        Hub.actions!!.dismiss(card(a)); assertEquals(listOf(a.key), gone())
        put(a, b); Hub.actions!!.open(card(a)); assertEquals("눌러 열기는 그대로", emptyList<String>(), gone())
        val ongoing = sbn("down", 3, 30) { setOngoing(true) }
        put(ongoing); Hub.actions!!.dismiss(card(ongoing)); assertEquals(emptyList<String>(), gone())
        val head = sbn("talk", 4, 40) { setGroup("g"); setGroupSummary(true) }; val one = sbn("talk", 5, 50) { setGroup("g") }; val two = sbn("talk", 6, 60) { setGroup("g") }
        put(head, one, two, b); Hub.actions!!.dismiss(card(one)); assertEquals("묶음에 다른 글이 남았다", listOf(one.key), gone())
        Hub.actions!!.dismiss(card(two)); assertEquals("마지막이면 묶음 제목도", listOf(head.key, one.key, two.key), gone())
    }

    @Implements(NotificationListenerService::class) class RevokedListener : ShadowNotificationListenerService() {
        @Implementation override fun cancelNotification(key: String) = throw SecurityException("알림 접근이 거둬졌다")
    }

    /** 알림을 지우려는 순간 알림 접근이 거둬져도 죽지 않는다 */
    @Test @Config(shadows = [RevokedListener::class]) fun clearingAfterAccessIsRevoked() {
        val open = PendingIntent.getActivity(app, 0, Intent("x"), PendingIntent.FLAG_IMMUTABLE)
        val head = sbn("talk", 1, 10) { setGroup("g"); setGroupSummary(true) }; val one = sbn("talk", 2, 20) { setGroup("g"); setAutoCancel(true); setContentIntent(open) }
        for (n in listOf(head, one)) shadowOf(notices).addActiveNotification(n)
        assertTrue(notices.openNotice(one.key))
        notices.clear(one.key)
    }

    @Test fun gamesAndVideosHide() {
        fun install(pkg: String, kind: Int) = shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ApplicationInfo().apply { packageName = pkg; category = kind } })
        install("a.game", ApplicationInfo.CATEGORY_GAME); install("a.tv", ApplicationInfo.CATEGORY_VIDEO)
        connect(); idle(50)
        window("a.game"); assertTrue("처음에는 안 숨긴다", ringShown())
        Prefs(app).hideGames = true; idle(20); assertFalse(ringShown())
        window("a.tv"); assertTrue(ringShown())
        Prefs(app).hideVideos = true; idle(20); assertFalse(ringShown())
        window("com.kakao.talk"); assertTrue(ringShown())
    }

    /** 앱 이름과 그림은 한 번만 읽되, 앱을 업데이트하거나 언어가 바뀌면 새로 읽는다 */
    @Test fun appNameAndIconAreKeptUntilTheyChange() {
        fun install(name: String, at: String) = shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = "talk"
            applicationInfo = ApplicationInfo().apply { packageName = "talk"; nonLocalizedLabel = name; sourceDir = at }
        })
        fun shown() = Hub.live.filterIsInstance<Live.Notice>().first()
        connect()
        install("톡", "/data/app/1/base.apk"); post("talk"); assertEquals("톡", shown().appName)
        install("안 읽음", "/data/app/1/base.apk"); post("talk"); assertEquals("톡", shown().appName)
        install("새 톡", "/data/app/2/base.apk"); post("talk"); assertEquals("새 톡", shown().appName)
        install("Talk", "/data/app/2/base.apk"); notices.onConfigurationChanged(app.resources.configuration); post("talk"); assertEquals("Talk", shown().appName)
    }

    @Test fun screenRecording() {
        val samsung = "com.samsung.android.app.smartcapture"
        val on = sbn(samsung, 1, System.currentTimeMillis() - 5_000) { setOngoing(true) }; val saved = sbn(samsung, 1, 0)
        shadowOf(notices).addActiveNotification(on); notices.onListenerConnected()
        connect(); idle(20)
        assertEquals("처음에는 꺼져 있다", emptyList<Live>(), Hub.live)
        Prefs(app).barRecording = true; idle(20)
        val r = Hub.live.single() as Live.Recording
        assertEquals(5_000f, (android.os.SystemClock.elapsedRealtime() - r.startedAt).toFloat(), 1_000f)
        notices.onNotificationPosted(on, ranks(listOf(on))); assertEquals("갱신돼도 시작한 때는 그대로", listOf(r), Hub.live)
        notices.onNotificationPosted(saved, ranks(listOf(saved))); assertEquals("저장했다는 알림으로 바뀜", emptyList<Live>(), Hub.live)
        notices.onNotificationPosted(on, ranks(listOf(on))); assertEquals(1, Hub.live.size)
        notices.onNotificationRemoved(on); assertEquals(emptyList<Live>(), Hub.live)
        fun rec(pkg: String, channel: String, ongoing: Boolean = true) = NoticeService.isRecording(pkg, Notification.Builder(app, channel).setOngoing(ongoing).build())
        assertTrue(rec("com.android.systemui", "screen_record")); assertFalse(rec("com.android.systemui", "BAT")); assertFalse(rec("videoeditor.screenrecorder", "x"))
    }

    @Test fun shuffleAndRepeat() {
        fun button(id: String, name: String = id) = PlaybackState.CustomAction.Builder(id, name, 1).build()
        fun knob(id: String, name: String = id) = NoticeService.knob(button(id, name))
        assertEquals(Knob.NONE, NoticeService.knob(null))
        assertEquals(Knob.OFF, knob("TURN_SHUFFLE_ON")); assertEquals(Knob.ON, knob("TURN_SHUFFLE_OFF"))
        assertEquals(Knob.OFF, knob("x.shuffle", "셔플 켜기")); assertEquals(Knob.ON, knob("x.repeat", "Disable repeat"))
        assertEquals(Knob.OFF, knob("TURN_REPEAT_ALL_ON")); assertEquals("전체 반복 중일 수 있다", Knob.UNKNOWN, knob("TURN_REPEAT_ONE_ON")); assertEquals(Knob.ON, knob("TURN_REPEAT_ONE_OFF"))
        assertEquals("이름만 봐서는 모른다", Knob.UNKNOWN, knob("shuffle"))

        val session = MediaSession(app, "t")
        val pressed = ArrayList<String>()
        session.setCallback(object : MediaSession.Callback() { override fun onCustomAction(action: String, extras: android.os.Bundle?) { pressed += action } })
        val music = MediaController(app, session.sessionToken)
        shadowOf(music).setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "노래").build())
        shadowOf(music).setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).addCustomAction(button("like")).addCustomAction(button("TURN_SHUFFLE_ON")).build())
        shadowOf(music).setPackageName("com.spotify.music")
        shadowOf(app.getSystemService(MediaSessionManager::class.java)).addController(music)
        notices.onListenerConnected(); connect()
        assertEquals(Knob.OFF to Knob.NONE, (Hub.live.single() as Live.Music).run { shuffle to repeat })
        Hub.actions!!.apply { toggleShuffle(); cycleRepeat() }
    }

    @Test fun timerButtonsOnBar() {
        connect(); idle(20)
        val a = Hub.actions!!
        a.toggleTimer(); a.extendTimer(); a.silenceTimer(); assertEquals(emptyList<Live>(), Hub.live)
        TimerCenter.start(app, 3)
        a.toggleTimer(); idle(600_000)
        assertEquals("멈춘 것은 바에 그대로", 180f, (Hub.live.single() as Live.Timer).pausedLeft!! / 1000f, 0.1f)
        a.extendTimer(); a.toggleTimer()
        assertEquals(240f, (Hub.live.single() as Live.Timer).left(android.os.SystemClock.elapsedRealtime()) / 1000f, 0.1f)
        Prefs(app).bar = false; idle(20)
        assertEquals(emptyList<Live>(), Hub.live); assertNotNull("바를 꺼도 상태에는 있다", Hub.state.timer)
        Prefs(app).bar = true; Prefs(app).timerSound = true; idle(20)
        TimerReceiver().onReceive(app, Intent())
        assertTrue((Hub.live.single() as Live.Timer).ringing)
        a.dismiss(Hub.live.single())
        assertEquals("울리는 것을 치우면 멎는다", emptyList<Live>(), Hub.live); assertNull(Hub.state.timer)
    }
}
