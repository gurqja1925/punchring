package app.punchring.ui

import android.app.Activity
import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Parcel
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import app.punchring.R
import app.punchring.model.Prefs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.DayOfWeek.*
import java.time.LocalDate
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [RealHostView::class, Wall::class])
class WidgetTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()

    // ── 달력 계산 ──

    private fun month(y: Int, m: Int, page: Int = 0, first: java.time.DayOfWeek = SUNDAY) = calendarDays(LocalDate.of(y, m, 15), true, page, first)

    @Test fun leapYears() {
        assertEquals(29, month(2028, 2).filterNotNull().size)
        assertEquals(28, month(2026, 2).filterNotNull().size)
        assertEquals("100 으로 나뉘면 평년", 28, month(2100, 2).filterNotNull().size)
        assertEquals("400 으로 나뉘면 윤년", 29, month(2000, 2).filterNotNull().size)
    }

    @Test fun weeksInMonth() {
        assertEquals("일요일에 시작해 딱 네 주", 28, month(2026, 2).size)
        assertEquals("월요일부터 세면 다섯 주", 35, month(2026, 2, first = MONDAY).size)
        assertEquals("토요일에 시작해 여섯 주", 42, month(2026, 8).size)
        for (first in java.time.DayOfWeek.entries) for (page in 0 until 48) {
            val days = month(2026, 1, page, first)
            val real = days.filterNotNull()
            assertEquals(0, days.size % 7)
            assertEquals(1, real.first().dayOfMonth); assertEquals(real.first().lengthOfMonth(), real.size)
            assertTrue("빈 줄이 없다", days.take(7).any { it != null } && days.takeLast(7).any { it != null })
            days.forEachIndexed { i, d -> if (d != null) assertEquals(first.plus(i.toLong()), d.dayOfWeek) }
        }
    }

    @Test fun paging() {
        fun at(today: LocalDate, page: Int) = calendarDays(today, true, page, SUNDAY).first { it != null }
        assertEquals(LocalDate.of(2027, 1, 1), at(LocalDate.of(2026, 12, 31), 1))
        assertEquals("31일에서 넘겨도 2월을 안 건너뛴다", LocalDate.of(2026, 2, 1), at(LocalDate.of(2026, 1, 31), 1))
        assertEquals(LocalDate.of(2025, 12, 1), at(LocalDate.of(2026, 1, 31), -1))
        val week = calendarDays(LocalDate.of(2026, 12, 27), false, 0, MONDAY)
        assertEquals(LocalDate.of(2026, 12, 21), week.first()); assertEquals(LocalDate.of(2026, 12, 27), week.last())
        assertEquals("일요일이 첫날이면 그날부터", LocalDate.of(2026, 12, 27), calendarDays(LocalDate.of(2026, 12, 27), false, 0, SUNDAY).first())
        assertEquals(LocalDate.of(2027, 1, 3), calendarDays(LocalDate.of(2026, 12, 27), false, 1, SUNDAY).first())
    }

    @Test fun firstDay() {
        assertEquals(SUNDAY, firstDayOfWeek(Locale.KOREA)); assertEquals(SUNDAY, firstDayOfWeek(Locale.US))
        assertEquals(MONDAY, firstDayOfWeek(Locale.UK)); assertEquals(SATURDAY, firstDayOfWeek(Locale.forLanguageTag("ar-EG")))
        assertEquals("폰에서 따로 고른 첫날", MONDAY, firstDayOfWeek(Locale.forLanguageTag("ko-KR-u-fw-mon")))
    }

    // ── 저장 ──

    @Test fun prefsAreApart() {
        WidgetPrefs(app, 11).apply { size = 70; app = "a.b"; wifi = true; face = ClockFace.ORBIT }
        WidgetPrefs(app, 1).size = 90
        assertTrue("링 설정 파일에 안 섞인다", Prefs(app).sp.all.isEmpty())
        ClockWidget().onDeleted(app, intArrayOf(1))
        assertEquals(100, WidgetPrefs(app, 1).size); assertEquals("번호가 1로 시작하는 다른 위젯은 그대로", 70, WidgetPrefs(app, 11).size)
        ClockWidget().onDeleted(app, intArrayOf(11))
        assertTrue(WidgetPrefs(app, 11).sp.all.isEmpty())
    }

    /** 옛 번호와 새 번호가 겹쳐도 섞이지 않는다 */
    @Test fun restored() {
        WidgetPrefs(app, 1).size = 61; WidgetPrefs(app, 2).apply { size = 62; app = "x.y" }; WidgetPrefs(app, 9).size = 69
        ClockWidget().onRestored(app, intArrayOf(1, 2), intArrayOf(2, 3))
        assertEquals(listOf(100, 61, 62, 69), listOf(1, 2, 3, 9).map { WidgetPrefs(app, it).size })
        assertEquals("", WidgetPrefs(app, 2).app); assertEquals("x.y", WidgetPrefs(app, 3).app)
    }

    // ── 위젯 ──

    /** 단추를 누르면 그 위젯만 넘어가고, 새날에는 오늘로 돌아온다 */
    @Test fun calendarButtons() {
        val a = place(CalendarWidget(), 21); val b = place(CalendarWidget(), 22)
        fun press(id: Int, action: String) = CalendarWidget().onReceive(app, Intent(action).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        press(a, CalendarWidget.NEXT); press(a, CalendarWidget.NEXT); press(b, CalendarWidget.BACK)
        assertEquals(2, WidgetPrefs(app, a).page); assertEquals(-1, WidgetPrefs(app, b).page)
        press(a, CalendarWidget.TODAY); assertEquals(0, WidgetPrefs(app, a).page)
        press(b, CalendarWidget.TURN); assertFalse(WidgetPrefs(app, b).month); assertEquals("바꾸면 오늘이 든 주로", 0, WidgetPrefs(app, b).page)
        press(b, CalendarWidget.NEXT)
        CalendarWidget().onReceive(app, Intent(CalendarWidget.DAY))
        assertEquals(0, WidgetPrefs(app, b).page); assertFalse("보기는 그대로", WidgetPrefs(app, b).month)
    }

    /** 자정 알람은 정확하지 않고 폰을 깨우지 않는 것 하나뿐이고, 배터리 시계가 없으면 시계 알람은 없다 */
    @Test fun alarms() {
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        place(ClockWidget(), 31); ClockWidget().redraw(app)
        assertTrue(alarms.scheduledAlarms.isEmpty())
        WidgetPrefs(app, 31).face = ClockFace.CHARGE; ClockWidget().redraw(app)
        assertEquals(listOf(AlarmManager.ELAPSED_REALTIME), alarms.scheduledAlarms.map { it.type })
        WidgetPrefs(app, 31).face = ClockFace.HANDS; ClockWidget().redraw(app)
        assertTrue(alarms.scheduledAlarms.isEmpty())
        place(CalendarWidget(), 32); CalendarWidget().redraw(app); CalendarWidget().redraw(app)
        val a = alarms.scheduledAlarms.single()
        assertEquals(AlarmManager.RTC, a.type); assertTrue(a.windowLengthMs >= 600_000)
        CalendarWidget().onDisabled(app); assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    /** 홈 화면으로 보내는 짐: 그림은 시스템 한도(화면 넓이의 1.5배), 나머지는 바인더 한도(1MB)의 절반 안 */
    @Test fun weight() {
        RuntimeEnvironment.setQualifiers("ko-rKR-w411dp-h891dp-xxhdpi")
        val m = app.resources.displayMetrics
        val placed = listOf(SizeF(168f, 168f), SizeF(300f, 110f), SizeF(340f, 280f), SizeF(280f, 340f))
        val all = ClockFace.entries.map { it.name to ClockWidget(it).views(app, WidgetPrefs(app, 0), placed) } +
            ("calendar" to CalendarWidget().views(app, WidgetPrefs(app, 0), placed)) + ("ring" to RingWidget().views(app, WidgetPrefs(app, 41).apply { wifi = true; cell = true }))
        for ((name, v) in all) {
            val bitmaps = v.javaClass.getMethod("estimateMemoryUsage").invoke(v) as Int
            assertTrue(name, bitmaps < m.widthPixels * m.heightPixels * 4 * 1.5)
            // 그림은 폰에서 공유 메모리로 가고 여기서만 화소 하나를 4바이트로 풀어 적는다. TUNER 는 그 때문에 시험 메모리가 모자라 뺀다
            if (name == "TUNER") continue
            val size = Parcel.obtain().run { v.writeToParcel(this, 0); dataSize().also { recycle() } }
            println("WEIGHT $name bitmaps=$bitmaps parcel=$size")
            assertTrue("$name $size", size - bitmaps * 4 < 300_000)
        }
    }

    /** 설정 화면: 남의 번호면 닫히고, 우리 위젯이면 고친 것이 바로 저장되고 뒤로 가도 놓인다 */
    @Test fun settings() {
        val stranger = Robolectric.buildActivity(WidgetActivity::class.java, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 999)).create().get()
        assertTrue(stranger.isFinishing); assertEquals(Activity.RESULT_CANCELED, shadowOf(stranger).resultCode)
        val id = place(ClockWidget(), 51)
        val screen = Robolectric.buildActivity(WidgetActivity::class.java, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)).setup()
        val a = screen.get()
        fun find(s: Int): View = ArrayList<View>().also { a.window.decorView.findViewsWithText(it, app.getString(s), View.FIND_VIEWS_WITH_TEXT or View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }.first()
        (find(R.string.widget_face_orbit).parent as ViewGroup).performClick(); find(R.string.widget_weight_black).performClick()
        WidgetPrefs(app, id).let { assertEquals(ClockFace.ORBIT, it.face); assertEquals(3, it.weight) }
        find(R.string.widget_ink_auto).performClick(); assertNotEquals(0, WidgetPrefs(app, id).ink)
        find(R.string.widget_reset).performClick()
        WidgetPrefs(app, id).let { assertEquals(-1, it.weight); assertEquals(0, it.ink); assertEquals("디자인은 그대로", ClockFace.ORBIT, it.face) }
        a.onBackPressed()
        assertEquals(Activity.RESULT_OK, shadowOf(a).resultCode); assertEquals(id, shadowOf(a).resultIntent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0))
        screen.pause().stop().destroy()
    }

    /** 비치는 배경: 배경 화면이 밝든 어둡든, 그 위에 배경 색을 옅게 덮은 곳에서 글자가 읽힌다 */
    @Test fun seeThrough() {
        for (wall in listOf(0xFFF2EFE8, 0xFF9DB8D0, 0xFF1C2340)) for (d in listOf(0, 39)) {
            Wall.color = wall.toInt()
            val t = Tones(app, WidgetPrefs(app, 77).apply { density = d })
            fun over(paper: Int) = cover(wall.toInt(), paper, d)
            assertTrue("$wall $d", contrast(t.ink.day, over(t.paper.day)) >= 4.5f && contrast(t.ink.night, over(t.paper.night)) >= 4.5f)
        }
    }
    private fun cover(a: Int, b: Int, pct: Int): Int {
        fun part(shift: Int): Int = (((a shr shift) and 255) * (100 - pct) + ((b shr shift) and 255) * pct) / 100
        return Color.rgb(part(16), part(8), part(0))
    }

    /** 고른 앱이 지워졌으면 처음 값으로 */
    @Test fun opens() {
        assertEquals(MainActivity::class.java.name, ClockWidget().target(app, "gone.app").component!!.className)
    }
}
