package app.punchring.ui

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.SizeF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.punchring.R
import kotlin.math.min

/** 위젯 하나의 설정 화면. 위젯을 놓을 때와 길게 눌러 '설정'을 고를 때 홈 화면이 연다. 고친 것은 바로 저장된다 */
class WidgetActivity : SettingsParts() {
    private lateinit var widget: Widget
    private lateinit var info: AppWidgetProviderInfo
    private lateinit var p: WidgetPrefs
    private lateinit var stage: FrameLayout
    private lateinit var shown: AppWidgetHostView
    private lateinit var size: SizeF

    private val onPrefs = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val found = AppWidgetManager.getInstance(this)?.getAppWidgetInfo(id)
        val mine = Widget.ALL.firstOrNull { it.javaClass.name == found?.provider?.className }
        if (found == null || mine == null) return finish()
        info = found; widget = mine; p = WidgetPrefs(this, id)
        // 뒤로 나가도 위젯은 놓인다
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        title = getString(info.activityInfo.labelRes)   // loadLabel 은 앱 언어를 따로 골랐어도 폰 언어로 준다

        // 미리보기 자리에는 진짜 배경 화면이 비친다. 배경을 옅게 했을 때 어떻게 보일지 여기서 안다
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        window.setFormat(PixelFormat.TRANSLUCENT)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val bg = getColor(R.color.bg)
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg); titleBar(title.toString()) }
        shown = host()
        stage = object : FrameLayout(this) {
            override fun onInterceptTouchEvent(e: MotionEvent) = true      // 미리보기를 눌러 앱이 열리지 않게
            override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
                super.onLayout(changed, l, t, r, b)
                val s = min(1f, min((width - dp(32f)) / shown.width.toFloat(), (height - dp(24f)) / shown.height.toFloat()))
                shown.scaleX = s; shown.scaleY = s
            }
        }.apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
        size = placedSize()
        stage.addView(shown, FrameLayout.LayoutParams(dp(size.width), dp(size.height), Gravity.CENTER))
        val body = column(R.id.scroll_main) { choices() }.apply { setBackgroundColor(bg) }
        val foot = LinearLayout(this).apply { setBackgroundColor(bg); addView(button(R.string.widget_done) { finish() }, box(top = 8, bottom = 8)) }

        val wide = resources.configuration.screenWidthDp >= 600
        val root = LinearLayout(this)
        if (wide) {
            root.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(head); addView(stage, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)); addView(foot)
            }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            root.addView(body, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        } else root.apply {
            orientation = LinearLayout.VERTICAL
            addView(head); addView(stage, LinearLayout.LayoutParams(MATCH_PARENT, dp(208)))
            addView(body, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)); addView(foot)
        }
        root.setOnApplyWindowInsetsListener { _, i ->
            val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            head.setPadding(s.left, s.top, if (wide) 0 else s.right, 0)
            foot.setPadding(s.left, 0, if (wide) 0 else s.right, s.bottom)
            body.setPadding(if (wide) 0 else s.left, if (wide) s.top else 0, s.right, if (wide) s.bottom else 0)
            WindowInsets.CONSUMED
        }
        setContentView(root)
        p.sp.registerOnSharedPreferenceChangeListener(onPrefs)
        refresh()
    }

    override fun onPause() { super.onPause(); if (::p.isInitialized) widget.redraw(this, intArrayOf(p.id)) }
    override fun onDestroy() { super.onDestroy(); if (::p.isInitialized) p.sp.unregisterOnSharedPreferenceChangeListener(onPrefs) }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) { data?.getStringExtra(AppPickerActivity.PKG)?.let { p.app = it } }

    private fun refresh() {
        binders.forEach { it() }
        stage.removeCallbacks(redraw); stage.post(redraw)   // 막대를 끄는 동안 몰려도 한 번만 그린다
    }
    private val redraw = Runnable { shown.updateAppWidget(widget.views(this, p, listOf(size))) }

    private fun host() = AppWidgetHostView(this).apply { setAppWidget(0, info); setPadding(0, 0, 0, 0) }

    /** 홈 화면에 놓인 크기(dp). 아직 모르면 흔한 크기 */
    private fun placedSize(): SizeF {
        val all = widget.placed(AppWidgetManager.getInstance(this).getAppWidgetOptions(p.id))
        val tall = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        return (if (tall) all.minByOrNull { it.width } else all.maxByOrNull { it.width }) ?: if (widget is CalendarWidget) SizeF(330f, 270f) else SizeF(168f, 168f)
    }

    // ── 고르는 것들 ────────────────────────────────────────

    private fun LinearLayout.choices() {
        when (widget) {
            is ClockWidget -> { heading(R.string.widget_look); faces() }
            is RingWidget -> { heading(R.string.widget_show); group {
                toggle(getString(R.string.widget_show_wifi), null, { p.wifi }) { p.wifi = it }
                toggle(getString(R.string.widget_show_cell), null, { p.cell }) { p.cell = it }
            } }
            is CalendarWidget -> { heading(R.string.widget_view); group {
                segments(listOf(R.string.widget_view_week, R.string.widget_view_month), { if (p.month) 1 else 0 }) { p.month = it == 1; p.page = 0 }
            } }
        }
        heading(R.string.widget_text)
        group {
            slider(R.string.widget_size, { 50..125 }, R.string.widget_smaller, R.string.widget_bigger, { p.size }, { p.size = it }) { "$it%" }
            segments(WEIGHTS, { if (p.weight >= 0) p.weight else widget.weight(p) }) { p.weight = it }
            color(R.string.widget_ink_auto, R.string.widget_ink_auto_why, { p.ink }, { p.ink = it }) { it.ink }
        }
        heading(R.string.widget_paper)
        group {
            color(R.string.widget_paper_auto, R.string.widget_paper_auto_why, { p.paper }, { p.paper = it }) { it.paper }
            slider(R.string.widget_density, { 0..100 }, R.string.widget_lighter, R.string.widget_denser, { p.density }, { p.density = it }) { "$it%" }
            space()
        }
        group(top = 26) {
            link(getString(R.string.widget_opens), null, { appName() }) {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(context, AppPickerActivity::class.java).putExtra(AppPickerActivity.KIND, AppPickerActivity.PICK), 1)
            }
        }
        addView(button(R.string.widget_reset, strong = false) { p.size = 100; p.weight = -1; p.ink = 0; p.paper = 0; p.density = 100; p.app = "" }, box(top = 20, bottom = 28, width = WRAP_CONTENT))
    }

    /** 저절로 고르는 스위치와 색 칸. 끄면 지금 보이는 색에서 시작한다 */
    private fun LinearLayout.color(auto: Int, why: Int, get: () -> Int, set: (Int) -> Unit, now: (Tones) -> Tone) {
        toggle(getString(auto), getString(why), { get() == 0 }) { on -> set(if (on) 0 else now(Tones(context, p)).run { if (resources.configuration.isNightModeActive) night else day }) }
        binders += swatches(get, set)
        space()
    }
    private fun LinearLayout.space() = addView(View(context), LinearLayout.LayoutParams(0, dp(10)))

    private fun LinearLayout.faces() = ClockFace.entries.chunked(2).forEach { two ->
        val row = LinearLayout(context)
        two.forEach { row.addView(face(it), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
        addView(row, box(top = 2, side = 10))
    }

    private fun face(f: ClockFace): View {
        val sample = host().apply { updateAppWidget(ClockWidget(f).views(context, WidgetPrefs(context, 0))) }
        val box = FrameLayout(this).apply { setPadding(dp(5), dp(5), dp(5), dp(5)); addView(sample) }
        val name = text(getString(f.label), 14f, ink).apply { gravity = Gravity.CENTER }
        return object : LinearLayout(this) { override fun onInterceptTouchEvent(e: MotionEvent) = true }.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(8))
            addView(box, LinearLayout.LayoutParams(MATCH_PARENT, dp(112)))
            addView(name, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
            box.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            accessibilityClassName("android.widget.RadioButton")
            background = ripple(null, 24)
            setOnClickListener { p.face = f }
            binders += {
                val on = p.face == f
                isSelected = on
                name.typeface = if (on) SEMIBOLD else android.graphics.Typeface.DEFAULT
                box.background = choice(getColor(R.color.surface), 20, on)
            }
        }
    }

    private fun appName() = widget.target(this, p.app).component?.packageName.orEmpty().let { pkg ->
        runCatching { packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrDefault("")
    }
}
