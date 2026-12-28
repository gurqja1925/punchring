package app.punchring.core

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import app.punchring.model.Hub
import app.punchring.model.Live
import app.punchring.model.Live.Ongoing.Kind
import app.punchring.model.LiveButton
import app.punchring.model.Prefs
import app.punchring.ui.BarView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowNotificationListenerService
import org.robolectric.shadows.ShadowWindowManagerImpl
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.time.Duration
import java.util.concurrent.TimeUnit

/** 전화·길 안내·배달·내려받기. 알림을 올리고 바뀌고 지우는 것부터 바에 나오는 값까지 */
@RunWith(RobolectricTestRunner::class)
class OngoingTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val ring = Robolectric.buildService(RingService::class.java).create()
    private val notices = Robolectric.buildService(NoticeService::class.java).create().get()
    private val up = LinkedHashMap<String, Pair<StatusBarNotification, Ranking>>()
    private var drawn = 0
    private val listener = object : Hub.Listener { override fun onLive(items: List<Live>) { drawn++ } }

    private fun idle(ms: Long = 20) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    private fun connect() { ReflectionHelpers.callInstanceMethod<Unit>(ring.get(), "onServiceConnected"); idle(50) }
    private fun start() { notices.onListenerConnected(); connect(); Hub.add(listener); drawn = 0 }
    @After fun close() { Hub.remove(listener); ring.destroy() }

    private fun ranks() = ReflectionHelpers.callConstructor(RankingMap::class.java, ClassParameter(Array<Ranking>::class.java, up.values.map { it.second }.toTypedArray()))
    private fun sync() {
        notices.activeNotifications.toList().forEach { notices.cancelNotification(it.key) }
        up.values.forEach { shadowOf(notices).addActiveNotification(it.first) }
        ReflectionHelpers.setField(shadowOf(notices), "emptyRankingMap", ranks())
    }
    private fun post(
        pkg: String, id: Int = 1, importance: Int = NotificationManager.IMPORTANCE_LOW, dnd: Boolean = true, override: Int = Ranking.VISIBILITY_NO_OVERRIDE,
        extras: Map<String, Any?> = emptyMap(), flags: Int = 0, edit: Notification.Builder.() -> Unit = {},
    ): String {
        val n = Notification.Builder(app, "c").setSmallIcon(1).apply(edit).build()
        n.flags = n.flags or flags
        extras.forEach { (k, v) -> put(n.extras, k, v) }
        @Suppress("DEPRECATION") val sbn = StatusBarNotification(pkg, pkg, id, null, 10_001, 0, 0, n, Process.myUserHandle(), id.toLong())
        up[sbn.key] = sbn to Ranking().also {
            ReflectionHelpers.setField(it, "mKey", sbn.key); ReflectionHelpers.setField(it, "mImportance", importance)
            ReflectionHelpers.setField(it, "mMatchesInterruptionFilter", dnd); ReflectionHelpers.setField(it, "mVisibilityOverride", override)
        }
        sync()
        notices.onNotificationPosted(sbn, ranks())
        return sbn.key
    }
    private fun put(b: Bundle, k: String, v: Any?) = when (v) {
        is Int -> b.putInt(k, v); is Float -> b.putFloat(k, v); is Boolean -> b.putBoolean(k, v); is CharSequence -> b.putCharSequence(k, v)
        is android.os.Parcelable -> b.putParcelable(k, v); is java.io.Serializable -> b.putSerializable(k, v); else -> b.putString(k, null)
    }
    private fun gone(key: String) { val old = up.remove(key)!!.first; sync(); notices.onNotificationRemoved(old) }
    private fun screen(on: Boolean, locked: Boolean) {
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(on)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(locked)
        app.sendBroadcast(Intent(if (!on) Intent.ACTION_SCREEN_OFF else if (locked) Intent.ACTION_SCREEN_ON else Intent.ACTION_USER_PRESENT)); idle()
    }
    private fun install(pkg: String, system: Boolean) = shadowOf(app.packageManager).installPackage(PackageInfo().apply {
        packageName = pkg; applicationInfo = ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = pkg; if (system) flags = ApplicationInfo.FLAG_SYSTEM }
    })

    private fun go(name: String) = PendingIntent.getActivity(app, name.hashCode(), Intent(name), PendingIntent.FLAG_IMMUTABLE)
    private fun action(name: String) = Notification.Action.Builder(null as Icon?, name, go(name)).build()
    /** 방금 보낸 것의 이름. 없으면 null */
    private fun sent() = shadowOf(app).nextStartedActivity?.action
    private fun call() = Hub.live.single() as Live.Call
    private fun job() = Hub.live.single() as Live.Ongoing
    private fun kinds(c: Live.Call) = c.buttons.map { it.kind }

    private val mom = Person.Builder().setName("엄마").setIcon(Icon.createWithBitmap(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))).build()
    private fun ringing(pkg: String = "dialer", who: Person = mom, dnd: Boolean = true) =
        post(pkg, importance = NotificationManager.IMPORTANCE_HIGH, dnd = dnd) { setStyle(Notification.CallStyle.forIncomingCall(who, go("거절"), go("받기"))); setFullScreenIntent(go("화면"), true) }
    private fun talking(pkg: String = "dialer") = post(pkg) {
        setStyle(Notification.CallStyle.forOngoingCall(mom, go("끊기"))); setOngoing(true); setUsesChronometer(true); setWhen(System.currentTimeMillis() - 60_000)
    }

    // ── 전화 ──

    @Test fun callStyle() {
        start(); idle(120_000)                       // 켠 지 1분이 넘은 폰
        val key = ringing()
        call().run {
            assertEquals(listOf(true, false, 0L), listOf(incoming, video, startedAt)); assertEquals("엄마", name); assertNotNull(photo)
            assertEquals("새 알림으로 겹쳐 뜨지 않는다", listOf(LiveButton.Kind.ANSWER, LiveButton.Kind.DECLINE), kinds(this))
        }
        Hub.actions!!.press(call(), 0); assertEquals("받기", sent())
        Hub.actions!!.press(call(), 1); assertEquals("거절", sent())
        Hub.actions!!.press(call(), 2); assertNull("없는 단추", sent())
        Hub.actions!!.open(call()); assertEquals("전화 화면", "화면", sent()); assertEquals("열어도 바에 남는다", 1, Hub.live.size)

        val before = call()
        assertEquals(key, talking())
        assertFalse(call().incoming); assertEquals(listOf(LiveButton.Kind.HANG_UP), kinds(call()))
        assertEquals(60_000f, (SystemClock.elapsedRealtime() - call().startedAt).toFloat(), 1_500f)
        Hub.actions!!.press(before, 0); Hub.actions!!.press(before, 1); assertNull("그사이 받은 전화를 옛 단추로 끊지 않는다", sent())
        Hub.actions!!.press(call(), 0); assertEquals("끊기", sent())

        drawn = 0; talking(); assertEquals("갱신돼도 다시 안 그린다", 0, drawn)
        gone(key); assertEquals(emptyList<Live>(), Hub.live)
        Hub.actions!!.press(before, 0); assertNull("끝난 전화", sent())
    }

    @Test fun answeringAnotherCallerIsRefused() {
        start(); ringing(); val before = call()
        ringing(who = Person.Builder().setName("모르는 번호").build())
        Hub.actions!!.press(before, 0); assertNull(sent())
        Hub.actions!!.press(call(), 0); assertEquals("받기", sent())
    }

    @Test fun reusedBuilderDoesNotKeepAnswer() {
        start()
        post("a", extras = mapOf(Notification.EXTRA_ANSWER_INTENT to go("받기"))) { setStyle(Notification.CallStyle.forOngoingCall(mom, go("끊기"))); setOngoing(true) }
        assertEquals(listOf(LiveButton.Kind.HANG_UP), kinds(call()))
        post("a") { setStyle(Notification.CallStyle.forScreeningCall(mom, go("끊기"), go("받기"))); setOngoing(true) }
        assertEquals("전화 거르기", listOf(LiveButton.Kind.ANSWER, LiveButton.Kind.HANG_UP), kinds(call())); assertTrue(call().incoming)
    }

    @Test fun callWithoutCallStyle() {
        start()
        post("com.kakao.talk", importance = NotificationManager.IMPORTANCE_HIGH) {
            setCategory(Notification.CATEGORY_CALL); setContentTitle("엄마"); setFullScreenIntent(go("화면"), true); addAction(action("거절")); addAction(action("받기"))
            addAction(Notification.Action.Builder(null as Icon?, "글로 답하기", go("답장")).addRemoteInput(RemoteInput.Builder("r").build()).build())
        }
        assertTrue(call().incoming); assertEquals("엄마", call().name)
        assertEquals("답장은 뺀다", listOf(LiveButton(LiveButton.Kind.APP, "거절"), LiveButton(LiveButton.Kind.APP, "받기")), call().buttons)
        Hub.actions!!.press(call(), 1); assertEquals("받기", sent())
        post("com.kakao.talk") { setCategory(Notification.CATEGORY_CALL); setContentTitle("엄마"); setContentIntent(go("화면")) }
        assertEquals("전화가 아니게 바뀌면 빠진다", emptyList<Live>(), Hub.live)
        post("com.kakao.talk", flags = Notification.FLAG_FOREGROUND_SERVICE) { setCategory(Notification.CATEGORY_CALL); setContentTitle("엄마") }
        assertFalse(call().incoming); assertEquals(emptyList<LiveButton>(), call().buttons); assertEquals(0L, call().startedAt)
    }

    @Test fun missedCallIsAnOrdinaryNotice() {
        start()
        post("dialer", importance = NotificationManager.IMPORTANCE_DEFAULT) { setCategory(Notification.CATEGORY_MISSED_CALL); setContentTitle("부재중 전화") }
        assertTrue(Hub.live.single() is Live.Notice)
    }

    @Test fun doNotDisturbAndMutedAppsAndSwitch() {
        start(); Prefs(app).mutedApps = setOf("dialer"); idle()
        ringing(dnd = false); assertEquals("방해 금지로 걸러진 전화", emptyList<Live>(), Hub.live)
        ringing(); assertTrue("알림을 끈 앱이라도 전화는 뜬다", call().incoming)
        Prefs(app).barCall = false; idle(); assertEquals(emptyList<Live>(), Hub.live)
        Prefs(app).barCall = true; idle(); assertEquals(1, Hub.live.size)
        Prefs(app).mutedApps = emptySet(); Prefs(app).barCall = false; idle(); ringing()
        assertTrue("끄면 예전처럼 보통 알림", Hub.live.single() is Live.Notice)
    }

    // ── 길 안내 ──

    /** 폴드8 의 구글 지도 영어판에서 나온 값 */
    private fun maps(more: Map<String, Any?> = emptyMap(), edit: Notification.Builder.() -> Unit = {}) = post(
        "com.google.android.apps.maps",
        extras = mapOf(
            "primaryInfo" to "0 m", "nowbarPrimaryInfo" to "0 m", "chipExpandedText" to "0 m", "secondaryInfo" to "toward Main St", "nowbarSecondaryInfo" to "toward Main St", "style" to 1,
        ).mapKeys { "android.ongoingActivityNoti." + it.key } + more,
    ) { setCategory(Notification.CATEGORY_NAVIGATION); setOngoing(true); setContentTitle("Head toward Main St"); setSubText("Arrive 8:39 p.m."); edit() }

    @Test fun routeFromFold8() {
        install("com.google.android.apps.maps", system = true)
        start(); maps { addAction(action("Exit navigation")) }
        job().run {
            assertEquals(Kind.ROUTE, kind); assertEquals("0 m", brief); assertEquals("Head toward Main St", title); assertEquals("", text); assertEquals("Arrive 8:39 p.m.", arrival)
            assertEquals(-1, percent); assertNull(picture); assertEquals(listOf("Exit navigation"), buttons.map { it.label })
        }
        Hub.actions!!.press(job(), 0); assertEquals("Exit navigation", sent())
        Prefs(app).barRoute = false; idle(); assertEquals(emptyList<Live>(), Hub.live)
    }

    @Test fun sameArrowIsNotRedrawn() {
        fun arrow(color: Int) = Icon.createWithBitmap(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(color) })
        start(); maps { setLargeIcon(arrow(1)) }
        val shown = job().picture; assertNotNull(shown); drawn = 0
        maps { setLargeIcon(arrow(1)) }; assertEquals(0, drawn); assertSame(shown, job().picture)
        maps { setLargeIcon(arrow(-1)) }; assertEquals(1, drawn)
        maps(mapOf("android.ongoingActivityNoti.nowbarIcon" to arrow(1))); assertNotNull(job().picture)
        maps { setLargeIcon(Icon.createWithContentUri(Uri.parse("content://x/1"))) }; assertNull("주소로 온 그림은 안 읽는다", job().picture)
    }

    // ── 갈래 ──

    private fun kind(pkg: String = "p", system: Boolean = false, importance: Int = NotificationManager.IMPORTANCE_LOW, flags: Int = 0, extras: Map<String, Any?> = emptyMap(), edit: Notification.Builder.() -> Unit) =
        OngoingRules.kind(pkg, Notification.Builder(app, "c").apply(edit).build().also { n -> n.flags = n.flags or flags; extras.forEach { (k, v) -> put(n.extras, k, v) } }, system, importance)

    @Test fun kinds() {
        val samsung = mapOf("android.ongoingActivityNoti.style" to 1)
        val steps = mapOf(Notification.EXTRA_TEMPLATE to "android.app.Notification\$ProgressStyle", Notification.EXTRA_PROGRESS to 30, Notification.EXTRA_PROGRESS_MAX to 40)
        val promoted = 0x40000
        fun Notification.Builder.bar(now: Int, max: Int = 100, unknown: Boolean = false) { setOngoing(true); setProgress(max, now, unknown) }

        assertEquals(Kind.ROUTE, kind { setCategory(Notification.CATEGORY_NAVIGATION); setOngoing(true) })
        assertNull("끝난 길 안내", kind { setCategory(Notification.CATEGORY_NAVIGATION) })
        assertEquals("갈래를 안 적은 국내 내비", Kind.ROUTE, kind("com.locnall.KimGiSa") { setOngoing(true) })
        assertNull(kind("com.locnall.KimGiSa") { })
        assertEquals("지도 내려받기", Kind.TASK, kind("com.skt.tmap.ku") { bar(10) })
        assertNull("늘 떠 있는 지도 앱", kind("com.skt.tmap.ku", importance = NotificationManager.IMPORTANCE_MIN) { setOngoing(true) })
        assertNull("위치 공유", kind("com.nhn.android.nmap") { setOngoing(true); setCategory(Notification.CATEGORY_LOCATION_SHARING) })

        assertEquals("배달", Kind.TRACK, kind(extras = samsung) { setOngoing(true) })
        assertEquals(Kind.TRACK, kind(flags = promoted) { setOngoing(true) })
        assertEquals(Kind.TRACK, kind(extras = steps) { })
        assertNull("끝난 배달", kind(extras = steps + (Notification.EXTRA_PROGRESS to 40)) { })
        fun samsungBar(now: Int) = samsung + mapOf("android.ongoingActivityNoti.progress" to now, "android.ongoingActivityNoti.progressMax" to 100)
        assertNull("삼성 막대로 끝난 배달", kind(extras = samsungBar(100)) { }); assertNull("삼성 열쇠말만 든 쿠폰", kind(extras = samsung) { })
        assertEquals("폰에 든 앱의 삼성 막대", Kind.TRACK, kind(system = true, extras = samsungBar(40)) { setOngoing(true) })
        assertNull("세션 없는 음악", kind { bar(5); setCategory(Notification.CATEGORY_TRANSPORT) })
        assertNull("폰의 시계", kind(system = true, extras = samsung) { setOngoing(true) })
        assertNull("폰의 녹음기", kind(system = true, flags = promoted) { bar(0, 0, true) })
        assertEquals("폰에 든 앱도 막대가 있으면", Kind.TRACK, kind(system = true, flags = promoted) { bar(10) })

        assertEquals("내려받기", Kind.TASK, kind { bar(99) })
        assertEquals("플레이 스토어처럼 폰에 든 앱도", Kind.TASK, kind(system = true) { bar(1) })
        assertNull("다 됨", kind { bar(100) }); assertNull("얼마나 됐는지 모름", kind { bar(10, 100, true) }); assertNull("막대 없음", kind { setOngoing(true) })
        assertNull("진행 중이 아님", kind { setProgress(100, 5, false) }); assertNull("중요도 MIN", kind(importance = NotificationManager.IMPORTANCE_MIN) { bar(5) })
        assertNull("묶음 제목", kind { bar(5); setGroup("g"); setGroupSummary(true) })
        assertNull("음악", kind(extras = samsung) { bar(5); setStyle(Notification.MediaStyle().setMediaSession(MediaSession(app, "t").sessionToken)) })
    }

    @Test fun delivery() {
        start()
        post("com.sampleapp", extras = mapOf("primaryInfo" to "12분", "secondaryInfo" to "라이더가 가는 중", "progress" to 29, "progressMax" to 100).mapKeys { "android.ongoingActivityNoti." + it.key }) { setOngoing(true) }
        job().run { assertEquals(Kind.TRACK, kind); assertEquals("12분", brief); assertEquals("제목이 없으면 둘째 줄", "라이더가 가는 중", title); assertEquals(29, percent) }
        post("com.sampleapp", extras = mapOf("android.template" to "android.app.Notification\$ProgressStyle", "android.progress" to 300, "android.progressMax" to 400, "android.shortCriticalText" to "8분")) { setOngoing(true); setContentTitle("배달 중") }
        job().run { assertEquals("8분", brief); assertEquals("배달 중", title); assertEquals(75, percent) }
        Prefs(app).barProgress = false; idle(); assertEquals(emptyList<Live>(), Hub.live)
        Prefs(app).barProgress = true; Prefs(app).mutedApps = setOf("com.sampleapp"); idle(); assertEquals(emptyList<Live>(), Hub.live)
        Prefs(app).mutedApps = emptySet(); idle(); assertEquals(1, Hub.live.size)
    }

    private fun download(now: Int, id: Int = 1, text: String = "a.zip") = post("com.android.chrome", id) { setOngoing(true); setContentTitle(text); setProgress(1_000, now, false) }

    @Test fun downloadRedrawsOnlyWhenSeen() {
        start(); download(291); assertEquals(29, job().percent); drawn = 0
        download(295); download(299); assertEquals("보이는 값이 그대로", 0, drawn)
        download(300); assertEquals(1, drawn)
        download(1_000); assertEquals("다 되면 바로 빠진다", emptyList<Live>(), Hub.live)
        post("com.android.chrome", importance = NotificationManager.IMPORTANCE_DEFAULT) { setContentTitle("다 받음") }
        assertTrue("끝났다는 알림은 보통 알림", Hub.live.single() is Live.Notice)
    }

    @Test fun recorderAndMineAreLeftOut() {
        start()
        for (pkg in listOf("com.samsung.android.app.smartcapture", app.packageName)) post(pkg) { setOngoing(true); setProgress(100, 5, false) }
        post("com.sec.android.app.voicenote", extras = mapOf("android.ongoingActivityNoti.style" to 1)) { setOngoing(true); setContentTitle("녹음 중") }
        assertEquals("시스템 표시가 없는 삼성 앱", emptyList<Live>(), Hub.live)
    }

    // ── 모두 ──

    @Test fun lockHidesAndUnlockRestores() {
        start(); maps { addAction(action("Exit")) }
        val seen = job()
        screen(false, true)
        job().run { assertEquals("이름만", "", brief + title + text + arrival); assertEquals(-1, percent); assertNull(picture); assertEquals(emptyList<LiveButton>(), buttons) }
        maps(); assertEquals("잠긴 동안 갱신돼도", "", job().title)
        maps { addAction(action("Exit")) }; screen(true, true); assertEquals("", job().title)
        screen(true, false); assertEquals("풀면 되살아난다", seen, job())
        maps { setVisibility(Notification.VISIBILITY_SECRET) }; screen(true, true); assertEquals("잠금 화면에서 숨긴 알림", emptyList<Live>(), Hub.live)
        screen(true, false); assertEquals(1, Hub.live.size)
        maps { setVisibility(Notification.VISIBILITY_PUBLIC); addAction(Notification.Action.Builder(null as Icon?, "잠금 풀고", go("x")).setAuthenticationRequired(true).build()) }
        screen(true, true); assertEquals("앱이 공개로 정함", "0 m", job().brief); assertEquals("잠금을 풀어야 하는 단추", emptyList<LiveButton>(), job().buttons)
    }

    /** 화면을 켠 채 잠기거나 풀리는 것. 방송 없이 창만 바뀐다 */
    private fun lockOnly(on: Boolean) {
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(on)
        ring.get().onAccessibilityEvent(android.view.accessibility.AccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply { packageName = "com.android.systemui"; className = "android.widget.FrameLayout" })
    }

    @Test fun lockedWithScreenOn() {
        start(); maps(); assertEquals("0 m", job().brief)
        lockOnly(true); idle(); assertEquals("화면이 꺼지지 않고 잠겨도", "", job().run { brief + title + arrival })
        lockOnly(false); idle(); assertEquals("0 m", job().brief)
    }

    /** 잠금 화면에서 숨기기로 한 거리는 알약이 줄어드는 움직임도 없이 그 자리에서 사라진다. 펼쳐 놓았던 카드도 */
    @Test fun secretIsGoneTheMomentItLocks() {
        ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        fun frames(n: Int) = repeat(n) { idle(16) }
        start(); frames(30)
        val bar = Shadow.extract<ShadowWindowManagerImpl>(ring.get().getSystemService(Context.WINDOW_SERVICE)).views[1] as BarView
        for (open in listOf(false, true)) {
            val key = post("dialer", importance = NotificationManager.IMPORTANCE_HIGH) { setStyle(Notification.CallStyle.forIncomingCall(mom, go("거절"), go("받기"))); setFullScreenIntent(go("화면"), true); setVisibility(Notification.VISIBILITY_SECRET) }
            frames(40); assertTrue(bar.isShown); if (open) { bar.expand(); frames(40); assertTrue(bar.expanded) }
            lockOnly(true); assertFalse("펼침 $open: 줄어드는 알약에 이름이 비친다", bar.isShown || bar.leaving)
            lockOnly(false); frames(40); assertTrue("풀면 되살아난다", bar.isShown); gone(key); frames(40); assertFalse(bar.isShown)
        }
    }

    @Test fun lockedCallHidesOnlyWho() {
        start(); screen(true, true); ringing()
        call().run { assertEquals("", name); assertNull(photo); assertEquals(2, buttons.size) }
        Hub.actions!!.press(call(), 0); assertEquals("가려져 있어도 받을 수 있다", "받기", sent())
        screen(true, false); assertEquals("엄마", call().name)
    }

    @Implements(NotificationListenerService::class) class Cut : ShadowNotificationListenerService() {
        @Implementation override fun getActiveNotifications(keys: Array<String>?, trim: Int): Array<StatusBarNotification> =
            if (cut) throw SecurityException("알림 접근이 거둬졌다") else super.getActiveNotifications(keys, trim)
        companion object { var cut = false }
    }

    @Test @Config(shadows = [Cut::class]) fun unreadableListIsDroppedOnLock() {
        start(); maps(); assertEquals(1, Hub.live.size)
        Cut.cut = true
        try { screen(false, true) } finally { Cut.cut = false }
        assertEquals("다시 못 읽으면 풀렸을 때의 내용을 치운다", emptyList<Live>(), Hub.live)
    }

    @Test fun swipedAwayStaysAwayUntilRemoved() {
        start(); Prefs(app).swipeClears = true; idle()
        val key = download(100); val other = download(100, 2)
        Hub.actions!!.dismiss(Hub.live.first { it.id == key })
        download(500); assertEquals("값이 바뀌어도", listOf(other), Hub.live.map { it.id })
        screen(false, true); screen(true, true); screen(true, false); assertEquals("다시 읽어도", listOf(other), Hub.live.map { it.id })
        assertEquals("알림창의 알림은 그대로", 2, notices.activeNotifications.size)
        ring.get().onUnbind(null); gone(key); connect(); assertEquals("접근성이 꺼진 사이에 알림이 없어져도", listOf(other), Hub.live.map { it.id })
        download(10); assertEquals("새로 뜨면 다시 나온다", listOf(key, other), Hub.live.map { it.id })
    }

    @Test fun comesAndGoesWithServices() {
        notices.onListenerConnected(); maps(); val key = download(100)
        assertEquals(emptyList<Live>(), Hub.live)
        connect(); assertEquals("접근성이 늦게 붙어도 나온다", listOf(Kind.ROUTE, Kind.TASK), Hub.live.map { (it as Live.Ongoing).kind })
        gone(key); assertEquals(1, Hub.live.size)
        notices.onDestroy(); assertEquals("알림 접근이 끊기면 빠진다", emptyList<Live>(), Hub.live)
        Hub.actions!!.press(Live.Ongoing(key, Kind.TASK, "p", "", null, null, "", "", "", "", 1, listOf(LiveButton(LiveButton.Kind.APP, "x"))), 0)
    }

    @Test fun pressFindsTheButtonAgain() {
        start()
        fun taxi(vararg names: String) = post("com.kakao.taxi", extras = mapOf("android.ongoingActivityNoti.style" to 1)) { setOngoing(true); setContentIntent(go("앱")); names.forEach { addAction(action(it)) } }
        taxi("전화", "취소"); val before = job()
        taxi("취소", "전화"); Hub.actions!!.press(before, 0); assertEquals("차례가 바뀌면 이름으로", "전화", sent())
        taxi("공유"); Hub.actions!!.press(before, 1); assertNull("없어진 단추", sent())
        Hub.actions!!.open(job()); assertEquals("앱", sent())
        taxi("a", "b", "c", "d"); assertEquals("셋까지", 3, job().buttons.size)
    }

    /** 형이 다르거나 이상한 값이 와도 죽지 않고, 읽을 수 있는 것만 나온다 */
    @Test fun strangeValues() {
        start()
        val keys = listOf(
            Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_CALL_TYPE, Notification.EXTRA_CALL_PERSON, Notification.EXTRA_CALL_IS_VIDEO,
            Notification.EXTRA_ANSWER_INTENT, Notification.EXTRA_DECLINE_INTENT, Notification.EXTRA_HANG_UP_INTENT, Notification.EXTRA_SHOW_CHRONOMETER, Notification.EXTRA_PROGRESS,
            Notification.EXTRA_PROGRESS_MAX, Notification.EXTRA_PROGRESS_INDETERMINATE, "android.shortCriticalText",
        ) + listOf("style", "primaryInfo", "secondaryInfo", "chipExpandedText", "nowbarIcon", "chipIcon", "progress", "progressMax").map { "android.ongoingActivityNoti.$it" }
        val values = listOf(7, -1, Float.NaN, Float.POSITIVE_INFINITY, true, "글", "", null, arrayListOf(1), Bundle(), go("x"), Icon.createWithResource("없는.앱", 99))
        for (v in values) for (category in listOf(Notification.CATEGORY_CALL, Notification.CATEGORY_NAVIGATION, null)) {
            post("odd", extras = keys.associateWith { v }) { setCategory(category); setOngoing(true); setWhen(1) }
            if (category != null) assertEquals("$v $category", 1, Hub.live.size)
            Hub.live.firstOrNull()?.let { Hub.actions!!.press(it, 0); Hub.actions!!.open(it) }
        }
        post("odd", extras = mapOf(Notification.EXTRA_SHOW_CHRONOMETER to true)) { setCategory(Notification.CATEGORY_CALL); setOngoing(true); setWhen(1) }
        assertEquals("켜기 전에 시작한 통화는 없다", 0L, call().startedAt)
        maps(); assertEquals(2, Hub.live.size)
        up.values.first().first.notification.run { extras = null; category = null }
        screen(true, false); assertEquals("못 읽는 것이 섞여도 나머지는 나온다", Kind.ROUTE, job().kind)
    }
}
