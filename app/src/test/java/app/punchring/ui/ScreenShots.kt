package app.punchring.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import app.punchring.R
import app.punchring.core.RingService
import app.punchring.core.ScrollService
import app.punchring.core.SettingsFile
import app.punchring.core.ShizukuGate
import app.punchring.core.StatusIcons
import app.punchring.core.TimerCenter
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

/** Shizuku 가 이런 상태라고 친다 */
@Implements(ShizukuGate::class)
class FakeGate {
    @Implementation fun state(context: Context) = state
    @Implementation fun request(activity: Activity, done: (Boolean) -> Unit) { asked++; answer = done }
    companion object { var state = ShizukuGate.State.NONE; var asked = 0; var answer: (Boolean) -> Unit = {} }
}

/** 설정 화면·앱 고르기·위젯·아이콘을 찍는다 */
@RunWith(RobolectricTestRunner::class)
class ScreenShots {
    private val app = RuntimeEnvironment.getApplication()
    /** 고치던 탭은 화면 밖에 남으므로 시험마다 되돌린다 */
    @After fun clean() { homeTab(false); field("tallTab", false); field("heldTall", false); field("asking", false); Hub.serviceOn = false; ShizukuGate.onChange = null }
    private fun field(name: String, on: Boolean) = MainActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.setBoolean(null, on)
    private fun homeTab(on: Boolean) = field("homeTab", on)
    private fun idle(ms: Long = 50) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun draw(v: View, w: Int, h: Int, name: String?) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        if (name == null) return
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b)); save(b, name)
    }

    private fun <A : Activity> start(cls: Class<A>, q: String, intent: Intent = Intent()): A {
        RuntimeEnvironment.setQualifiers(q)
        return Robolectric.buildActivity(cls, intent).setup().get().also { idle() }
    }

    /** 스크롤 전체가 한 장에 들어오게 창을 길게 잡고 찍는다 */
    private fun long(a: Activity, name: String?) {
        val root = (a.findViewById<ViewGroup>(android.R.id.content)).getChildAt(0)
        val w = app.resources.displayMetrics.widthPixels
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        var h = 0
        for (i in 0 until (root as ViewGroup).childCount) h = maxOf(h, (root.getChildAt(i) as ScrollView).getChildAt(0).measuredHeight)
        draw(root, w, h, name)
    }

    private fun allOn(a: Activity) {
        Hub.serviceOn = true
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_PHONE_STATE, android.Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(a.getSystemService(android.app.NotificationManager::class.java)).setNotificationListenerAccessGranted(ComponentName("app.punchring", "app.punchring.core.NoticeService"), true)
    }

    private val phone = "sw360dp-w360dp-h780dp-port"
    private val inner = "sw728dp-w970dp-h728dp-land"     // 폴드8 안쪽을 펼친 그대로: 가로가 더 길다
    private val innerTall = "sw728dp-w728dp-h970dp-port" // 그대로 돌린 것
    private fun page(p: Page?, q: String) = start(MainActivity::class.java, "$q-xhdpi", Intent().apply { p?.let { putExtra(MainActivity.PAGE, it.name) } })
    private fun root(a: Activity) = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
    private val all = listOf(null) + Page.entries

    private fun walk(v: View, see: (View) -> Unit) {
        if (v.visibility != View.VISIBLE) return
        see(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), see)
    }
    private fun texts(a: Activity) = ArrayList<TextView>().also { l -> walk(root(a)) { if (it is TextView) l += it } }
    private fun find(a: Activity, s: String) = texts(a).let { l -> l.firstOrNull { it.text.toString() == s } ?: l.first { it.text.startsWith(s) } }
    private fun shown(a: Activity, s: String) = texts(a).any { it.text.toString() == s }
    /** 글을 가진 줄이나 단추를 누른다 */
    private fun tap(a: Activity, s: String) { var v: View = find(a, s); while (!v.isClickable) v = v.parent as View; v.performClick(); idle(300) }
    private fun tapNamed(a: Activity, s: String) { val v = ArrayList<View>(); root(a).findViewsWithText(v, s, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION); v.first().performClick(); idle(300) }
    private fun s(id: Int) = app.getString(id)
    private val dialog get() = ShadowDialog.getLatestDialog() as AlertDialog
    private fun message() = dialog.findViewById<TextView>(android.R.id.message)?.text?.toString()

    @Test fun settings() {
        val shots = listOf("ko-day" to "ko-rKR-$phone-notnight", "ko-night" to "ko-rKR-$phone-night", "en-day" to "en-rUS-$phone-notnight", "ko-inner-day" to "ko-rKR-$inner-notnight", "en-inner-night" to "en-rUS-$inner-night", "ko-tall-day" to "ko-rKR-$innerTall-notnight")
        for ((name, q) in shots) for (p in all) { homeTab(false); long(page(p, q), "set-$name-${p?.ordinal?.plus(1) ?: 0}-${p ?: "FIRST"}") }
    }

    /** 다 켜고 여러 가지를 고른 모습 */
    @Test fun settingsDone() {
        Prefs(app).apply {
            style = RingStyle.SNOW; leftItems = listOf(SideItem.CLOCK, SideItem.DAYS_LEFT); rightItems = listOf(SideItem.BATTERY, SideItem.NOTICE_COUNT, SideItem.CONNECTION_ICON, SideItem.MY_TEXT); belowItems = listOf(SideItem.FULL_DATE); longPress = LongPress.APP; tap = Tap.TO_START; longPressApp = "app.punchring"; hiddenApps = setOf("a", "b"); setFit("cover", Fit(-12, 4, 14, 14))
            splitHome = true; matchBackdrop = true; dayDate = 20_819; dayName = "여름휴가"; appColors = mapOf("app.punchring" to 0xFFFFD23F.toInt(), "gone.app" to 0xFFFF6FA5.toInt()); timerMinutes = 90
        }
        shadowOf(app).grantPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS)
        shadowOf(app.packageManager).setApplicationIcon("app.punchring", app.getDrawable(R.mipmap.ic_launcher))
        shadowOf(AppWidgetManager.getInstance(app)).apply {
            setRequestPinAppWidgetSupported(true)
            addInstalledProvidersForProfile(android.os.Process.myUserHandle(), AppWidgetProviderInfo().apply {
                provider = ComponentName(app, RingWidget::class.java); descriptionRes = R.string.widget_description
                AppWidgetProviderInfo::class.java.getDeclaredField("providerInfo").set(this, app.packageManager.getReceiverInfo(provider, 0))
            })
        }
        allOn(page(null, "ko-rKR-$phone-notnight"))
        for (p in listOf(null, Page.PLACE, Page.COLOR, Page.SIDES, Page.PRESS, Page.ICONS, Page.WIDGETS)) long(page(p, "ko-rKR-$phone-notnight"), "set-done-${p ?: "FIRST"}")
        Prefs(app).apply { splitTall = true; mount = Mount.BAR_END }
        for (p in listOf(Page.PLACE, Page.SIDES)) long(page(p, "ko-rKR-$phone-night"), "set-bar-$p")
        for (p in listOf(null, Page.PLACE, Page.SIDES)) long(page(p, "ko-rKR-$innerTall-notnight"), "set-four-${p ?: "FIRST"}")
        long(page(Page.PLACE, "en-rUS-$inner-night"), "set-four-en-PLACE")
        Hub.serviceOn = false
    }

    /** docs/settings.png 의 밑그림. 위쪽 1130 만 잘라 싣는다 */
    @Test fun doc() {
        Prefs(app).wear(PRESETS[2])
        Hub.update { RingState(battery = 68, signal = 3) }
        allOn(page(null, "ko-rKR-$phone-notnight")); long(page(null, "ko-rKR-$phone-notnight"), "doc-settings")
    }

    /** 어느 화면에서도 글이 잘리거나 영어 낱말이 끊기지 않고, 누르는 곳은 모두 48dp 이상이다. 글자를 크게 해도 */
    @Test @Config(shadows = [FakeGate::class], instrumentedPackages = ["app.punchring.core"]) fun nothingClippedAndEasyToTap() {
        FakeGate.state = ShizukuGate.State.STOPPED   // 글이 가장 긴 때
        val bad = ArrayList<String>(); val seen = HashSet<String>()
        for (scale in listOf(1f, 1.3f, 1.5f)) for (q in listOf("ko-rKR-$phone-notnight", "en-rUS-$phone-notnight", "ko-rKR-$inner-notnight", "en-rUS-$inner-notnight", "en-rUS-$innerTall-notnight", "en-rUS-sw360dp-w780dp-h360dp-land-notnight")) for (p in all + Page.SIDES) {
            RuntimeEnvironment.setFontScale(scale)
            Prefs(app).apply { splitHome = true; splitTall = scale > 1f; matchBackdrop = true; leftItems = listOf(SideItem.DAYS_LEFT); rightItems = listOf(SideItem.MY_TEXT); mount = Mount.BAR_START; appColors = mapOf("app.punchring" to 1); longPress = LongPress.APP; tap = Tap.TO_START; cardPlace = CardPlace.BOTTOM; dayDate = 20_819 }
            if (p == Page.SIDES && !seen.add("$scale$q")) Prefs(app).apply { leftItems = SideItem.entries.take(4); rightItems = SideItem.entries.drop(8).take(4); belowItems = SideItem.entries.drop(12).take(4) }   // 두 번째에는 이름이 긴 것
            val a = page(p, q); val where = "$scale $q ${p ?: "FIRST"}"
            long(a, null)
            val min = 48 * app.resources.displayMetrics.density - 1
            walk(root(a)) { v ->
                if (v.isClickable && v !is ScrollView && (v.width < min || v.height < min)) bad += "$where 작음 ${v.contentDescription ?: (v as? TextView)?.text ?: v} ${v.width}x${v.height}"
                val l = (v as? TextView)?.layout ?: return@walk
                val lines = minOf(l.lineCount, v.maxLines)
                // 한 줄짜리는 Robolectric 의 말줄임이 가짜라 글자 폭으로 잰다
                val cut = v.maxLines == 1 && v.paint.measureText(v.text.toString()) > v.width - v.totalPaddingLeft - v.totalPaddingRight + 1 || l.lineCount > v.maxLines || l.getEllipsisCount(l.lineCount - 1) > 0 || l.getLineBottom(lines - 1) > v.height - v.compoundPaddingTop - v.compoundPaddingBottom + 1
                val split = q.startsWith("en") && !v.text.startsWith("adb") && (0 until l.lineCount - 1).any { l.getLineEnd(it).let { e -> v.text[e - 1].isLetter() && v.text[e].isLetter() } }
                if (cut || split) bad += "$where ${if (cut) "잘림" else "끊김"} ${v.text}"
            }
        }
        RuntimeEnvironment.setFontScale(1.3f)
        for (p in listOf(null, Page.COLOR, Page.TELL, Page.PRESS)) long(page(p, "en-rUS-$phone-notnight"), "set-big-${p ?: "FIRST"}")
        assertTrue(bad.distinct().joinToString("\n"), bad.isEmpty())
    }

    /** 스위치마다 제 키 하나만 뒤집고, 여기 안 적힌 스위치는 없다 */
    @Test fun switches() {
        val keys = mapOf(
            R.string.set_show_ring to "enabled", R.string.set_signal to "dots", R.string.set_split to "split_home", R.string.set_split_tall to "split_tall", R.string.set_backdrop to "match_backdrop",
            R.string.set_bar_on to "bar", R.string.set_bar_music to "bar_music", R.string.set_bar_wave to "bar_wave", R.string.set_bar_notice to "bar_notice", R.string.set_bar_call to "bar_call", R.string.set_bar_route to "bar_route", R.string.set_bar_progress to "bar_progress", R.string.set_swipe to "swipe_clears", R.string.set_bar_charging to "bar_charging", R.string.set_bar_recording to "bar_recording",
            R.string.set_gauge to "gauge", R.string.set_mode to "mode_blip", R.string.set_privacy to "privacy",
            R.string.set_timer_ring to "timer_ring", R.string.set_timer_sound to "timer_sound", R.string.set_timer_vibrate to "timer_vibrate", R.string.set_timer_flash to "timer_flash",
            R.string.set_finance to "hide_finance", R.string.set_landscape to "hide_landscape", R.string.set_upside_down to "hide_upside_down", R.string.set_games to "hide_games", R.string.set_videos to "hide_videos", R.string.set_burn to "anti_burn", R.string.set_night to "dim_night",
        ).mapKeys { s(it.key) }
        val sp = Prefs(app).sp
        val seen = HashSet<String>()
        for (p in all) for (v in texts(page(p, "ko-rKR-$phone-notnight")).filterIsInstance<Switch>()) {
            val name = v.text.toString().substringBefore('\n'); val key = keys[name]
            assertNotNull("모르는 스위치 $name", key); seen += key!!
            val was = v.isChecked; val before = sp.all
            v.performClick(); idle()
            assertEquals(name, !was, sp.getBoolean(key, was)); assertEquals(name, setOf(key), (before.keys + sp.all.keys).filter { before[it] != sp.all[it] && (it == key || !it.endsWith("_home") && !it.endsWith("_tall")) }.toSet())
            assertEquals(name, !was, v.isChecked)
            v.performClick(); idle(); assertEquals(name, was, v.isChecked)
        }
        assertEquals(keys.values.toSet(), seen)
    }

    /** 내리면 미리보기가 위에 붙는다 */
    @Test fun sticky() {
        val a = page(null, "ko-rKR-$phone-notnight"); val d = app.resources.displayMetrics
        a.findViewById<ScrollView>(R.id.scroll_main).scrollTo(0, 1800); idle()
        draw(root(a), d.widthPixels, d.heightPixels, "set-scrolled")
        Prefs(app).apply { splitHome = true; splitTall = true }
        val b = page(Page.SIDES, "ko-rKR-$inner-notnight"); b.findViewById<ScrollView>(R.id.scroll_main).scrollTo(0, 200); idle()
        app.resources.displayMetrics.let { draw(root(b), it.widthPixels, it.heightPixels, "set-four-scrolled") }
    }

    @Test fun stylesPresetsAndPlace() {
        val a = page(null, "ko-rKR-$phone-notnight")
        tapNamed(a, s(R.string.ring_style_wave)); assertEquals(RingStyle.WAVE, Prefs(app).style)
        tapNamed(a, s(PRESETS.last().label))
        PRESETS.last().let { p -> Prefs(app).apply { assertEquals(p.style, style); assertEquals(p.ringColor, ringColor); assertEquals(p.leftItems, leftItems); assertEquals(p.rightItems, rightItems) } }
        tapNamed(page(Page.PLACE, "ko-rKR-$phone-notnight"), "좌우 오른쪽으로"); assertEquals(1, Prefs(app).fit("cover").dx)
        tapNamed(page(Page.COLOR, "ko-rKR-$phone-notnight"), "보라"); assertEquals(0xFFA678FF.toInt(), Prefs(app).ringColor)
    }

    /** 미리보기는 폰에서 보일 옆 글을 다 보여 준다. 글이 길거나 커도 칸 끝에 안 닿는다 */
    @Test @org.robolectric.annotation.Config(shadows = [RealTextUtils::class]) fun stageFits() {
        RuntimeEnvironment.setQualifiers("ko-rKR-$phone-notnight-xhdpi")
        val stage = StageView(app)
        for (size in listOf(9, 13, 20)) for ((n, text) in listOf("가족 여행", "여름휴가", "아주 길게 쓴 날짜 이름").withIndex()) {
            Prefs(app).apply { leftItems = listOf(SideItem.DAYS_LEFT); rightItems = listOf(SideItem.MY_TEXT); dayDate = java.time.LocalDate.now().toEpochDay().toInt() + 5; dayName = text; myText = text; textSize = size }
            stage.show(RingState(battery = 68, signal = 3), Prefs(app))
            draw(stage, 656, 232, "stage-$size-$n")
            val b = Bitmap.createBitmap(656, 232, Bitmap.Config.ARGB_8888); stage.draw(Canvas(b))
            for (x in listOf(6, 649)) assertEquals("$size $text $x", b.getPixel(x, 60), b.getPixel(x, 116))
        }
    }

    /** 보이는 칸만 움직인다 */
    @Test fun onlySeenRingsMove() {
        val a = page(null, "ko-rKR-$phone-notnight")
        val scroll = a.findViewById<ScrollView>(R.id.scroll_main)
        fun moving() = ArrayList<RingView>().also { l -> walk(a.findViewById(R.id.scroll_styles)) { if (it is RingView && it.ticks) l += it } }
        val strip = a.findViewById<View>(R.id.scroll_styles)
        // 시험에서는 화면을 진짜로 그리지 않아 밀었다는 알림이 안 온다. 손으로 부른다
        fun scrollTo(y: Int) { scroll.scrollTo(0, y); strip.viewTreeObserver.dispatchOnGlobalLayout(); idle(200) }
        scrollTo(0); assertTrue("켜는 순서 아래에 있어 안 보인다", moving().isEmpty())
        scrollTo((strip.parent as View).top); assertFalse(moving().isEmpty())
        scrollTo(0); assertTrue("지나가면 멈춘다", moving().isEmpty())
    }

    /** 홈과 앱을 따로 쓰면 탭에서 고른 쪽만 바뀌고, 갈래를 옮겨도 그 탭이 이어진다 */
    @Test fun homeAndApps() {
        val a = page(null, "ko-rKR-$phone-notnight")
        assertTrue("안 켜면 탭이 없다", texts(a).none { it.text == s(R.string.set_home) })
        tap(a, s(R.string.set_split)); tap(a, s(R.string.set_home)); tapNamed(a, s(R.string.ring_style_dots))
        assertEquals(RingStyle.DOTS, Prefs(app, true).style); assertEquals(RingStyle.SOLID, Prefs(app).style)
        val c = page(Page.COLOR, "ko-rKR-$phone-notnight"); tapNamed(c, "보라")
        assertEquals(0xFFA678FF.toInt(), Prefs(app, true).ringColor); assertEquals(0xFF4F8CFF.toInt(), Prefs(app).ringColor)
        tap(c, s(R.string.set_apps)); tapNamed(c, "노랑"); assertEquals(0xFFFFD23F.toInt(), Prefs(app).ringColor)
    }

    /** 가로와 세로 탭은 펼친 화면에만 있고, 지금 든 방향부터 고른다. 폰을 돌리거나 접으면 그 방향으로 돌아온다 */
    @Test fun wideAndTall() {
        val phoneQ = "ko-rKR-$phone-notnight"; val wideQ = "ko-rKR-$inner-notnight"; val tallQ = "ko-rKR-$innerTall-notnight"
        val folded = page(null, phoneQ); tap(folded, s(R.string.set_split_tall)); assertTrue(Prefs(app).splitTall)
        assertFalse("접은 화면에는 탭이 없다", shown(folded, s(R.string.set_wide)) || shown(folded, s(R.string.set_tall)))
        val a = page(null, wideQ); assertTrue(find(a, s(R.string.set_wide)).isSelected); assertFalse(find(a, s(R.string.set_tall)).isSelected)
        tap(a, s(R.string.set_tall)); tapNamed(a, s(R.string.ring_style_dots))
        assertEquals(RingStyle.DOTS, Prefs(app, tall = true).style); assertEquals(RingStyle.SOLID, Prefs(app).style)
        Hub.serviceOn = true
        val p = page(Page.PLACE, wideQ); assertTrue("갈래를 옮겨도 고르던 탭", find(p, s(R.string.set_tall)).isSelected); assertTrue(shown(p, s(R.string.set_place_turned)))
        tapNamed(p, "좌우 오른쪽으로"); assertEquals(1, Prefs(app, tall = true).fit("main").dx); assertEquals(0, Prefs(app).fit("main").dx)
        tap(p, s(R.string.set_wide)); assertTrue(shown(p, s(R.string.set_place_live)))
        tap(p, s(R.string.set_tall))
        val turned = page(Page.PLACE, tallQ); assertTrue(find(turned, s(R.string.set_tall)).isSelected); assertTrue("돌렸으니 이제 진짜 링이 움직인다", shown(turned, s(R.string.set_place_live)))
        page(Page.PLACE, phoneQ).let { tapNamed(it, "좌우 오른쪽으로") }
        assertEquals("접은 화면은 세로용에 안 적는다", 1, Prefs(app).fit("cover").dx); assertEquals(0, Prefs(app, tall = true).fit("cover").dx)
        assertTrue(find(page(null, tallQ), s(R.string.set_tall)).isSelected)
    }

    /** 홈과 앱, 가로와 세로를 둘 다 따로 쓰면 넷 가운데 하나만 골라지고 그 하나만 바뀐다 */
    @Test fun fourPlaces() {
        Prefs(app).apply { splitHome = true; splitTall = true }
        val a = page(Page.PLACE, "ko-rKR-$inner-notnight"); Hub.serviceOn = true
        val tabs = listOf(R.string.set_apps_wide to (false to false), R.string.set_apps_tall to (false to true), R.string.set_home_wide to (true to false), R.string.set_home_tall to (true to true))
        fun dx() = tabs.map { (_, p) -> Prefs(app, p.first, p.second).fit("main").dx }
        val notes = listOf(R.string.set_place_live, R.string.set_place_turned, R.string.set_place_home, R.string.set_place_home_turned)
        for ((i, t) in tabs.withIndex()) {
            tap(a, s(t.first)); assertEquals(listOf(t.first), tabs.map { it.first }.filter { find(a, s(it)).isSelected })
            assertTrue(shown(a, s(notes[i])))
            repeat(i + 1) { tapNamed(a, "좌우 오른쪽으로") }
            assertEquals(List(4) { if (it <= i) it + 1 else 0 }, dx())
        }
        assertFalse(shown(a, s(R.string.set_home)) || shown(a, s(R.string.set_wide)))
        val c = page(Page.SIDES, "ko-rKR-$inner-notnight"); assertTrue(find(c, s(R.string.set_home_tall)).isSelected)
        openSlot(c, 2); check(SideItem.CLOCK); assertEquals(listOf(emptyList(), emptyList(), emptyList(), listOf(SideItem.CLOCK)), tabs.map { (_, p) -> Prefs(app, p.first, p.second).belowItems })
    }

    /** 놓은 곳의 값만 고치고, 상단바에 놓으면 아이콘 화면으로 가는 줄과 가운데 고르기가 나온다 */
    @Test fun mounts() {
        val a = page(Page.PLACE, "ko-rKR-$phone-notnight")
        assertFalse(shown(a, s(R.string.set_inside))); tapNamed(a, "크기 크게"); assertEquals(7, Prefs(app).fit("cover").grow)
        tap(a, s(Mount.BAR_END.label)); assertEquals(Mount.BAR_END, Prefs(app).mount)
        val first = Prefs(app).fit("cover"); tapNamed(a, "크기 크게"); tapNamed(a, "좌우 왼쪽으로")
        assertEquals(first.copy(dx = -1, grow = first.grow + 1), Prefs(app).fit("cover")); assertEquals("구멍 둘레 값은 그대로", Fit(0, 0, 7, 9), Prefs(app).fit("cover", Mount.CAMERA))
        tap(a, s(Inside.LINK.label)); assertEquals(Inside.LINK, Prefs(app).inside)
        tap(a, s(R.string.set_mount_icons)); assertEquals("ICONS", shadowOf(a).nextStartedActivity.getStringExtra(MainActivity.PAGE))
        val c = page(Page.SIDES, "ko-rKR-$phone-notnight"); assertEquals("오른쪽 자리에만", 1, texts(c).count { it.text.toString() == s(R.string.set_side_off) })
        tap(page(Page.PLACE, "ko-rKR-$phone-notnight").also { tap(it, s(R.string.set_reset)) }, s(Mount.CAMERA.label))
        assertEquals("처음 값으로는 놓은 곳만", Fit(0, 0, 7, 9), Prefs(app).fit("cover")); assertEquals(first, Prefs(app).fit("cover", Mount.BAR_END))
    }

    /** 상단바에 놓은 링의 눈금은 링이 움직이는 만큼이고, 벗어나게 저장된 값은 눈금 끝으로 보여 단추를 한 번만 눌러도 움직인다 */
    @Test fun barSliders() {
        Prefs(app).apply { mount = Mount.BAR_END; setFit("cover", Fit(4000, 4000, 400, 90)) }
        val a = page(Page.PLACE, "ko-rKR-$phone-notnight")
        fun seat() = barSeat(Panel(app), Prefs(app), Prefs(app).fit("cover"))
        fun bars() = ArrayList<android.widget.SeekBar>().also { l -> walk(root(a)) { if (it is android.widget.SeekBar) l += it } }
        fun matches(why: String) = seat().reach!!.let { r -> assertEquals(why, listOf(r.dx, r.dy, r.grow, r.thick), bars().map { it.min..it.max }) }.also {
            for (b in bars()) (b.progressDrawable as? android.graphics.drawable.LayerDrawable)?.findDrawableByLayerId(android.R.id.progress)?.let { assertEquals("$why: 손잡이까지 차 있다 ${b.contentDescription}", 10_000f * (b.progress - b.min) / (b.max - b.min), it.level.toFloat(), 1f) }
        }
        matches("처음"); assertEquals("모두 눈금 끝", bars().map { it.max }, bars().map { it.progress })
        assertEquals("보기만 해서는 안 바뀐다", Fit(4000, 4000, 400, 90), Prefs(app).fit("cover"))
        for ((name, read) in listOf<Pair<String, (RingSeat) -> Float>>("좌우 왼쪽으로" to { it.cx }, "위아래 위로" to { it.cy }, "굵기 얇게" to { it.thick }, "크기 작게" to { it.hole })) {
            val was = read(seat()); tapNamed(a, name); assertTrue("$name $was → ${read(seat())}", read(seat()) < was); matches(name)
        }
        long(a, "set-bar-edge"); tap(a, s(R.string.set_reset)); matches("되돌린 뒤"); long(a, "set-bar-first")
        tap(a, s(Mount.BAR_START.label)); matches("왼쪽 끝"); long(a, "set-bar-left")
    }

    /** 접은 화면이 가로 쪽 값을 쓴다는 말은 따로 쓰기를 켰을 때만 나온다 */
    @Test fun foldedShares() {
        for (q in listOf(phone, inner)) {
            Prefs(app).splitTall = false; val a = page(null, "ko-rKR-$q-notnight"); assertFalse(shown(a, s(R.string.set_split_tall_shared)))
            tap(a, s(R.string.set_split_tall)); assertTrue(shown(a, s(R.string.set_split_tall_shared))); long(a, "set-shared-${q.take(7)}")
        }
    }

    /** 갈래는 이름으로 열리고, 돌리거나 접어도 그 자리다. 뒤로 단추는 닫는다 */
    @Test fun pagesOpenAndSurviveRotation() {
        val a = page(null, "ko-rKR-$phone-notnight"); tap(a, s(R.string.set_color))
        val i = shadowOf(a).nextStartedActivity; assertEquals("COLOR", i.getStringExtra(MainActivity.PAGE))
        val c = Robolectric.buildActivity(MainActivity::class.java, i).setup(); idle()
        tap(c.get(), s(R.string.set_low))
        fun turn(w: Int, h: Int) { c.configurationChange(Configuration(app.resources.configuration).apply { screenWidthDp = w; screenHeightDp = h; orientation = if (w > h) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT }); idle() }
        turn(970, 728)
        assertEquals(s(R.string.set_color), c.get().title); assertTrue(find(c.get(), s(R.string.set_low)).isSelected)
        assertNotNull("펼치면 두 줄", c.get().findViewById(R.id.scroll_side))
        val long = Robolectric.buildActivity(MainActivity::class.java, Intent().putExtra(MainActivity.PAGE, "HELP")).setup(); idle()
        fun scroll() = long.get().findViewById<ScrollView>(R.id.scroll_main)
        scroll().scrollTo(0, 300); assertEquals(300, scroll().scrollY)
        // configurationChange 는 자리를 되돌리기 전에 화면을 짜서 폰과 다르다. 폰의 차례대로 한다
        val out = Bundle(); long.pause().stop().saveInstanceState(out).destroy()
        val again = Robolectric.buildActivity(MainActivity::class.java, Intent().putExtra(MainActivity.PAGE, "HELP")).create(out).start().restoreInstanceState(out).postCreate(out).resume().visible(); idle()
        assertEquals("읽던 자리", 300, again.get().findViewById<ScrollView>(R.id.scroll_main).scrollY)
        tapNamed(c.get(), s(R.string.set_back)); assertTrue(c.get().isFinishing)
        assertEquals(s(R.string.app_name), page(null, "ko-rKR-$phone-notnight").title)
        Robolectric.buildActivity(MainActivity::class.java, Intent().putExtra(MainActivity.PAGE, "없는 갈래")).setup()
    }

    /** 고르는 창에서 [item] 줄을 누른다. 창은 열린 채다 */
    private fun check(item: SideItem) = sideList().let { it.performItemClick(it, item.ordinal, item.ordinal.toLong()) }.also { idle() }
    private fun sideList(): ListView { var l: ListView? = null; walk(dialog.window!!.decorView) { if (it is ListView) l = it }; return l!! }
    private fun close() { dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); idle() }
    /** 자리마다 있는 고르기 줄. 왼쪽 0, 오른쪽 1, 아래 2 */
    private fun openSlot(a: Activity, n: Int) { var v: View = texts(a).filter { it.text.toString() == s(R.string.set_side_pick) }[n]; while (!v.isClickable) v = v.parent as View; v.performClick(); idle(300) }

    /** 고른 차례대로 늘어서고, 앞으로 옮기고 지울 수 있다. 넷이 차면 까닭이 나오고 다섯째는 안 들어간다 */
    @Test fun sideTexts() {
        val a = page(Page.SIDES, "ko-rKR-$phone-notnight")
        openSlot(a, 0); draw(dialog.window!!.decorView, 680, 1400, "set-dialog-side")
        check(SideItem.CLOCK); check(SideItem.BATTERY); check(SideItem.VPN)
        assertEquals(listOf(SideItem.CLOCK, SideItem.BATTERY, SideItem.VPN), Prefs(app).leftItems)
        check(SideItem.BATTERY); assertEquals("다시 누르면 빠진다", listOf(SideItem.CLOCK, SideItem.VPN), Prefs(app).leftItems)
        check(SideItem.BATTERY); check(SideItem.DATE)
        val four = listOf(SideItem.CLOCK, SideItem.VPN, SideItem.BATTERY, SideItem.DATE)
        assertEquals(four, Prefs(app).leftItems)
        val why = ArrayList<String>(); walk(dialog.window!!.decorView) { if (it is TextView) why += "${it.text}" }
        assertTrue("$why", app.getString(R.string.set_full, 4) in why); draw(dialog.window!!.decorView, 680, 1400, "set-dialog-side-full")
        assertFalse(sideList().adapter.isEnabled(SideItem.HEAT.ordinal)); assertTrue(sideList().adapter.isEnabled(SideItem.VPN.ordinal))
        assertEquals("${s(SideItem.BATTERY.label)} 3번째", sideList().adapter.getView(SideItem.BATTERY.ordinal, null, sideList()).let { "${((it as ViewGroup).getChildAt(0) as TextView).text} ${it.stateDescription}" })
        close()
        tapNamed(a, "${s(SideItem.BATTERY.label)} 앞으로 옮기기"); assertEquals(listOf(SideItem.CLOCK, SideItem.BATTERY, SideItem.VPN, SideItem.DATE), Prefs(app).leftItems)
        tapNamed(a, "${s(SideItem.BATTERY.label)} 앞으로 옮기기"); assertEquals(SideItem.BATTERY, Prefs(app).leftItems[0])
        tapNamed(a, "${s(SideItem.VPN.label)} 지우기"); assertEquals(listOf(SideItem.BATTERY, SideItem.CLOCK, SideItem.DATE), Prefs(app).leftItems)
        openSlot(a, 0); dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick(); idle(); assertTrue(Prefs(app).leftItems.isEmpty())
        assertEquals("다른 자리는 그대로", listOf(SideItem.BATTERY), Prefs(app).rightItems)

        assertFalse(shown(a, s(R.string.set_day)) || shown(a, s(R.string.set_my_text)))
        openSlot(a, 0); check(SideItem.DAYS_LEFT); close(); openSlot(a, 2); check(SideItem.MY_TEXT); close()
        assertEquals(listOf(SideItem.MY_TEXT), Prefs(app).belowItems)
        tap(a, s(R.string.set_day)); (ShadowDialog.getLatestDialog() as DatePickerDialog).let { draw(it.window!!.decorView, 720, 1200, "set-dialog-date"); it.updateDate(2027, 0, 1); it.getButton(AlertDialog.BUTTON_POSITIVE).performClick() }; idle()
        assertEquals(java.time.LocalDate.of(2027, 1, 1).toEpochDay().toInt(), Prefs(app).dayDate)
        type(a, R.string.set_day_name, " 여행 "); assertEquals("여행", Prefs(app).dayName)
        type(a, R.string.set_my_text, "힘내자"); assertEquals("힘내자", Prefs(app).myText)
        tapNamed(a, "크기 크게"); assertEquals(14, Prefs(app).textSize)
        tapNamed(a, "굵기 얇게"); assertEquals(500, Prefs(app).textWeight)
    }
    /** 글자를 가장 크게 하고 영어로 */
    @Test fun sideDialogBig() {
        RuntimeEnvironment.setFontScale(1.5f); Prefs(app).leftItems = SideItem.entries.take(4)
        openSlot(page(Page.SIDES, "en-rUS-$phone-night"), 0); draw(dialog.window!!.decorView, 680, 1400, "set-dialog-side-big")
    }
    @Test fun nightDate() {
        Prefs(app).leftItems = listOf(SideItem.DAYS_LEFT)
        tap(page(Page.SIDES, "ko-rKR-$phone-night"), s(R.string.set_day)); draw(dialog.window!!.decorView, 720, 1200, "set-dialog-date-night")
    }
    private fun type(a: Activity, row: Int, what: String) {
        tap(a, s(row)); draw(dialog.window!!.decorView, 680, 500, "set-dialog-type")
        var f: EditText? = null; walk(dialog.window!!.decorView) { if (it is EditText) f = it }
        f!!.setText(what); dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle()
    }

    @Test fun pressAndTimer() {
        val a = page(Page.PRESS, "ko-rKR-$phone-notnight")
        // '안 씀'은 누르기와 길게 누르기에 하나씩 있다
        fun press(label: String, last: Boolean) { texts(a).filter { it.text.startsWith(label) && (it.parent as View).isClickable }.let { if (last) it.last() else it.first() }.let { (it.parent as View).performClick() }; idle() }
        for (e in LongPress.entries) { press(s(e.label), true); assertEquals(e, Prefs(app).longPress) }
        for (e in Tap.entries.reversed()) { press(s(e.label), false); assertEquals(e, Prefs(app).tap) }
        assertEquals(LongPress.NONE, Prefs(app).longPress)
        fun typeTime(what: String) { tapNamed(a, s(R.string.set_timer_length)); var f: EditText? = null; walk(dialog.window!!.decorView) { if (it is EditText) f = it }; f!!.setText(what); dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle() }
        typeTime("90"); assertEquals(90, Prefs(app).timerMinutes); typeTime("9999"); assertEquals(1440, Prefs(app).timerMinutes); typeTime(""); assertEquals(1440, Prefs(app).timerMinutes); typeTime("0"); assertEquals(1, Prefs(app).timerMinutes)
        tapNamed(a, "타이머 1분 늘리기"); assertEquals(2, Prefs(app).timerMinutes)
        tap(a, s(R.string.set_timer_start)); assertEquals(120_000L, TimerCenter.current(app)!!.totalMs)
        tap(a, s(R.string.set_timer_stop)); assertNull(TimerCenter.current(app)); find(a, s(R.string.set_timer_start))
    }

    /** 시스템의 접근성 목록에서 우리 것 가운데 이것들이 켜졌다고 친다 */
    private fun enable(vararg services: Class<*>) = shadowOf(app.getSystemService(android.view.accessibility.AccessibilityManager::class.java)).setEnabledAccessibilityServiceList(services.map { c ->
        android.accessibilityservice.AccessibilityServiceInfo().also { org.robolectric.util.ReflectionHelpers.setField(it, "mResolveInfo", android.content.pm.ResolveInfo().apply { serviceInfo = android.content.pm.ServiceInfo().apply { packageName = app.packageName; name = c.name } }) }
    })

    /** "맨 위로"를 고르면 따로 켤 접근성을 바로 알리고, 안 켰으면 계속 남는다. 다른 것을 고르면 꺼도 된다고 한다. 링 접근성과는 섞이지 않는다 */
    @Test fun toTop() {
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent().putExtra(MainActivity.PAGE, "PRESS")); RuntimeEnvironment.setQualifiers("ko-rKR-$phone-notnight-xhdpi")
        c.setup(); idle(); val a = c.get(); val name = s(R.string.set_scroll)
        val todo = app.getString(R.string.set_turn_on, name); val done = app.getString(R.string.set_is_on, name)
        fun back() { c.pause(); c.resume(); idle() }
        assertFalse(shown(a, todo) || shown(a, done) || shown(a, s(R.string.set_scroll_limits)))
        assertEquals("안 씀이 맨 끝", listOf(Tap.TO_START, Tap.PHONE, Tap.NONE), Tap.entries)
        tap(a, s(R.string.tap_to_start)); assertTrue(shown(a, todo) && shown(a, s(R.string.set_scroll_limits))); long(a, "set-top-todo")
        tap(a, s(R.string.set_scroll_open)); assertEquals(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(a).nextStartedActivity.action)
        enable(RingService::class.java); back(); assertTrue("링 접근성만 켜서는 모자란다", shown(a, todo))
        enable(RingService::class.java, ScrollService::class.java); back(); assertTrue(shown(a, done)); assertFalse(shown(a, todo) || shown(a, s(R.string.set_scroll_open))); long(a, "set-top-done")
        fun off() = texts(a).any { it.text.startsWith(s(R.string.set_scroll_off)) }
        assertFalse(off()); tap(a, s(R.string.tap_phone)); assertTrue(off()); assertFalse(shown(a, done)); long(a, "set-top-spare")
        enable(RingService::class.java); back(); assertFalse(off())
        enable(ScrollService::class.java)
        assertTrue("링 접근성은 아직이다", shown(page(null, "ko-rKR-$phone-notnight"), app.getString(R.string.set_turn_on, s(R.string.set_accessibility))))
        enable()
    }

    /** 펼친 폴드를 세로로 들면 구멍이 왼쪽 끝으로 간다. 왼쪽 글이 안 나오는 까닭을 그 자리에 적고, 가로로 들고 세로 탭을 볼 때도 안다 */
    @Test fun crowdedSide() {
        fun cut(l: Int, t: Int) = android.graphics.Rect().let { none -> shadowOf(app.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0)).run { setRotation(if (l > t) 0 else 1); setDisplayCutout(android.view.DisplayCutout(android.graphics.Insets.NONE, none, android.graphics.Rect(l, t, l + 48, t + 48), none, none, android.graphics.Insets.NONE)) } }
        Prefs(app).apply { leftItems = listOf(SideItem.CLOCK, SideItem.WEEKDAY); rightItems = listOf(SideItem.BATTERY, SideItem.NOTICE_COUNT); belowItems = listOf(SideItem.FULL_DATE); splitTall = true }
        fun notes(a: Activity) = texts(a).count { it.text.toString() == s(R.string.set_side_crowded) }
        RuntimeEnvironment.setQualifiers("ko-rKR-$innerTall-notnight-xhdpi"); cut(12, 900)
        val tall = Robolectric.buildActivity(MainActivity::class.java, Intent().putExtra(MainActivity.PAGE, "SIDES")).setup().get(); idle()
        assertEquals(1, notes(tall)); long(tall, "set-crowded-tall")
        tap(tall, s(R.string.set_wide)); assertEquals("가로로 들면 자리가 있다", 0, notes(tall))
        RuntimeEnvironment.setQualifiers("ko-rKR-$inner-notnight-xhdpi"); cut(900, 12)
        val wide = Robolectric.buildActivity(MainActivity::class.java, Intent().putExtra(MainActivity.PAGE, "SIDES")).setup().get(); idle()
        assertEquals(0, notes(wide)); tap(wide, s(R.string.set_tall)); assertEquals(1, notes(wide)); long(wide, "set-crowded-ahead")
    }

    @Test fun barLooks() {
        val a = page(Page.TELL, "ko-rKR-$phone-notnight")
        tap(a, s(R.string.set_bar_shape)); dialog.listView.let { it.performItemClick(it, 2, 2) }; idle(); assertEquals(BarShape.BARE, Prefs(app).barShape)
        // 재생 중 표시는 늘 나오는 짧은 바에서는 고를 것이 없다
        fun wave() = texts(a).first { it.text.startsWith(s(R.string.set_bar_wave)) }.isEnabled
        assertEquals(BarLength.SHORT, Prefs(app).barLength); assertFalse(wave())
        tap(a, s(R.string.set_bar_length)); dialog.listView.let { it.performItemClick(it, 1, 1) }; idle(); assertEquals(BarLength.LONG, Prefs(app).barLength); assertTrue(wave())
        Prefs(app).bar = false; idle(); assertFalse(wave()); Prefs(app).bar = true; idle(); assertTrue(wave())
        tap(a, s(R.string.set_card_place)); dialog.listView.let { it.performItemClick(it, 1, 1) }; idle(); assertEquals(CardPlace.UNDER_RING, Prefs(app).cardPlace)
    }

    /** 앱을 고르면 색 고르는 창이 뜨고, 고른 색이 목록에 남고, 지울 수 있다 */
    @Test fun appColors() {
        val a = page(Page.COLOR, "ko-rKR-$phone-notnight")
        tap(a, s(R.string.set_app_colors_add))
        val ask = shadowOf(a).nextStartedActivityForResult; assertEquals(AppPickerActivity.PICK, ask.intent.getStringExtra(AppPickerActivity.KIND))
        shadowOf(a).receiveResult(ask.intent, Activity.RESULT_OK, Intent().putExtra(AppPickerActivity.PKG, "app.punchring")); idle(300)
        assertEquals("고르기 전에는 지금 링 색", mapOf("app.punchring" to Prefs(app).ringColor), Prefs(app).appColors)
        val decor = dialog.window!!.decorView; draw(decor, 720, 620, "set-dialog-color")
        val v = ArrayList<View>(); decor.findViewsWithText(v, "노랑", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        assertTrue("${v.first().width}", v.first().width >= 96); v.first().performClick(); idle()
        assertEquals(mapOf("app.punchring" to 0xFFFFD23F.toInt()), Prefs(app).appColors); assertFalse(dialog.isShowing)
        tapNamed(a, "펀치링 지우기"); assertTrue(Prefs(app).appColors.isEmpty()); assertTrue(texts(a).none { it.text == "펀치링" })
    }

    private fun pickFile(a: Activity, row: Int, uri: android.net.Uri) {
        tap(a, s(row)); val ask = shadowOf(a).nextStartedActivityForResult
        assertTrue(ask.intent.hasCategory(Intent.CATEGORY_OPENABLE))
        shadowOf(a).receiveResult(ask.intent, Activity.RESULT_OK, Intent().setData(uri))
        repeat(20) { Thread.sleep(10); idle() }
    }

    @Test fun settingsFile() {
        val a = page(Page.APP, "ko-rKR-$phone-notnight"); val uri = android.net.Uri.parse("content://files/one")
        Prefs(app).timerMinutes = 7
        val made = SettingsFile.export(app); val out = java.io.ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(uri, out)
        pickFile(a, R.string.set_save, uri)
        if (made.isEmpty()) assertEquals(s(R.string.set_save_failed), message()) else assertEquals(made, out.toString())

        fun give(b: ByteArray) = shadowOf(app.contentResolver).registerInputStream(uri, b.inputStream())
        val before = Prefs(app).sp.all
        give("아무 글".toByteArray()); pickFile(a, R.string.set_load, uri)
        assertEquals("바꾸기 전에 묻는다", s(R.string.set_load_ask_sub), message()); draw(dialog.window!!.decorView, 680, 600, "set-dialog-load")
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle(); assertEquals(s(R.string.set_load_failed), message())
        give(ByteArray(1_000_001)); pickFile(a, R.string.set_load, uri); assertEquals("너무 큰 파일", s(R.string.set_load_failed), message())
        assertEquals(before, Prefs(app).sp.all)
        if (made.isNotEmpty()) {
            Prefs(app).timerMinutes = 9; give(made.toByteArray()); pickFile(a, R.string.set_load, uri)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); idle(); assertEquals("그만두면 그대로", 9, Prefs(app).timerMinutes)
            give(made.toByteArray()); pickFile(a, R.string.set_load, uri); dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle()
            assertEquals(7, Prefs(app).timerMinutes)
        }
    }

    /** Shizuku 는 지금 할 일 하나만 단추가 있고, 돌아오면 새로 본다. 권한을 받으면 목록이 된다 */
    @Test @Config(shadows = [FakeGate::class], instrumentedPackages = ["app.punchring.core"]) fun shizuku() {
        FakeGate.state = ShizukuGate.State.NONE; FakeGate.asked = 0
        shadowOf(app).denyPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS)
        RuntimeEnvironment.setQualifiers("ko-rKR-$phone-notnight-xhdpi")
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent().putExtra(MainActivity.PAGE, "ICONS")).setup(); idle(); val a = c.get()
        val buttons = listOf(R.string.set_shizuku_store, R.string.set_shizuku_open, R.string.set_shizuku_ask)
        fun at(state: ShizukuGate.State, button: Int) {
            c.pause(); FakeGate.state = state; c.resume(); idle()
            assertEquals("$state", listOf(button), buttons.filter { shown(a, s(it)) }); long(a, "set-shizuku-$state")
        }
        at(ShizukuGate.State.NONE, R.string.set_shizuku_store)
        tap(a, s(R.string.set_shizuku_store)); assertEquals("market://details?id=moe.shizuku.privileged.api", shadowOf(a).nextStartedActivity.dataString)
        at(ShizukuGate.State.STOPPED, R.string.set_shizuku_open)
        at(ShizukuGate.State.ASK, R.string.set_shizuku_ask); at(ShizukuGate.State.READY, R.string.set_shizuku_ask)
        tap(a, s(R.string.set_shizuku_ask)); assertTrue(shown(a, s(R.string.set_shizuku_wait))); tap(a, s(R.string.set_shizuku_wait)); assertEquals("기다리는 동안 두 번 묻지 않는다", 1, FakeGate.asked)
        FakeGate.answer(false); idle(); assertEquals(s(R.string.set_shizuku_failed), message()); assertTrue(shown(a, s(R.string.set_shizuku_ask))); dialog.dismiss()
        tap(a, s(R.string.set_shizuku_ask)); shadowOf(app).grantPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS); FakeGate.state = ShizukuGate.State.DONE; FakeGate.answer(true); idle(300)
        find(c.get(), s(R.string.set_icons_restore))
    }

    /** Shizuku 가 켜지면 바로 알고, 답을 기다리는 사이 화면이 새로 만들어져도 새 화면이 그 답을 받는다. 늦게 사라지는 옛 화면은 새 화면의 소식을 안 끊는다 */
    @Test @Config(shadows = [FakeGate::class], instrumentedPackages = ["app.punchring.core"]) fun shizukuFollows() {
        FakeGate.state = ShizukuGate.State.STOPPED; shadowOf(app).denyPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS)
        RuntimeEnvironment.setQualifiers("ko-rKR-$phone-notnight-xhdpi")
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent().putExtra(MainActivity.PAGE, "ICONS")).setup(); idle()
        assertTrue(shown(c.get(), s(R.string.set_shizuku_open)))
        FakeGate.state = ShizukuGate.State.ASK; ShizukuGate.onChange!!(); assertTrue("다녀오지 않아도", shown(c.get(), s(R.string.set_shizuku_ask)))
        fun turnWhileAsking(ok: Boolean) {
            tap(c.get(), s(R.string.set_shizuku_ask)); val old = c.get(); val first = FakeGate.answer
            c.recreate(); idle(); assertNotSame(old, c.get()); assertTrue("새 화면도 기다린다", shown(c.get(), s(R.string.set_shizuku_wait)))
            idle(80_000); first(ok); FakeGate.answer(ok); idle(300)
        }
        turnWhileAsking(false); assertEquals(s(R.string.set_shizuku_failed), message()); assertTrue(shown(c.get(), s(R.string.set_shizuku_ask))); dialog.dismiss()
        c.recreate(); idle(); assertTrue("끝난 부탁은 안 이어진다", shown(c.get(), s(R.string.set_shizuku_ask)))
        val next = Robolectric.buildActivity(MainActivity::class.java).setup(); idle(); val mine = ShizukuGate.onChange
        c.pause().stop(); assertSame(mine, ShizukuGate.onChange); assertNotNull(mine)
        c.restart().start().resume(); next.pause().stop(); assertNotNull(ShizukuGate.onChange)
        shadowOf(app).grantPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS); FakeGate.state = ShizukuGate.State.DONE; ShizukuGate.onChange!!(); idle(300)
        find(c.get(), s(R.string.set_icons_restore)); c.pause().stop(); assertNull(ShizukuGate.onChange)
    }

    /** 권한이 없으면 명령을 보여 주고, 주고 돌아오면 목록으로 바뀐다 */
    @Test fun statusIcons() {
        shadowOf(app).denyPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS)
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent().putExtra(MainActivity.PAGE, "ICONS")).setup(); idle()
        tap(c.get(), s(R.string.set_adb_copy))
        assertEquals("adb shell pm grant app.punchring android.permission.WRITE_SECURE_SETTINGS", app.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString())
        c.pause(); shadowOf(app).grantPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS); c.resume(); idle()
        find(c.get(), s(R.string.set_icons_restore))
        // 스위치를 끄면 그 아이콘만 숨고, 되살리면 다 켜진다
        val icon = StatusIcons.list(app).firstOrNull { !it.hidden } ?: return
        tap(c.get(), s(icon.label)); assertEquals(listOf(icon.slot), StatusIcons.list(app).filter { it.hidden }.map { it.slot })
        tap(c.get(), s(R.string.set_icons_restore)); assertTrue(StatusIcons.list(app).none { it.hidden }); assertTrue((find(c.get(), s(icon.label)) as Switch).isChecked)
    }

    /** 폰 언어가 [한국어, 영어] 여도 한국어로 나온다. values-ko 가 없으면 영어가 된다 */
    @Test fun koreanFirst() {
        fun title(vararg l: String) = app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocales(android.os.LocaleList.forLanguageTags(l.joinToString(","))) }).getString(R.string.set_style)
        assertEquals("모양", title("ko-KR", "en-US")); assertEquals("Style", title("en-US", "ko-KR")); assertEquals("모양", title("ko-KR"))
    }

    /** 옛 판이나 없는 이름이 저장돼 있어도 처음 값으로 열린다 */
    @Test fun unknownSaved() {
        Prefs(app).sp.edit().putString("left", "NET_SPEED").putString("right", "??").putString("style", "").putString("long_press", "CAMERA").apply()
        start(MainActivity::class.java, "ko-rKR-sw360dp-w360dp-h780dp-port-notnight-xhdpi")
        Prefs(app).apply {
            assertTrue(leftItems.isEmpty()); assertEquals(listOf(SideItem.BATTERY), rightItems)
            assertEquals(RingStyle.SOLID, style); assertEquals(LongPress.TIMER, longPress)
        }
    }

    @Test fun picker() {
        val pm = shadowOf(app.packageManager)
        for ((i, n) in listOf("카메라", "메신저", "지도", "은행", "유튜브", "계산기").withIndex()) {
            val c = ComponentName("app.x$i", "app.x$i.Main")
            pm.addActivityIfNotPresent(c); pm.addIntentFilterForActivity(c, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
            pm.getInternalMutablePackageInfo("app.x$i").applicationInfo!!.nonLocalizedLabel = n
        }
        Prefs(app).hiddenApps = setOf("app.x3")
        val a = start(AppPickerActivity::class.java, "ko-rKR-sw360dp-w360dp-h640dp-port-notnight-xhdpi", Intent().putExtra(AppPickerActivity.KIND, AppPickerActivity.HIDDEN))
        repeat(40) { Thread.sleep(20); idle() }
        val d = app.resources.displayMetrics
        draw(a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0), d.widthPixels, d.heightPixels, "app-picker")
        val one = start(AppPickerActivity::class.java, "ko-rKR-sw360dp-w360dp-h640dp-port-notnight-xhdpi", Intent().putExtra(AppPickerActivity.KIND, AppPickerActivity.PICK))
        repeat(40) { Thread.sleep(20); idle() }
        fun list(v: View): android.widget.ListView? = v as? android.widget.ListView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { list(g.getChildAt(it)) } }
        list(one.findViewById(android.R.id.content))!!.let { it.performItemClick(it, 0, 0) }
        assertTrue(one.isFinishing); assertTrue(shadowOf(one).resultIntent.getStringExtra(AppPickerActivity.PKG)!!.startsWith("app.x"))
        assertEquals("고르기만 하고 저장하지 않는다", setOf("app.x3"), Prefs(app).hiddenApps); assertEquals("", Prefs(app).longPressApp)
    }

    @Test fun widget() {
        RuntimeEnvironment.setQualifiers("ko-rKR-notnight-xhdpi")
        val host = FrameLayout(app)
        val s = RingState(battery = 72)
        val all = Bitmap.createBitmap(1500, 1000, Bitmap.Config.ARGB_8888); val c = Canvas(all); c.drawColor(0xFF7C94A8.toInt())
        var x = 30f; var y = 30f
        for (night in listOf("notnight", "night")) {
            RuntimeEnvironment.setQualifiers("+$night")
            x = 30f
            for ((w, h) in listOf(56 to 56, 110 to 110, 160 to 160, 250 to 110)) {
                val views = RingWidget.views(app, if (night == "night") s.copy(battery = 15) else s)
                val pick = android.widget.RemoteViews::class.java.getDeclaredMethod("getRemoteViewsToApply", android.content.Context::class.java, android.util.SizeF::class.java).apply { isAccessible = true }
                    .invoke(views, app, android.util.SizeF(w.toFloat(), h.toFloat())) as android.widget.RemoteViews
                val v = pick.apply(app, host)
                clocks(v)
                v.measure(View.MeasureSpec.makeMeasureSpec(w * 2, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h * 2, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w * 2, h * 2)
                c.save(); c.translate(x, y); v.draw(c); c.restore()
                x += w * 2 + 40
            }
            y += 400
        }
        save(all, "widget")
    }

    private fun clocks(v: View) {   // 붙지 않은 TextClock 은 비어 있어 손으로 채운다
        if (v is android.widget.TextClock) v.refreshTime()
        if (v is ViewGroup) for (i in 0 until v.childCount) clocks(v.getChildAt(i))
    }

    @Test fun icons() {
        val b = Bitmap.createBitmap(1200, 760, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(0xFFE9EDF2.toInt())
        for ((i, size) in listOf(320, 160, 96, 48).withIndex()) {
            val d = app.getDrawable(R.mipmap.ic_launcher)!!; val x = listOf(20, 380, 580, 720)[i]
            d.setBounds(x, 20, x + size, 20 + size); d.draw(c)
        }
        R.drawable::class.java.fields.filter { it.name.startsWith("ic_") && !it.name.startsWith("ic_launcher") }.forEachIndexed { i, f ->
            val x = 20 + i % 12 * 96; val y = 380 + i / 12 * 110
            app.getDrawable(f.getInt(null))!!.apply { setTint(0xFF15181D.toInt()); setBounds(x, y, x + 72, y + 72); draw(c) }
        }
        save(b, "icons")
    }
}
