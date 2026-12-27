package app.punchring.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ClipboardManager
import android.content.ComponentName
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
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import app.punchring.R
import app.punchring.core.SettingsFile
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
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

/** 설정 화면·앱 고르기·위젯·아이콘을 찍는다 */
@RunWith(RobolectricTestRunner::class)
class ScreenShots {
    private val app = RuntimeEnvironment.getApplication()
    /** 고치던 탭은 화면 밖에 남으므로 시험마다 되돌린다 */
    @After fun clean() { homeTab(false); Hub.serviceOn = false }
    private fun homeTab(on: Boolean) = MainActivity::class.java.getDeclaredField("homeTab").apply { isAccessible = true }.setBoolean(null, on)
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
    private fun page(p: Page?, q: String) = start(MainActivity::class.java, "$q-xhdpi", Intent().apply { p?.let { putExtra(MainActivity.PAGE, it.name) } })
    private fun root(a: Activity) = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
    private val all = listOf(null) + Page.entries

    private fun walk(v: View, see: (View) -> Unit) {
        if (v.visibility != View.VISIBLE) return
        see(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), see)
    }
    private fun texts(a: Activity) = ArrayList<TextView>().also { l -> walk(root(a)) { if (it is TextView) l += it } }
    private fun find(a: Activity, s: String) = texts(a).first { it.text.startsWith(s) }
    /** 글을 가진 줄이나 단추를 누른다 */
    private fun tap(a: Activity, s: String) { var v: View = find(a, s); while (!v.isClickable) v = v.parent as View; v.performClick(); idle(300) }
    private fun tapNamed(a: Activity, s: String) { val v = ArrayList<View>(); root(a).findViewsWithText(v, s, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION); v.first().performClick(); idle(300) }
    private fun s(id: Int) = app.getString(id)
    private val dialog get() = ShadowDialog.getLatestDialog() as AlertDialog
    private fun message() = dialog.findViewById<TextView>(android.R.id.message)?.text?.toString()

    @Test fun settings() {
        val shots = listOf("ko-day" to "ko-rKR-$phone-notnight", "ko-night" to "ko-rKR-$phone-night", "en-day" to "en-rUS-$phone-notnight", "ko-inner-day" to "ko-rKR-$inner-notnight", "en-inner-night" to "en-rUS-$inner-night")
        for ((name, q) in shots) for (p in all) { homeTab(false); long(page(p, q), "set-$name-${p?.ordinal?.plus(1) ?: 0}-${p ?: "FIRST"}") }
    }

    /** 다 켜고 여러 가지를 고른 모습 */
    @Test fun settingsDone() {
        Prefs(app).apply {
            style = RingStyle.SNOW; left = SideItem.DAYS_LEFT; right = SideItem.MY_TEXT; longPress = LongPress.APP; longPressApp = "app.punchring"; hiddenApps = setOf("a", "b"); setFit("cover", Fit(-12, 4, 14, 14))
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
        Hub.serviceOn = false
    }

    /** docs/settings.png 의 밑그림. 위쪽 1130 만 잘라 싣는다 */
    @Test fun doc() {
        Prefs(app).wear(PRESETS[2])
        Hub.update { RingState(battery = 68, signal = 3) }
        allOn(page(null, "ko-rKR-$phone-notnight")); long(page(null, "ko-rKR-$phone-notnight"), "doc-settings")
    }

    /** 어느 화면에서도 글이 잘리거나 영어 낱말이 끊기지 않고, 누르는 곳은 모두 48dp 이상이다. 글자를 크게 해도 */
    @Test fun nothingClippedAndEasyToTap() {
        val bad = ArrayList<String>(); val seen = HashSet<String>()
        for (scale in listOf(1f, 1.3f, 1.5f)) for (q in listOf("ko-rKR-$phone-notnight", "en-rUS-$phone-notnight", "ko-rKR-$inner-notnight", "en-rUS-$inner-notnight", "en-rUS-sw360dp-w780dp-h360dp-land-notnight")) for (p in all + Page.SIDES) {
            RuntimeEnvironment.setFontScale(scale)
            Prefs(app).apply { splitHome = true; matchBackdrop = true; left = SideItem.DAYS_LEFT; right = SideItem.MY_TEXT; appColors = mapOf("app.punchring" to 1); longPress = LongPress.APP; cardPlace = CardPlace.BOTTOM; dayDate = 20_819 }
            if (p == Page.SIDES && !seen.add("$scale$q")) Prefs(app).apply { left = SideItem.CONNECTION_ICON; right = SideItem.STATUS_ICONS }   // 두 번째에는 이름이 긴 것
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
            R.string.set_show_ring to "enabled", R.string.set_signal to "dots", R.string.set_split to "split_home", R.string.set_backdrop to "match_backdrop",
            R.string.set_bar_on to "bar", R.string.set_bar_music to "bar_music", R.string.set_bar_wave to "bar_wave", R.string.set_bar_notice to "bar_notice", R.string.set_bar_charging to "bar_charging", R.string.set_bar_recording to "bar_recording",
            R.string.set_gauge to "gauge", R.string.set_mode to "mode_blip", R.string.set_privacy to "privacy",
            R.string.set_timer_ring to "timer_ring", R.string.set_timer_sound to "timer_sound", R.string.set_timer_vibrate to "timer_vibrate", R.string.set_timer_flash to "timer_flash",
            R.string.set_finance to "hide_finance", R.string.set_landscape to "hide_landscape", R.string.set_upside_down to "hide_upside_down", R.string.set_burn to "anti_burn", R.string.set_night to "dim_night",
        ).mapKeys { s(it.key) }
        val sp = Prefs(app).sp
        val seen = HashSet<String>()
        for (p in all) for (v in texts(page(p, "ko-rKR-$phone-notnight")).filterIsInstance<Switch>()) {
            val name = v.text.toString().substringBefore('\n'); val key = keys[name]
            assertNotNull("모르는 스위치 $name", key); seen += key!!
            val was = v.isChecked; val before = sp.all
            v.performClick(); idle()
            assertEquals(name, !was, sp.getBoolean(key, was)); assertEquals(name, setOf(key), (before.keys + sp.all.keys).filter { before[it] != sp.all[it] && (it == key || !it.endsWith("_home")) }.toSet())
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
    }

    @Test fun stylesPresetsAndPlace() {
        val a = page(null, "ko-rKR-$phone-notnight")
        tapNamed(a, s(R.string.ring_style_wave)); assertEquals(RingStyle.WAVE, Prefs(app).style)
        tapNamed(a, s(PRESETS.last().label))
        PRESETS.last().let { p -> Prefs(app).apply { assertEquals(p.style, style); assertEquals(p.ringColor, ringColor); assertEquals(p.left, left); assertEquals(p.right, right) } }
        tapNamed(page(Page.PLACE, "ko-rKR-$phone-notnight"), "좌우 오른쪽으로"); assertEquals(1, Prefs(app).fit("cover").dx)
        tapNamed(page(Page.COLOR, "ko-rKR-$phone-notnight"), "보라"); assertEquals(0xFFA678FF.toInt(), Prefs(app).ringColor)
    }

    /** 미리보기는 폰에서 보일 옆 글을 다 보여 준다. 글이 길거나 커도 칸 끝에 안 닿는다 */
    @Test @org.robolectric.annotation.Config(shadows = [RealTextUtils::class]) fun stageFits() {
        RuntimeEnvironment.setQualifiers("ko-rKR-$phone-notnight-xhdpi")
        val stage = StageView(app)
        for (size in listOf(9, 13, 20)) for ((n, text) in listOf("가족 여행", "여름휴가", "아주 길게 쓴 날짜 이름").withIndex()) {
            Prefs(app).apply { left = SideItem.DAYS_LEFT; right = SideItem.MY_TEXT; dayDate = java.time.LocalDate.now().toEpochDay().toInt() + 5; dayName = text; myText = text; textSize = size }
            stage.show(RingState(battery = 68, signal = 3), Prefs(app), Fit(0, 0, 6, 9), 48f)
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

    /** 옆 글자 고르기, 셀 날짜, 직접 쓴 글, 크기와 굵기 */
    @Test fun sideTexts() {
        val a = page(Page.SIDES, "ko-rKR-$phone-notnight")
        fun choose(row: Int, item: SideItem) { tap(a, s(row)); dialog.listView.let { it.performItemClick(it, item.ordinal, item.ordinal.toLong()) }; idle() }
        tap(a, s(R.string.set_left)); draw(dialog.window!!.decorView, 680, 1400, "set-dialog-side")
        dialog.listView.let { it.performItemClick(it, SideItem.CLOCK.ordinal, 1) }; idle(); assertEquals(SideItem.CLOCK, Prefs(app).left)
        tap(a, s(R.string.set_left)); dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick(); idle(); assertEquals(SideItem.EMPTY, Prefs(app).left)
        assertTrue(texts(a).none { it.text == s(R.string.set_day) || it.text == s(R.string.set_my_text) })
        choose(R.string.set_left, SideItem.DAYS_LEFT); choose(R.string.set_right, SideItem.MY_TEXT)
        tap(a, s(R.string.set_day)); (ShadowDialog.getLatestDialog() as DatePickerDialog).let { draw(it.window!!.decorView, 720, 1200, "set-dialog-date"); it.updateDate(2027, 0, 1); it.getButton(AlertDialog.BUTTON_POSITIVE).performClick() }; idle()
        assertEquals(java.time.LocalDate.of(2027, 1, 1).toEpochDay().toInt(), Prefs(app).dayDate)
        type(a, R.string.set_day_name, " 여행 "); assertEquals("여행", Prefs(app).dayName)
        type(a, R.string.set_my_text, "힘내자"); assertEquals("힘내자", Prefs(app).myText)
        tapNamed(a, "크기 크게"); assertEquals(14, Prefs(app).textSize)
        tapNamed(a, "굵기 얇게"); assertEquals(500, Prefs(app).textWeight)
    }
    @Test fun nightDate() {
        Prefs(app).left = SideItem.DAYS_LEFT
        tap(page(Page.SIDES, "ko-rKR-$phone-night"), s(R.string.set_day)); draw(dialog.window!!.decorView, 720, 1200, "set-dialog-date-night")
    }
    private fun type(a: Activity, row: Int, what: String) {
        tap(a, s(row)); draw(dialog.window!!.decorView, 680, 500, "set-dialog-type")
        var f: EditText? = null; walk(dialog.window!!.decorView) { if (it is EditText) f = it }
        f!!.setText(what); dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle()
    }

    @Test fun pressAndTimer() {
        val a = page(Page.PRESS, "ko-rKR-$phone-notnight")
        for (e in LongPress.entries) { tap(a, s(e.label)); assertEquals(e, Prefs(app).longPress) }
        fun typeTime(what: String) { tapNamed(a, s(R.string.set_timer_length)); var f: EditText? = null; walk(dialog.window!!.decorView) { if (it is EditText) f = it }; f!!.setText(what); dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle() }
        typeTime("90"); assertEquals(90, Prefs(app).timerMinutes); typeTime("9999"); assertEquals(1440, Prefs(app).timerMinutes); typeTime(""); assertEquals(1440, Prefs(app).timerMinutes); typeTime("0"); assertEquals(1, Prefs(app).timerMinutes)
        tapNamed(a, "타이머 1분 늘리기"); assertEquals(2, Prefs(app).timerMinutes)
        tap(a, s(R.string.set_timer_start)); assertEquals(120_000L, TimerCenter.current(app)!!.totalMs)
        tap(a, s(R.string.set_timer_stop)); assertNull(TimerCenter.current(app)); find(a, s(R.string.set_timer_start))
    }

    @Test fun barLooks() {
        val a = page(Page.TELL, "ko-rKR-$phone-notnight")
        tap(a, s(R.string.set_bar_shape)); dialog.listView.let { it.performItemClick(it, 2, 2) }; idle(); assertEquals(BarShape.BARE, Prefs(app).barShape)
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
            assertEquals(SideItem.EMPTY, left); assertEquals(SideItem.BATTERY, right)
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
