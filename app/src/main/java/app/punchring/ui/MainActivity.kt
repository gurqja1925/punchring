package app.punchring.ui

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast
import app.punchring.R
import app.punchring.core.CutoutLocator
import app.punchring.core.SettingsFile
import app.punchring.core.StatusIcons
import app.punchring.core.TimerCenter
import app.punchring.core.batteryUnlimited
import app.punchring.model.BarShape
import app.punchring.model.CardPlace
import app.punchring.model.Fit
import app.punchring.model.Hub
import app.punchring.model.Live
import app.punchring.model.LongPress
import app.punchring.model.PRESETS
import app.punchring.model.Prefs
import app.punchring.model.Preset
import app.punchring.model.RingState
import app.punchring.model.RingStyle
import app.punchring.model.SideItem
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.concurrent.thread
import kotlin.reflect.KMutableProperty1

/** 첫 화면의 갈래 목록. [sub] 은 안에 든 것 */
enum class Page(val title: Int, val sub: Int) {
    PLACE(R.string.set_place, R.string.set_place_sub), COLOR(R.string.set_color, R.string.set_color_sub), SIDES(R.string.set_sides, R.string.set_sides_sub),
    TELL(R.string.set_tell, R.string.set_tell_sub), PRESS(R.string.set_press, R.string.set_press_sub), HIDE(R.string.set_hide, R.string.set_hide_sub),
    ICONS(R.string.set_icons, R.string.set_icons_sub), WIDGETS(R.string.set_widgets, R.string.set_widgets_sub),
    APP(R.string.set_app, R.string.set_app_sub), HELP(R.string.set_help, R.string.set_help_sub),
}

/**
 * 설정 화면. 인텐트에 [PAGE] 가 없으면 첫 화면, 있으면 그 갈래를 그린다(뒤로 가기와 회전은 시스템이 해 준다).
 * 폰은 한 줄로, 펼친 폴드는 두 줄로 놓는다.
 */
class MainActivity : SettingsParts() {
    /** 홈 탭을 보고 있으면 홈용 값, 아니면 앱용 값. 홈과 앱을 따로 안 쓰면 둘이 같다 */
    private val prefs get() = if (homeTab) atHome else inApps
    private lateinit var atHome: Prefs
    private lateinit var inApps: Prefs
    private var stage: StageView? = null
    private var colorTab = 0
    private var timer: Live.Timer? = null
    private val wide get() = resources.configuration.screenWidthDp >= 600

    private val onPrefs = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }
    private val hub = object : Hub.Listener {
        override fun onState(state: RingState) { if (state.timer != timer) { timer = state.timer; refresh() } else showStage() }
    }

    /** 서비스가 꺼져 있을 때 미리보기에 쓰는 값 */
    private val sample by lazy {
        RingState(
            battery = 72, signal = 3, netLabel = "Wi-Fi", tempC = 31f, bytesPerSec = 1_200_000, nextAlarmAt = System.currentTimeMillis() + 8 * 3_600_000,
            noticeCount = 3, carrier = getString(R.string.side_carrier), vpn = true,
        )
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        atHome = Prefs(this, true); inApps = Prefs(this)
        colorTab = saved?.getInt("color") ?: 0
        val page = Page.entries.firstOrNull { it.name == intent.getStringExtra(PAGE) }
        if (page != null) title = getString(page.title)
        val root = LinearLayout(this).apply { setBackgroundColor(getColor(R.color.bg)) }
        val (first, second) = halves(page)
        val head: LinearLayout.() -> Unit = { if (page == null) header() else titleBar(getString(page.title)); first() }
        if (wide) {
            root.addView(column(R.id.scroll_main, head), LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            root.addView(column(R.id.scroll_side) { second() }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        } else {
            root.addView(column(R.id.scroll_main) { head(); second() }, LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        root.setOnApplyWindowInsetsListener { v, i ->
            val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            // 위는 비워 두어 상단바와 진짜 링이 잘 보이게, 아래는 하단바 밑까지 흐르게
            v.setPadding(s.left, s.top, s.right, 0)
            for (k in 0 until root.childCount) (root.getChildAt(k) as ScrollView).getChildAt(0).let { it.setPadding(0, 0, 0, s.bottom + dp(32)) }
            WindowInsets.CONSUMED
        }
        setContentView(root)
    }

    /** 화면마다 앞쪽과 뒤쪽. 넓으면 왼쪽·오른쪽 줄, 좁으면 위에서 아래로 */
    private fun halves(page: Page?): Pair<LinearLayout.() -> Unit, LinearLayout.() -> Unit> = when (page) {
        null -> Pair({ setup(); stage(); presets(); styles() }, { menu() })
        Page.PLACE -> Pair({ stage(); placeNote() }, { place() })
        Page.COLOR -> Pair({ stage(); color() }, { appColors(); backdrop() })
        Page.SIDES -> Pair({ stage(); sides() }, { letters() })
        Page.TELL -> Pair({ bar() }, { signals() })
        Page.PRESS -> Pair({ press() }, { timer() })
        Page.HIDE -> Pair({ hide() }, { protect() })
        Page.ICONS -> if (StatusIcons.allowed(this)) Pair({ icons() }, { iconsUndo() }) else Pair({ quickStar() }, { iconsLocked() })
        Page.WIDGETS -> Pair({ widgets() }, { widgetTips() })
        Page.APP -> Pair({ language(); files() }, { battery() })
        Page.HELP -> Pair({ helpRead(); helpTouch() }, { helpFix() })
    }

    override fun onStart() {
        super.onStart()
        inApps.sp.registerOnSharedPreferenceChangeListener(onPrefs)
        Hub.add(hub)
    }

    override fun onResume() { super.onResume(); refresh() }   // 시스템 설정에서 돌아왔을 때 켜짐 표시를 맞춘다

    override fun onStop() {
        super.onStop()
        inApps.sp.unregisterOnSharedPreferenceChangeListener(onPrefs)
        Hub.remove(hub)
        RingWidget.refresh(this)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("color", colorTab) }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        refresh()
        // 두 번 거절하면 물음 창이 더 안 뜬다. 그때는 앱 정보로 보낸다.
        val blocked = names.indices.any { results.getOrNull(it) == PackageManager.PERMISSION_DENIED && !shouldShowRequestPermissionRationale(names[it]) }
        if (blocked && results.isNotEmpty()) openAppInfo()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        if (result != RESULT_OK || data == null) return
        when (code) {
            APP_COLOR -> data.getStringExtra(AppPickerActivity.PKG)?.let { pkg ->
                if (pkg !in prefs.appColors) prefs.appColors += pkg to prefs.ringColor
                palette(pkg)
            }
            SAVE -> data.data?.let(::save)
            LOAD -> data.data?.let(::load)
        }
    }

    private fun refresh() { binders.forEach { it() }; showStage() }

    private fun showStage() {
        val stage = stage ?: return
        // 앱별 색과 배경 색은 빼고, 고르고 있는 색 그대로 보여 준다
        var s = (if (Hub.serviceOn) Hub.state else sample).copy(frontApp = "", backdrop = 0)
        if (!Hub.serviceOn && SideItem.TIMER_LEFT in listOf(prefs.left, prefs.right)) s = s.copy(timer = Live.Timer(endsAt = 0, totalMs = 180_000, pausedLeft = 150_000))
        if (colorTab == 1) s = s.copy(charging = true, chargeWatts = 25f, minutesToFull = 42)
        if (colorTab == 2) s = s.copy(charging = false, battery = 12)
        if (colorTab == 0 || colorTab == 3) s = s.copy(charging = s.charging && Hub.serviceOn && colorTab == 3)
        stage.show(s, prefs, prefs.fit(Prefs.screenOf(this)), CutoutLocator.find(this)?.diameter ?: dp(24).toFloat())
    }

    // ── 첫 화면 ───────────────────────────────────────────

    private fun LinearLayout.header() {
        val on = Switch(context).styled(getString(R.string.set_show_ring), null)
        on.setOnClickListener { prefs.enabled = on.isChecked }
        binders += { on.isChecked = prefs.enabled }
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text(getString(R.string.app_name), 26f, ink, true).apply { isAccessibilityHeading = true }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(on)
        }, box(top = 8, side = 20))
    }

    /** 켜는 순서. 다 켜지면 한 줄로 줄어든다. */
    private fun LinearLayout.setup() {
        val done = text(getString(R.string.set_setup_done), 14f, getColor(R.color.done), true).apply {
            setCompoundDrawablesRelative(icon(R.drawable.ic_check, getColor(R.color.done), 20), null, null, null)
            compoundDrawablePadding = dp(6)
            gravity = Gravity.CENTER_VERTICAL
        }
        addView(done, box(top = 2, side = 20))
        val panel = group(top = 8) {
            addView(text(getString(R.string.set_setup), 18f, ink, true), box(top = 12, side = 16))
            step(1, R.string.set_accessibility, R.string.set_accessibility_why, ::accessibilityOn) { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            step(2, R.string.set_notices, R.string.set_notices_why, ::noticeOn) { openNoticeAccess() }
            step(3, R.string.set_permissions, R.string.set_permissions_why, ::permissionsOn) { requestPermissions(PERMISSIONS, 1) }
            link(getString(R.string.set_denied), getString(R.string.set_denied_sub)) { openAppInfo() }
        }
        binders += {
            val all = accessibilityOn() && noticeOn() && permissionsOn()
            done.visibility = if (all) View.VISIBLE else View.GONE
            panel.visibility = if (all) View.GONE else View.VISIBLE
        }
    }

    private fun LinearLayout.step(n: Int, title: Int, why: Int, on: () -> Boolean, go: () -> Unit) {
        val row = LinearLayout(context)
        val mark = text("$n", 14f, getColor(R.color.on_fill), true).apply { gravity = Gravity.CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO; setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f) }   // 동그라미 안에 들게
        val name = text("", 16f, ink, true)
        val info = text(getString(why), 14f, ink2).apply { setLineSpacing(0f, 1.15f) }
        val go = button(title) { go() }.apply { text = getString(R.string.set_turn_on, getString(title)) }
        val before = listOf(::accessibilityOn, ::noticeOn, ::permissionsOn).take(n - 1)
        row.addView(mark, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(12) })
        row.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(name, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2) })
            addView(info, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
            addView(go, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(row, box(top = 14, side = 16))
        binders += {
            val ok = on()
            info.visibility = if (ok) View.GONE else View.VISIBLE
            go.visibility = info.visibility
            // 지금 할 차례만 진한 단추
            val turn = before.all { it() }
            go.background = ripple(getColor(if (turn) R.color.fill else R.color.field), 24)
            go.setTextColor(getColor(if (turn) R.color.on_fill else R.color.ink))
            name.text = getString(title).let { if (ok) getString(R.string.set_is_on, it) else it }
            name.setTextColor(if (ok) getColor(R.color.done) else ink)
            mark.text = if (ok) "" else "$n"
            mark.background = if (ok) icon(R.drawable.ic_check, getColor(R.color.done), 26) else round(getColor(R.color.fill), 13)
        }
    }

    /** 미리보기. 화면을 내려도 위에 붙어 따라온다. 홈과 앱을 따로 쓰면 어느 쪽을 고치는지 고르는 탭이 붙는다. */
    private fun LinearLayout.stage() {
        val strip = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.bg))
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(StageView(context).also { stage = it }, LinearLayout.LayoutParams(MATCH_PARENT, dp(116)))
            val tabs = segments(listOf(R.string.set_apps, R.string.set_home), { if (homeTab) 1 else 0 }, side = 0) { homeTab = it == 1; refresh() }
            binders += { tabs.visibility = if (prefs.splitHome) View.VISIBLE else View.GONE }
            translationZ = 1f
            outlineProvider = null
        }
        addView(strip, box(top = 4, side = 0))
        if (resources.configuration.screenHeightDp < 480) return   // 눕힌 폰에서는 붙여 두면 볼 자리가 안 남는다
        (parent as ScrollView).setOnScrollChangeListener { _, _, y, _, _ -> strip.translationY = (y - strip.top).coerceAtLeast(0).toFloat() }
        strip.addOnLayoutChangeListener { _, _, top, _, _, _, _, _, _ -> strip.translationY = ((parent as ScrollView).scrollY - top).coerceAtLeast(0).toFloat() }
    }

    private fun LinearLayout.presets() {
        heading(R.string.set_presets)
        val row = LinearLayout(context).apply { setPadding(dp(12), 0, dp(12), 0) }
        PRESETS.forEach { p ->
            val on = { prefs.style == p.style && prefs.ringColor == p.ringColor && prefs.left == p.left && prefs.right == p.right }
            val sides = listOf(p.left, p.right).filter { it != SideItem.EMPTY }.joinToString { getString(it.label) }
            row.addView(tile(p.label, dp(112 * big), on, sides) { prefs.wear(p) }.apply {
                (getChildAt(0) as FrameLayout).addView(ring().apply { look = RingLook(p.style, p.ringColor, dp(30).toFloat(), dp(5).toFloat(), 0.72f, true, 3) })
            })
        }
        addView(sideways(R.id.scroll_presets, row), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun ring() = RingView(this).apply {
        lively = false
        addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> center(v.width / 2f, v.height / 2f) }
    }

    private fun LinearLayout.styles() {
        heading(R.string.set_style)
        val rings = ArrayList<RingView>()
        fun one(style: RingStyle, width: Int): View {
            val ring = ring().also { rings += it }
            binders += { ring.look = RingLook(style, prefs.ringColor, dp(30).toFloat(), dp(5).toFloat(), 0.72f, prefs.showSignal, 3) }
            return tile(style.label, width, { prefs.style == style }) { prefs.style = style }.apply { (getChildAt(0) as FrameLayout).addView(ring) }
        }
        group {
            val w = resources.configuration.screenWidthDp
            if (wide) {   // 넓으면 모두 펼쳐 놓는다
                val across = ((w / 2 - 48) / (76 * big)).toInt().coerceAtLeast(2)
                RingStyle.entries.chunked(across).forEach { some ->
                    val row = LinearLayout(context)
                    some.forEach { row.addView(one(it, dp((w / 2 - 48f) / across))) }
                    addView(row, box(top = 6, side = 8))
                }
            } else {      // 좁으면 두 줄로 놓고 옆으로 민다. 넷 반이 보여서 더 있는 줄 안다
                val each = dp((w - 40) / 4.5f * big)
                val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(6), dp(8), 0) }
                for (n in 0..1) rows.addView(LinearLayout(context).apply { RingStyle.entries.filter { it.ordinal % 2 == n }.forEach { addView(one(it, each)) } })
                val scroll = sideways(R.id.scroll_styles, rows)
                addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                // 고른 모양이 가려져 있으면 보이게
                scroll.post { (prefs.style.ordinal / 2 * each).let { if (it + each > scroll.width && scroll.scrollX == 0) scroll.scrollTo(it - dp(24), 0) } }
            }
            toggle(R.string.set_signal, R.string.set_signal_sub, Prefs::showSignal)
            toggle(R.string.set_split, R.string.set_split_sub, Prefs::splitHome)
        }
        // 화면에 보이는 것만 움직인다
        val seen = Rect()
        fun wake() { val on = !Hub.state.powerSave; rings.forEach { it.lively = on && it.getLocalVisibleRect(seen) } }
        viewTreeObserver.addOnScrollChangedListener(::wake)
        viewTreeObserver.addOnGlobalLayoutListener(::wake)
    }

    /** 글자를 키우면 그림 칸도 넓혀 이름이 안 끊기게 */
    private val big get() = resources.configuration.fontScale.coerceAtLeast(1f)

    /** 그림 칸 하나: 어두운 바탕(첫 아이, 비어 있다)과 이름 */
    private fun tile(label: Int, width: Int, on: () -> Boolean, sub: String = "", pick: () -> Unit) = LinearLayout(this).apply {
        layoutParams = LinearLayout.LayoutParams(width, WRAP_CONTENT)
        val name = text(getString(label), 13f, ink, true).apply { gravity = Gravity.CENTER; maxLines = 2 }
        // 칸보다 긴 낱말은 끊지 않고 줄인다
        val widest = name.text.split(' ').maxOf { name.paint.measureText(it) }
        if (widest > width - dp(6)) name.setTextSize(TypedValue.COMPLEX_UNIT_PX, name.textSize * (width - dp(6)) / widest)
        val face = FrameLayout(context)
        orientation = LinearLayout.VERTICAL
        setPadding(dp(2), dp(4), dp(2), dp(6))
        addView(face, LinearLayout.LayoutParams(MATCH_PARENT, dp(64)))
        addView(name, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
        if (sub.isNotEmpty()) addView(text(sub, 12f, ink2).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        contentDescription = listOf(getString(label), sub).filter { it.isNotEmpty() }.joinToString()
        accessibilityClassName("android.widget.RadioButton")
        background = ripple(null, 18)
        setOnClickListener { pick() }
        binders += {
            val picked = on()
            isSelected = picked
            name.typeface = if (picked) SEMIBOLD else Typeface.DEFAULT
            name.setTextColor(if (picked) ink else ink2)
            face.background = choice(getColor(R.color.stage), 16, picked)
        }
    }

    private fun sideways(id: Int, row: View) = HorizontalScrollView(this).apply {
        this.id = id
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(20))
        addView(row)
    }

    private fun LinearLayout.menu() {
        for ((title, pages) in listOf(R.string.set_menu_look to Page.entries.take(3), R.string.set_menu_work to Page.entries.drop(3).take(3), R.string.set_menu_phone to Page.entries.drop(6))) {
            heading(title)
            group { pages.forEach { p -> link(getString(p.title), getString(p.sub)) { startActivity(Intent(context, MainActivity::class.java).putExtra(PAGE, p.name)) } } }
        }
    }

    // ── 위치와 크기 ────────────────────────────────────────

    private val onMain get() = Prefs.screenOf(this) == "main"

    private fun LinearLayout.placeNote() {
        val note = note("", top = 8, bottom = 0)
        binders += {
            note.text = getString(if (onMain) R.string.set_place_other_cover else R.string.set_place_other_main) + " " + getString(when {
                !accessibilityOn() -> R.string.set_place_off
                prefs.splitHome && homeTab -> R.string.set_place_home   // 이 화면도 앱이라 홈용 값은 진짜 링에 안 나타난다
                else -> R.string.set_place_live
            })
        }
    }

    private fun LinearLayout.place() {
        heading(if (onMain) R.string.set_place_main else R.string.set_place_cover)
        group {
            val screen = Prefs.screenOf(context)
            // 구멍을 못 찾은 화면에서는 어디로든 옮길 수 있어야 한다
            val found = CutoutLocator.find(context) != null
            val m = resources.displayMetrics
            val rx = if (found) 60 else m.widthPixels / 2
            val ry = if (found) 60 else 200
            fun fit() = prefs.fit(screen)
            fun save(f: Fit) = prefs.setFit(screen, f)
            slider(R.string.set_x, -rx..rx, R.string.set_x_less, R.string.set_x_more, { fit().dx }, { save(fit().copy(dx = it)) }, ::signed)
            slider(R.string.set_y, -ry..ry, R.string.set_y_less, R.string.set_y_more, { fit().dy }, { save(fit().copy(dy = it)) }, ::signed)
            slider(R.string.set_grow, -30..80, R.string.set_smaller, R.string.set_bigger, { fit().grow }, { save(fit().copy(grow = it)) }, ::signed)
            slider(R.string.set_thick, 2..30, R.string.set_thinner, R.string.set_thicker, { fit().thick }, { save(fit().copy(thick = it)) }) { "$it" }
            addView(button(R.string.set_reset, strong = false) { prefs.resetFit(screen) }, box(top = 8, bottom = 14, width = WRAP_CONTENT))
        }
    }

    // ── 색 ───────────────────────────────────────────────

    private fun LinearLayout.color() {
        group(top = 8) {
            val colors = listOf(Prefs::ringColor, Prefs::chargeColor, Prefs::lowColor, Prefs::textColor)
            segments(listOf(R.string.set_ring, R.string.set_charging, R.string.set_low, R.string.set_text), { colorTab }) { colorTab = it; refresh() }
            binders += swatches({ colors[colorTab].get(prefs) }) { colors[colorTab].set(prefs, it) }
            val note = note(getString(R.string.set_backdrop_wins), top = 8, bottom = 0)
            binders += { note.visibility = if (colorTab == 0 && prefs.matchBackdrop) View.VISIBLE else View.GONE }
            addView(View(context), LinearLayout.LayoutParams(0, dp(12)))
        }
    }

    private fun LinearLayout.appColors() {
        heading(R.string.set_app_colors)
        group {
            note(getString(R.string.set_app_colors_note), bottom = 6)
            val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            addView(list)
            var shown: Map<String, Int>? = null
            binders += {
                val now = prefs.appColors
                if (now != shown) {
                    shown = now
                    list.removeAllViews()
                    now.entries.map { Triple(it.key, appName(it.key) ?: it.key, it.value) }.sortedBy { it.second }.forEach { (pkg, name, c) -> list.appColor(pkg, name, c) }
                }
            }
            link(getString(R.string.set_app_colors_add), null) { pickApps(AppPickerActivity.PICK, APP_COLOR) }
        }
    }

    private fun LinearLayout.appColor(pkg: String, name: String, color: Int) = addView(LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(16), dp(8), dp(4), dp(8))
            background = ripple(null, 0)
            accessibilityClassName("android.widget.Button")
            contentDescription = listOfNotNull(name, SWATCHES.find { it.second == color }?.let { getString(it.first) }).joinToString()
            setOnClickListener { palette(pkg) }
            addView(ImageView(context).apply { setImageDrawable(runCatching { packageManager.getApplicationIcon(pkg) }.getOrDefault(packageManager.defaultActivityIcon)) }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(14) })
            addView(text(name, 16f, ink).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(View(context).apply { background = swatch(color, false) }, LinearLayout.LayoutParams(dp(40), dp(40)))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(iconButton(R.drawable.ic_delete, getString(R.string.set_app_colors_remove, name), null) { prefs.appColors -= pkg }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(6) })
    })

    private fun palette(pkg: String) {
        lateinit var dialog: AlertDialog
        val dots = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(12), 0, 0) }
        dots.swatches({ prefs.appColors[pkg] ?: 0 }) { prefs.appColors += pkg to it; dialog.dismiss() }()
        dialog = AlertDialog.Builder(this).setTitle(appName(pkg) ?: pkg).setView(dots).setNegativeButton(R.string.set_close, null).show()
    }

    private fun LinearLayout.backdrop() {
        group(top = 26) { toggle(R.string.set_backdrop, R.string.set_backdrop_sub, Prefs::matchBackdrop) }
    }

    // ── 링 옆 글자 ─────────────────────────────────────────

    private fun LinearLayout.sides() {
        group(top = 8) {
            val items = SideItem.entries - SideItem.EMPTY
            choose(R.string.set_left, items, { it.label }, { prefs.left }, clear = SideItem.EMPTY) { prefs.left = it }
            choose(R.string.set_right, items, { it.label }, { prefs.right }, clear = SideItem.EMPTY) { prefs.right = it }
            fun only(item: SideItem, vararg rows: View) { binders += { rows.forEach { it.visibility = if (item == prefs.left || item == prefs.right) View.VISIBLE else View.GONE } } }
            only(
                SideItem.DAYS_LEFT,
                link(getString(R.string.set_day), null, { if (prefs.dayDate == 0) getString(R.string.set_pick) else LocalDate.ofEpochDay(prefs.dayDate.toLong()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) }) {
                    val at = if (prefs.dayDate == 0) LocalDate.now() else LocalDate.ofEpochDay(prefs.dayDate.toLong())
                    DatePickerDialog(context, R.style.App_Dialog, { _, y, m, d -> prefs.dayDate = LocalDate.of(y, m + 1, d).toEpochDay().toInt() }, at.year, at.monthValue - 1, at.dayOfMonth).run { show(); window!!.decorView.clipToOutline = true }   // 머리띠도 둥근 모서리 안으로
                },
                link(getString(R.string.set_day_name), null, { prefs.dayName.ifEmpty { getString(R.string.set_none) } }) {
                    ask(R.string.set_day_name, prefs.dayName, R.string.set_day_name_hint, Prefs.DAY_NAME_MAX) { prefs.dayName = it }
                },
            )
            only(SideItem.MY_TEXT, link(getString(R.string.set_my_text), null, { prefs.myText.ifEmpty { getString(R.string.set_write) } }) {
                ask(R.string.set_my_text, prefs.myText, null, Prefs.MY_TEXT_MAX) { prefs.myText = it }
            })
            note(getString(R.string.set_sides_note), top = 2)
        }
    }

    private fun LinearLayout.letters() {
        heading(R.string.set_letters)
        group {
            slider(R.string.set_text_size, 9..20, R.string.set_smaller, R.string.set_bigger, { prefs.textSize }, { prefs.textSize = it }) { "$it" }
            slider(R.string.set_text_weight, 1..9, R.string.set_thinner, R.string.set_thicker, { prefs.textWeight / 100 }, { prefs.textWeight = it * 100 }) { "$it" }
            addView(View(context), LinearLayout.LayoutParams(0, dp(10)))
        }
    }

    // ── 알려 주기 ─────────────────────────────────────────

    private fun LinearLayout.bar() {
        heading(R.string.set_bar)
        group {
            toggle(R.string.set_bar_on, R.string.set_bar_on_sub, Prefs::bar)
            val parts = listOf(
                toggle(R.string.set_bar_music, null, Prefs::barMusic),
                toggle(R.string.set_bar_wave, R.string.set_bar_wave_sub, Prefs::barWave),
                toggle(R.string.set_bar_notice, null, Prefs::barNotice),
                link(getString(R.string.set_muted), null, { count(prefs.mutedApps.size) }) { pickApps(AppPickerActivity.MUTED) },
                toggle(R.string.set_bar_charging, null, Prefs::barCharging),
                toggle(R.string.set_bar_recording, R.string.set_bar_recording_sub, Prefs::barRecording),
                silent(),
                choose(R.string.set_bar_shape, BarShape.entries, { it.label }, { prefs.barShape }) { prefs.barShape = it },
                choose(R.string.set_card_place, CardPlace.entries, { it.label }, { prefs.cardPlace }) { prefs.cardPlace = it },
            )
            binders += { parts.forEach { it.isEnabled = prefs.bar; it.alpha = if (prefs.bar) 1f else 0.45f } }
        }
    }

    private fun LinearLayout.signals() {
        heading(R.string.set_signals)
        group {
            toggle(R.string.set_gauge, R.string.set_gauge_sub, Prefs::gauge)
            toggle(R.string.set_mode, R.string.set_mode_sub, Prefs::modeBlip)
            toggle(R.string.set_privacy, R.string.set_privacy_sub, Prefs::privacyColor)
        }
    }

    // ── 길게 누르기와 타이머 ────────────────────────────────

    private fun LinearLayout.press() {
        heading(R.string.set_press_what)
        group {
            options(LongPress.entries, { it.label }, {
                when (it) {
                    LongPress.TIMER -> R.string.set_press_timer_sub
                    LongPress.NOTICES -> R.string.set_press_notices_sub
                    LongPress.REDRAW -> R.string.set_press_redraw_sub
                    else -> null
                }
            }, { prefs.longPress }) { prefs.longPress = it }
            val app = link(getString(R.string.set_press_app), null, { appName(prefs.longPressApp) ?: getString(R.string.set_pick) }) { pickApps(AppPickerActivity.LAUNCH) }
            binders += { app.visibility = if (prefs.longPress == LongPress.APP) View.VISIBLE else View.GONE }
        }
    }

    private fun LinearLayout.timer() {
        heading(R.string.set_timer)
        group {
            val minutes = 1..24 * 60
            val time = button(R.string.set_timer_length, strong = false) {
                ask(R.string.set_timer_length, "${prefs.timerMinutes}", null, 4, number = true) { s -> s.toIntOrNull()?.let { prefs.timerMinutes = it.coerceIn(minutes) } }
            }.apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f); background = ripple(null, 24); setPadding(0, 0, 0, 0) }
            binders += {
                time.text = getString(R.string.set_minutes, prefs.timerMinutes)
                time.contentDescription = "${getString(R.string.set_timer_length)}, ${time.text}"
            }
            note(getString(R.string.set_timer_note), bottom = 2)
            nudges(getString(R.string.set_timer), time, minutes, R.string.set_shorter, R.string.set_longer, { prefs.timerMinutes }) { prefs.timerMinutes = it }
            fun running() = Hub.state.timer != null || TimerCenter.current(context) != null
            val go = button(R.string.set_timer_start) { if (running()) TimerCenter.cancel(context) else TimerCenter.start(context, prefs.timerMinutes); refresh() }
            binders += { go.setText(if (running()) R.string.set_timer_stop else R.string.set_timer_start) }
            addView(go, box(top = 8, bottom = 8))
            toggle(R.string.set_timer_ring, R.string.set_timer_ring_sub, Prefs::timerRing)
        }
        heading(R.string.set_timer_end)
        group {
            toggle(R.string.set_timer_sound, R.string.set_timer_sound_sub, Prefs::timerSound)
            toggle(R.string.set_timer_vibrate, null, Prefs::timerVibrate)
            toggle(R.string.set_timer_flash, null, Prefs::timerFlash)
            note(getString(R.string.set_timer_end_note), top = 2)
        }
    }

    // ── 숨기기와 화면 보호 ──────────────────────────────────

    private fun LinearLayout.hide() {
        heading(R.string.set_hide_when)
        group {
            toggle(R.string.set_finance, R.string.set_finance_sub, Prefs::hideFinance)
            link(getString(R.string.set_finance_warn), getString(R.string.set_finance_warn_sub)) { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            toggle(R.string.set_landscape, R.string.set_landscape_sub, Prefs::hideLandscape)
            toggle(R.string.set_upside_down, R.string.set_upside_down_sub, Prefs::hideUpsideDown)
            link(getString(R.string.set_hidden_apps), null, { count(prefs.hiddenApps.size) }) { pickApps(AppPickerActivity.HIDDEN) }
        }
    }

    private fun LinearLayout.protect() {
        heading(R.string.set_protect)
        group {
            toggle(R.string.set_burn, R.string.set_burn_sub, Prefs::antiBurn)
            toggle(R.string.set_night, R.string.set_night_sub, Prefs::dimNight)
        }
    }

    // ── 상단바 아이콘 ──────────────────────────────────────

    private fun LinearLayout.icons() {
        heading(R.string.set_icons_shown)
        group {
            var now = StatusIcons.list(context)
            binders += { now = StatusIcons.list(context) }
            now.forEach { i ->
                toggle(getString(i.label), null, { now.none { it.slot == i.slot && it.hidden } }) { shown -> StatusIcons.setHidden(context, i.slot, !shown); refresh() }
            }
        }
    }

    private fun LinearLayout.iconsUndo() {
        heading(R.string.set_icons_undo)
        group {
            note(getString(R.string.set_icons_undo_note), bottom = 10)
            addView(button(R.string.set_icons_restore, strong = false) { StatusIcons.restore(context); refresh() }, box(bottom = 14, width = WRAP_CONTENT))
        }
    }

    private fun LinearLayout.quickStar() {
        heading(R.string.set_quickstar)
        group {
            if (Build.MANUFACTURER.equals("samsung", true)) link(getString(R.string.set_quickstar_open), getString(R.string.set_quickstar_note)) { open(Intent(Intent.ACTION_VIEW, Uri.parse("samsungapps://ProductDetail/com.samsung.android.goodlock"))) }
            else note(getString(R.string.set_quickstar_note))
        }
    }

    private fun LinearLayout.iconsLocked() {
        // 컴퓨터에서 권한을 주고 돌아오면 목록으로 바뀐다
        binders += { if (StatusIcons.allowed(this@MainActivity)) recreate() }
        heading(R.string.set_adb)
        group {
            note(getString(R.string.set_adb_note), bottom = 0)
            note(getString(R.string.set_adb_debug), bottom = 0)
            note(getString(R.string.set_adb_run), bottom = 8)
            val command = "adb shell pm grant $packageName ${Manifest.permission.WRITE_SECURE_SETTINGS}"
            addView(text(command, 14f, ink).apply {
                typeface = Typeface.MONOSPACE
                background = round(getColor(R.color.field), 12)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                setTextIsSelectable(true)
            }, box())
            addView(button(R.string.set_adb_copy) { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("adb", command)) }, box(top = 10, width = WRAP_CONTENT))
            note(getString(R.string.set_adb_back))
        }
    }

    // ── 위젯 ─────────────────────────────────────────────

    private fun LinearLayout.widgets() {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val all = manager.getInstalledProvidersForPackage(packageName, Process.myUserHandle())
        if (!manager.isRequestPinAppWidgetSupported || all.isEmpty()) return
        heading(R.string.set_widgets_put)
        group {
            all.forEach { w ->
                link(w.loadLabel(packageManager), w.loadDescription(context), { getString(R.string.set_widgets_add) }) { manager.requestPinAppWidget(w.provider, null, null) }
            }
        }
    }

    private fun LinearLayout.widgetTips() {
        heading(R.string.set_widgets_how)
        group {
            tip(R.string.set_widgets_hand, R.string.set_widgets_hand_sub)
            tip(R.string.set_widgets_edit, R.string.set_widgets_edit_sub)
        }
    }

    // ── 언어·백업·배터리 ────────────────────────────────────

    private fun LinearLayout.language() {
        heading(R.string.set_language)
        group {
            link(getString(R.string.set_language_app), null, { getString(R.string.set_language_now) }) { open(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, me()), Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me())) }
        }
    }

    private fun LinearLayout.files() {
        heading(R.string.set_files)
        group {
            link(getString(R.string.set_save), getString(R.string.set_save_sub)) {
                file(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").putExtra(Intent.EXTRA_TITLE, "punchring-${LocalDate.now()}.json"), SAVE)
            }
            // 폰마다 .json 을 다른 종류로 부르기도 해서 모든 파일을 보여 주고, 맞는 파일인지는 읽어서 가린다
            link(getString(R.string.set_load), getString(R.string.set_load_sub)) { file(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), LOAD) }
        }
    }

    private fun file(intent: Intent, code: Int) { if (runCatching { startActivityForResult(intent.addCategory(Intent.CATEGORY_OPENABLE), code) }.isFailure) say(R.string.set_no_files) }

    private fun save(to: Uri) = away({
        val text = SettingsFile.export(this)
        check(text.isNotEmpty())
        contentResolver.openOutputStream(to, "wt")!!.use { it.write(text.toByteArray()) }
    }) { say(if (it.isSuccess) R.string.set_saved else R.string.set_save_failed) }

    private fun load(from: Uri) = away({
        val bytes = contentResolver.openInputStream(from)!!.use { it.readNBytes(FILE_MAX + 1) }
        check(bytes.size <= FILE_MAX)   // 설정 파일은 몇 KB 다. 사진·영상을 잘못 고른 것
        String(bytes)
    }) { text ->
        if (text.isFailure) say(R.string.set_load_failed)
        else AlertDialog.Builder(this).setTitle(R.string.set_load_ask).setMessage(R.string.set_load_ask_sub)
            .setPositiveButton(R.string.set_load_yes) { _, _ -> say(if (SettingsFile.load(this, text.getOrThrow())) R.string.set_loaded else R.string.set_load_failed) }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    /** 파일이 드라이브 같은 먼 곳에 있으면 오래 걸려서 화면 밖에서 한다 */
    private fun <T> away(work: () -> T, done: (Result<T>) -> Unit) { thread { val r = runCatching(work); runOnUiThread { if (!isDestroyed) done(r) } } }

    /** 잘된 일은 잠깐 띄우고, 안된 일은 읽을 때까지 창으로 둔다 */
    private fun say(what: Int) {
        if (what == R.string.set_saved || what == R.string.set_loaded) Toast.makeText(this, what, Toast.LENGTH_SHORT).show()
        else AlertDialog.Builder(this).setMessage(what).setPositiveButton(R.string.set_close, null).show()
    }

    private fun LinearLayout.battery() {
        heading(R.string.set_battery)
        group {
            note(getString(R.string.set_battery_note), bottom = 2)
            link(getString(R.string.set_battery_open), getString(R.string.set_battery_open_sub), { getString(if (batteryUnlimited(context)) R.string.set_battery_free else R.string.set_battery_limited) }) { openAppInfo() }
        }
    }

    // ── 쓰는 법 ───────────────────────────────────────────

    private fun LinearLayout.helpRead() {
        heading(R.string.set_help_read)
        group { tip(R.string.set_help_fill, R.string.set_help_fill_sub); tip(R.string.set_help_dots, R.string.set_help_dots_sub); tip(R.string.set_help_color, R.string.set_help_color_sub) }
    }

    private fun LinearLayout.helpTouch() {
        heading(R.string.set_help_touch)
        group {
            tip(R.string.set_help_tap, R.string.set_help_tap_sub); tip(R.string.set_help_card, R.string.set_help_card_sub)
            tip(R.string.set_help_long, R.string.set_help_long_sub); tip(R.string.set_help_pull, R.string.set_help_pull_sub)
        }
    }

    private fun LinearLayout.helpFix() {
        heading(R.string.set_help_fix)
        group {
            tip(R.string.set_help_gone, R.string.set_help_gone_sub); tip(R.string.set_help_stops, R.string.set_help_stops_sub)
            silent()
            tip(R.string.set_help_off, R.string.set_help_off_sub); tip(R.string.set_denied, R.string.set_denied_sub)
            tip(R.string.set_help_remove, R.string.set_help_remove_sub)
        }
    }

    /** 0.1.2 에서 업데이트한 폰은 조용한 알림(녹화 알림도)이 꺼져 있을 수 있다 */
    private fun LinearLayout.silent() = link(getString(R.string.set_silent), getString(R.string.set_silent_sub)) { openNoticeAccess() }

    private fun LinearLayout.tip(title: Int, body: Int) = addView(LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(12))
        addView(text(getString(title), 16f, ink, true))
        addView(text(getString(body), 15f, ink2).apply { setLineSpacing(0f, 1.2f) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
    })

    // ── 켜짐 확인과 다른 화면 열기 ───────────────────────────

    private fun accessibilityOn() = Hub.serviceOn || getSystemService(AccessibilityManager::class.java)
        .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any { it.resolveInfo?.serviceInfo?.packageName == packageName }
    private fun noticeOn() = getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(NOTICE_SERVICE)
    private fun permissionsOn() = PERMISSIONS.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun me() = Uri.fromParts("package", packageName, null)
    private fun open(vararg tries: Intent) { tries.firstOrNull { runCatching { startActivity(it) }.isSuccess } }
    private fun openNoticeAccess() = open(
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, NOTICE_SERVICE.flattenToString()),
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
    )
    private fun openAppInfo() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me()))
    private fun pickApps(kind: String, code: Int = -1) = startActivityForResult(Intent(this, AppPickerActivity::class.java).putExtra(AppPickerActivity.KIND, kind), code)
    private fun count(n: Int) = if (n == 0) getString(R.string.set_none) else getString(R.string.set_count, n)
    private fun signed(n: Int) = if (n > 0) "+$n" else "$n"
    private fun appName(pkg: String) = runCatching { packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrNull()

    private fun LinearLayout.toggle(title: Int, sub: Int?, what: KMutableProperty1<Prefs, Boolean>) =
        toggle(getString(title), sub?.let(::getString), { what.get(prefs) }) { what.set(prefs, it) }

    companion object {
        /** 열 갈래([Page] 의 이름) */
        const val PAGE = "page"
        /** 홈과 앱을 따로 쓸 때 지금 고치는 쪽. 갈래를 옮겨 다녀도 이어지게 화면 밖에 둔다 */
        private var homeTab = false
        private const val APP_COLOR = 1
        private const val SAVE = 2
        private const val LOAD = 3
        private const val FILE_MAX = 1_000_000
        private val PERMISSIONS = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.POST_NOTIFICATIONS)
        private val NOTICE_SERVICE = ComponentName("app.punchring", "app.punchring.core.NoticeService")
    }
}
