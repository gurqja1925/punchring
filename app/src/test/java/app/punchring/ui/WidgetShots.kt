package app.punchring.ui

import android.app.Activity
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.BatteryManager
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.AnalogClock
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextClock
import app.punchring.R
import app.punchring.model.Prefs
import app.punchring.model.RingStyle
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
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/** Robolectric 의 흉내 대신 진짜 AppWidgetHostView 를 쓴다. 크기에 맞는 그림을 고르는 것까지 폰과 같다 */
@Implements(AppWidgetHostView::class) class RealHostView : org.robolectric.shadows.ShadowViewGroup()

/** 배경 화면의 색을 정해 준다 */
@Implements(WallpaperManager::class) class Wall : org.robolectric.shadows.ShadowWallpaperManager() {
    @Implementation fun getWallpaperColors(@Suppress("UNUSED_PARAMETER") which: Int) = WallpaperColors(Color.valueOf(color), null, null)
    companion object { var color = 0 }
}

/** 홈 화면에 위젯을 놓은 것처럼 */
fun place(w: Widget, id: Int): Int {
    val app = RuntimeEnvironment.getApplication()
    shadowOf(AppWidgetManager.getInstance(app)).addBoundWidget(id, AppWidgetProviderInfo().apply {
        provider = ComponentName(app, w.javaClass)
        javaClass.getField("providerInfo").set(this, app.packageManager.getReceiverInfo(provider, 0))
    })
    return id
}

/** 위젯을 홈 화면이 그리는 길(AppWidgetHostView) 그대로 크기마다 그려 shots/ 에 남긴다 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [RealHostView::class, Wall::class])
class WidgetShots {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private fun placed(all: List<Pair<Int, Int>>) = all.map { (w, h) -> SizeF(w.toFloat(), h.toFloat()) }
    private val sizes = listOf(76 to 76, 160 to 70, 168 to 168, 340 to 168)

    private val now = LocalDateTime.of(2026, 12, 23, 20, 48).atZone(ZoneId.of("Asia/Seoul")).toInstant()

    @Before fun time() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"))
        SystemClock.setCurrentTimeMillis(now.toEpochMilli())
    }

    private fun phone(lang: String, night: Boolean, h24: Boolean, battery: Int = 64) {
        Wall.color = if (night) 0xFF2B2740.toInt() else 0xFFD3DADF.toInt()   // sheet 의 바탕 가운데 색
        java.util.Locale.setDefault(java.util.Locale.forLanguageTag(lang.replace("-r", "-")))   // TextClock 은 홈 화면 앱의 언어로 쓴다
        RuntimeEnvironment.setQualifiers("$lang-sw411dp-w411dp-h891dp-${if (night) "night" else "notnight"}-xhdpi")
        Settings.System.putString(app.contentResolver, Settings.System.TIME_12_24, if (h24) "24" else "12")
        @Suppress("DEPRECATION")
        app.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_LEVEL, battery).putExtra(BatteryManager.EXTRA_SCALE, 100).putExtra(BatteryManager.EXTRA_PLUGGED, 0))
    }

    private fun clocks(v: View) {   // 붙지 않은 TextClock 은 비어 있어 손으로 채운다
        if (v is TextClock) v.refreshTime()
        if (v is AnalogClock) {   // 바늘은 SystemClock 이 아니라 진짜 지금 시각을 읽는다
            AnalogClock::class.java.getDeclaredField("mClock").apply { isAccessible = true }.set(v, Clock.fixed(now, ZoneId.of("Asia/Seoul")))
            AnalogClock::class.java.getDeclaredMethod("onTimeChanged").apply { isAccessible = true }.invoke(v)
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) clocks(v.getChildAt(i))
    }

    /** [rows] 줄마다 [sizes] 크기로 나란히 */
    private fun sheet(name: String, night: Boolean, sizes: List<Pair<Int, Int>>, rows: List<RemoteViews>) = board(name, night, 12, rows.flatMapIndexed { row, r ->
        sizes.mapIndexed { i, (w, h) -> Placed(r, 12 + sizes.take(i).sumOf { it.first + 12 }, 12 + row * (sizes.maxOf { it.second } + 12), w, h) }
    })

    private class Placed(val views: RemoteViews, val x: Int, val y: Int, val w: Int, val h: Int)

    /** 위젯을 자리마다 하나씩(dp). 오른쪽과 아래에 [edge] 만큼 남긴다 */
    private fun board(name: String, night: Boolean, edge: Int, all: List<Placed>) {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val root = FrameLayout(a)
        a.setContentView(root)
        for (p in all) root.addView(AppWidgetHostView(a).apply { updateAppWidget(p.views) }, FrameLayout.LayoutParams(p.w * 2, p.h * 2).apply { leftMargin = p.x * 2; topMargin = p.y * 2 })
        val w = (all.maxOf { it.x + it.w } + edge) * 2; val h = (all.maxOf { it.y + it.h } + edge) * 2
        fun lay() { root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h) }
        lay(); shadowOf(Looper.getMainLooper()).idle(); clocks(root); lay()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        val sky = if (night) intArrayOf(0xFF1B2440.toInt(), 0xFF3A2A4A.toInt()) else intArrayOf(0xFFBBD3E6.toInt(), 0xFFF1E3D3.toInt())
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), sky, null, Shader.TileMode.CLAMP) })
        for (i in 0 until root.childCount) root.getChildAt(i).let { v ->   // 둥근 모서리는 그래픽 칩이 자르는 것이라 여기서는 손으로
            c.save(); c.translate(v.left.toFloat(), v.top.toFloat())
            c.clipPath(Path().apply { addRoundRect(0f, 0f, v.width.toFloat(), v.height.toFloat(), 56f, 56f, Path.Direction.CW) })
            v.draw(c); c.restore()
        }
        save(b, name); a.finish()
    }

    @Test fun clocks() {
        for ((lang, h24) in listOf("ko-rKR" to true, "en-rUS" to false)) for (night in listOf(false, true)) {
            phone(lang, night, h24)
            for ((i, half) in ClockFace.entries.chunked(4).withIndex())
                sheet("widget-clock-${lang.take(2)}-${if (night) "night" else "day"}-${i + 1}", night, sizes, half.map { ClockWidget(it).views(app, WidgetPrefs(app, 0), placed(sizes)) })
        }
    }

    /** docs/widgets.png 의 밑그림. 시계 여덟 가지 아래에 달력과 배터리 링 */
    @Test fun doc() {
        phone("ko-rKR", false, true)
        val clocks = ClockFace.entries.mapIndexed { i, f -> Placed(ClockWidget(f).views(app, WidgetPrefs(app, 0), placed(listOf(154 to 154))), 18 + i % 4 * 170, 18 + i / 4 * 170, 154, 154) }
        fun month(on: Boolean, w: Int, h: Int) = CalendarWidget().run { val p = WidgetPrefs(app, if (on) 21 else 22).apply { clear(); month = on }; RemoteViews(placed(listOf(w to h)).associateWith(drawer(app.phoneLanguage(), p, LocalDate.of(2026, 12, 23)))) }
        board("doc-widgets", false, 18, clocks + listOf(
            Placed(month(true, 324, 270), 18, 358, 324, 270), Placed(month(false, 324, 100), 358, 358, 324, 100), Placed(RingWidget().views(app, WidgetPrefs(app, 0)), 358, 474, 324, 154),
        ))
    }

    /** 크기와 굵기를 끝까지, 색을 정하고, 배경을 비워도 안 잘리고 읽힌다 */
    @Test fun clocksEdge() {
        for ((name, set) in listOf<Pair<String, WidgetPrefs.() -> Unit>>(
            "largest" to { size = 125; weight = 3 }, "smallest" to { size = 50; weight = 0 },
            "colored" to { paper = 0xFFFFD23F.toInt() }, "clear" to { density = 0 },
        )) {
            phone("ko-rKR", name == "clear", name != "largest", 12)
            val p = WidgetPrefs(app, 7).apply { clear(); set() }
            for ((i, half) in ClockFace.entries.chunked(4).withIndex()) sheet("widget-clock-$name-${i + 1}", name == "clear", sizes, half.map { ClockWidget(it).views(app, p, placed(sizes)) })
        }
    }

    /** 놓인 크기를 모를 때 쓰는 정한 크기들 */
    @Test fun clocksLadder() {
        phone("ko-rKR", false, true)
        val at = listOf(56 to 56, 90 to 180, 180 to 100, 250 to 130, 250 to 250)
        for ((i, half) in ClockFace.entries.chunked(4).withIndex()) sheet("widget-clock-ladder-${i + 1}", false, at, half.map { ClockWidget(it).views(app, WidgetPrefs(app, 0)) })
    }

    @Test fun rings() {
        for (lang in listOf("ko-rKR", "en-rUS")) for (night in listOf(false, true)) {
            phone(lang, night, night)
            val rows = listOf<WidgetPrefs.() -> Unit>({}, { wifi = true; cell = true }, { cell = true; size = 125; weight = 3 }, { wifi = true; size = 60; weight = 0; density = 30 })
                .map { set -> WidgetPrefs(app, 3).apply { clear(); set() }.let { RingWidget().views(app, it) } }
            sheet("widget-ring-${lang.take(2)}-${if (night) "night" else "day"}", night, listOf(56 to 56, 110 to 110, 168 to 168, 170 to 70, 250 to 110), rows)
        }
    }

    /** 링 모양마다 시각이 링에 안 겹치는지 */
    @Test fun ringStyles() {
        phone("ko-rKR", false, true, 100)
        val rows = RingStyle.entries.map { Prefs(app).style = it; RingWidget().views(app, WidgetPrefs(app, 3)) }
        rows.chunked(8).forEachIndexed { i, some -> sheet("widget-ring-styles-${i + 1}", false, listOf(56 to 56, 110 to 110, 168 to 168, 170 to 70, 250 to 110), some) }
    }

    @Test fun signs() {
        val b = Bitmap.createBitmap(6 * 300, 120, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(-1); c.scale(2f, 2f)
        for (l in -1..4) { c.drawBitmap(RingWidget.signs(l, l.coerceAtLeast(0)), 6f, 6f, Paint()); c.translate(150f, 0f) }
        save(b, "widget-signs")
    }

    /** 고르는 창의 미리보기 */
    @Test fun previews() {
        phone("ko-rKR", false, true)
        sheet("widget-previews", false, listOf(168 to 168, 330 to 270), listOf(R.layout.widget_preview, R.layout.widget_preview_clock, R.layout.widget_preview_calendar).map { RemoteViews(app.packageName, it) })
    }

    @Test fun settings() {
        for ((name, w, set) in listOf<Triple<String, Widget, WidgetPrefs.() -> Unit>>(
            Triple("clock", ClockWidget()) { face = ClockFace.FLIP }, Triple("ring", RingWidget()) { wifi = true; paper = 0xFF1FC7B0.toInt() }, Triple("calendar", CalendarWidget()) { density = 60 },
        )) for ((q, night, lang) in listOf(Triple("w375dp-h812dp-port", false, "ko-rKR"), Triple("w850dp-h780dp-land", true, "ko-rKR"), Triple("w360dp-h700dp-port", true, "en-rUS"))) {
            phone(lang, night, true)
            RuntimeEnvironment.setQualifiers("$lang-sw${if ("land" in q) 780 else 360}dp-$q-${if (night) "night" else "notnight"}-xhdpi")
            val id = place(w, 60)
            WidgetPrefs(app, id).apply { clear(); set() }
            val a = Robolectric.buildActivity(WidgetActivity::class.java, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)).setup().get()
            shadowOf(Looper.getMainLooper()).idle()
            val root = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            for (down in if (name == "clock") listOf(0, 2000) else listOf(0)) {
                val d = app.resources.displayMetrics
                fun lay() { root.measure(View.MeasureSpec.makeMeasureSpec(d.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(d.heightPixels, View.MeasureSpec.EXACTLY)); root.layout(0, 0, d.widthPixels, d.heightPixels) }
                lay(); clocks(root); lay(); root.findViewById<View>(R.id.scroll_main).scrollTo(0, down)
                val b = Bitmap.createBitmap(d.widthPixels, d.heightPixels, Bitmap.Config.ARGB_8888); val c = Canvas(b)
                c.drawColor(if (night) 0xFF3A2A4A.toInt() else 0xFFBBD3E6.toInt()); root.draw(c)   // 배경 화면 대신
                save(b, "widget-settings-$name-${d.widthPixels / 2}-${lang.take(2)}${if (down > 0) "-down" else ""}")
            }
            a.finish()
        }
    }

    @Test fun calendars() {
        val at = listOf(160 to 60, 340 to 70, 168 to 110, 168 to 175, 340 to 175, 340 to 280)
        fun of(today: LocalDate, set: WidgetPrefs.() -> Unit) = CalendarWidget().run {
            val p = WidgetPrefs(app, 5).apply { clear(); set() }
            RemoteViews((placed(at) + sizes(p)).take(16).associateWith(drawer(app.phoneLanguage(), p, today)))
        }
        for (lang in listOf("ko-rKR", "en-rUS")) for (night in listOf(false, true)) {
            phone(lang, night, true)
            // 2026년 8월은 일요일에 시작하면 여섯 주다
            sheet("widget-calendar-${lang.take(2)}-${if (night) "night" else "day"}", night, at, listOf(
                of(LocalDate.of(2026, 8, 30)) {}, of(LocalDate.of(2026, 12, 27)) { month = false }, of(LocalDate.of(2026, 12, 27)) { page = 1; size = 125; weight = 3 },
            ))
        }
    }
}
