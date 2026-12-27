package app.punchring.ui

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.icu.text.SimpleDateFormat
import android.text.format.DateFormat
import android.util.SizeF
import android.util.TypedValue.COMPLEX_UNIT_DIP
import android.widget.RemoteViews
import app.punchring.R
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Date
import java.util.Locale
import kotlin.math.min

/** 한 주의 첫날. 안드로이드 14 의 '지역별 환경설정'(언어 태그의 fw)이 있으면 그것이 먼저다 */
fun firstDayOfWeek(locale: Locale): DayOfWeek =
    locale.getUnicodeLocaleType("fw")?.let { fw -> DayOfWeek.entries.firstOrNull { it.name.startsWith(fw, ignoreCase = true) } } ?: WeekFields.of(locale).firstDayOfWeek

/** [today] 에서 [page] 달(주) 넘긴 자리의 날들. 일곱 칸씩이고 그 달이 아닌 칸은 null */
fun calendarDays(today: LocalDate, month: Boolean, page: Int, first: DayOfWeek): List<LocalDate?> {
    if (!month) return today.plusWeeks(page.toLong()).with(TemporalAdjusters.previousOrSame(first)).let { from -> List(7) { from.plusDays(it.toLong()) } }
    val start = today.withDayOfMonth(1).plusMonths(page.toLong())
    val from = start.with(TemporalAdjusters.previousOrSame(first))
    val weeks = (ChronoUnit.DAYS.between(from, start.plusMonths(1)) + 6) / 7
    return List(weeks.toInt() * 7) { i -> from.plusDays(i.toLong()).takeIf { it.month == start.month } }
}

/** 달력 위젯: 한 주나 한 달. 달 이름을 누르면 서로 바뀐다. 일정은 읽지 않는다 */
class CalendarWidget : Widget() {
    override val opens = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR)

    override fun weight(p: WidgetPrefs) = 1
    override fun sizes(p: WidgetPrefs) = SIZES
    override fun drawer(context: Context, p: WidgetPrefs) = drawer(context, p, LocalDate.now())

    fun drawer(context: Context, p: WidgetPrefs, today: LocalDate): (SizeF) -> RemoteViews {
        val tones = Tones(context, p)
        val weight = if (p.weight < 0) weight(p) else p.weight
        val strong = maxOf(2, weight)
        val locale = context.locale
        val first = firstDayOfWeek(locale)
        val red = if (p.ink != 0 || p.density < 40) tones.ink else Tone(redOn(tones.paper.day, tones.ink.day), redOn(tones.paper.night, tones.ink.night))
        fun tone(d: DayOfWeek, other: Tone) = if (d == DayOfWeek.SUNDAY) red else other
        fun part(layout: Int, build: RemoteViews.() -> Unit) = RemoteViews(context.packageName, layout).apply(build)
        fun fit(s: String, weight: Int, w: Float, h: Float, most: Float) = fitText(context, listOf("'$s'"), weight, w, h, p.size, most)

        return { size ->
            val strip = size.height < 100                       // 한 줄짜리 자리: 머리 줄 없이 이레만
            val month = p.month && size.height >= 160           // 낮으면 한 달이 안 들어가 한 주로
            val days = calendarDays(today, month, p.page, first)
            val anchor = if (month) today.withDayOfMonth(1).plusMonths(p.page.toLong()) else today.plusWeeks(p.page.toLong())
            val arrows = !strip || size.width >= 300
            val cellW = (size.width - if (strip && arrows) 88 else SIDE * 2) / 7
            val label = fit("WW", 1, cellW, 99f, if (size.height < 160) 11.5f else 12.5f)
            val cellH = (size.height - 12 - (if (strip) 0 else HEAD) - label * LINE - 2) / (days.size / 7)
            val text = fit("28", strong, cellW * 0.8f, cellH * 0.94f, if (!month) 24f else if (size.height >= 230) 18f else 15f)

            part(if (strip) R.layout.widget_calendar_strip else R.layout.widget_calendar) {
                frame(context, p, tones)
                removeAllViews(R.id.widget_weekdays); removeAllViews(R.id.widget_weeks)
                // 한 주만 크게 놓으면 요일과 날짜가 멀어진다. 남는 자리는 위아래로 나눈다
                val spare = if (month) 0f else ((cellH - text * 2.6f) / 2).coerceAtLeast(0f)
                setViewLayoutMargin(R.id.widget_weekdays, RemoteViews.MARGIN_TOP, spare, COMPLEX_UNIT_DIP)
                setViewLayoutMargin(R.id.widget_weeks, RemoteViews.MARGIN_BOTTOM, spare, COMPLEX_UNIT_DIP)
                for (i in 0L..6) first.plus(i).let { d ->
                    addView(R.id.widget_weekdays, part(R.layout.widget_weekday) { words(R.id.widget_day, d.getDisplayName(TextStyle.NARROW, locale), label, 1, tone(d, tones.soft)) })
                }
                for (week in days.chunked(7)) addView(R.id.widget_weeks, part(R.layout.widget_week) {
                    for (day in week) addView(R.id.widget_week, if (day == today) part(R.layout.widget_day_today) {
                        words(R.id.widget_day, "${day.dayOfMonth}", text, strong, tones.onInk)
                        val dot = min(min(cellW, cellH), text * 1.9f)
                        setViewLayoutWidth(R.id.widget_day, dot, COMPLEX_UNIT_DIP); setViewLayoutHeight(R.id.widget_day, dot, COMPLEX_UNIT_DIP)
                        tint(R.id.widget_day, "setBackgroundTintList", tones.ink)
                        setContentDescription(R.id.widget_day, context.getString(R.string.widget_today_is, day.dayOfMonth))
                    } else part(R.layout.widget_day) {
                        if (day != null) words(R.id.widget_day, "${day.dayOfMonth}", text, weight, tone(day.dayOfWeek, tones.ink))
                    })
                })

                fun press(id: Int, action: String, says: Int) {
                    setOnClickPendingIntent(id, press(context, p, action))
                    setContentDescription(id, context.getString(says))
                }
                press(R.id.widget_back, BACK, if (month) R.string.widget_month_back else R.string.widget_week_back)
                press(R.id.widget_next, NEXT, if (month) R.string.widget_month_next else R.string.widget_week_next)
                for (id in listOf(R.id.widget_back, R.id.widget_next)) { show(id, arrows); tint(id, "setImageTintList", tones.ink) }
                if (strip) (if (arrows) 0f else SIDE.toFloat()).let { setViewLayoutMargin(R.id.widget_days, RemoteViews.MARGIN_START, it, COMPLEX_UNIT_DIP); setViewLayoutMargin(R.id.widget_days, RemoteViews.MARGIN_END, it, COMPLEX_UNIT_DIP) }
                if (!strip) {
                    val back = p.page != 0 && size.width >= 230
                    val room = size.width - 88 - 34 - if (back) 52 else 0   // 단추 둘, 왼쪽 여백과 접는 표시
                    // 올해가 아니면 해도 쓴다. 좁으면 달만
                    val (name, big) = listOfNotNull("yMMMM".takeIf { anchor.year != today.year }, "MMMM", "MMM").map { f ->
                        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, f), locale).format(Date.from(anchor.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant()))
                    }.map { it to fitText(context, listOf("'$it'"), 2, room, 99f, p.size, 17f, base = 1f) }.let { all -> all.firstOrNull { it.second >= 13f } ?: all.last() }
                    words(R.id.widget_title, name, big, 2, tones.ink)
                    // 낮은 자리에서는 한 달을 못 보여 주니 바꾸는 표시도 뺀다
                    val turns = size.height >= 160
                    show(R.id.widget_caret, turns)
                    setImageViewResource(R.id.widget_caret, if (month) R.drawable.widget_fold_up else R.drawable.widget_unfold)
                    tint(R.id.widget_caret, "setImageTintList", tones.ink)
                    setOnClickPendingIntent(R.id.widget_turn, if (turns) press(context, p, TURN) else open(context, p))
                    setContentDescription(R.id.widget_turn, if (turns) "$name, " + context.getString(if (month) R.string.widget_to_week else R.string.widget_to_month) else name)
                    show(R.id.widget_today, back)
                    words(R.id.widget_today, context.getString(R.string.widget_today), 14f, 2, tones.ink)
                    setOnClickPendingIntent(R.id.widget_today, press(context, p, TODAY))
                }
            }
        }
    }

    private fun press(context: Context, p: WidgetPrefs, action: String) = PendingIntent.getBroadcast(
        context, p.id, Intent(context, CalendarWidget::class.java).setAction(action).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, p.id).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == DAY) {      // 새날에는 넘겨 둔 달력도 오늘로 돌아온다
            ids(context).forEach { WidgetPrefs(context, it).page = 0 }
            redraw(context)
        }
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val p = WidgetPrefs(context, id)
        when (intent.action) {
            BACK -> p.page--
            NEXT -> p.page++
            TODAY -> p.page = 0
            TURN -> { p.month = !p.month; p.page = 0 }
            else -> return
        }
        redraw(context, intArrayOf(id))
    }

    /** 자정이 지나 폰이 깨어 있을 때 한 번. 정확한 알람이 아니고 자는 폰을 깨우지도 않는다 */
    override fun redraw(context: Context, ids: IntArray) {
        super.redraw(context, ids)
        val midnight = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        context.getSystemService(AlarmManager::class.java).setWindow(AlarmManager.RTC, midnight, AlarmManager.INTERVAL_FIFTEEN_MINUTES, newDay(context))
    }

    override fun onDisabled(context: Context) = context.getSystemService(AlarmManager::class.java).cancel(newDay(context))

    private fun newDay(context: Context) = PendingIntent.getBroadcast(context, 0, Intent(context, CalendarWidget::class.java).setAction(DAY), PendingIntent.FLAG_IMMUTABLE)

    companion object {
        private const val HEAD = 44
        private const val SIDE = 10   // 둥근 모서리에 첫날·끝날이 안 걸리게
        private val SIZES = listOf(
            SizeF(130f, 50f), SizeF(300f, 50f), SizeF(130f, 100f), SizeF(230f, 100f), SizeF(300f, 100f),
            SizeF(130f, 160f), SizeF(230f, 160f), SizeF(300f, 160f), SizeF(160f, 230f), SizeF(300f, 230f), SizeF(300f, 320f),
        )
        const val BACK = "app.punchring.CALENDAR_BACK"
        const val NEXT = "app.punchring.CALENDAR_NEXT"
        const val TODAY = "app.punchring.CALENDAR_TODAY"
        const val TURN = "app.punchring.CALENDAR_TURN"
        const val DAY = "app.punchring.CALENDAR_DAY"

        private fun redOn(paper: Int, ink: Int) = listOf(0xFFC0282D.toInt(), 0xFFFF8A80.toInt()).firstOrNull { contrast(it, paper) >= 4.5f } ?: ink
    }
}
