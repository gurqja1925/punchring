package app.punchring.ui

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.os.SystemClock
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.util.SizeF
import android.util.TypedValue.COMPLEX_UNIT_DIP
import android.widget.RemoteViews
import app.punchring.R
import app.punchring.model.Prefs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 시계 디자인. [weight] 는 굵기를 안 골랐을 때의 값. 저장되는 것은 상수 이름이라 바꾸지 않는다 */
enum class ClockFace(val label: Int, val weight: Int) {
    BIG(R.string.widget_face_big, 1),          // 가로로 꽉 찬 숫자와 날짜
    STACK(R.string.widget_face_stack, 3),      // 시 위, 분 아래
    LINES(R.string.widget_face_lines, 2),      // 읽히는 대로 세 줄
    FLIP(R.string.widget_face_flip, 2),        // 넘어가는 판 두 장
    CHARGE(R.string.widget_face_charge, 2),    // 배경이 배터리만큼 찬다
    HANDS(R.string.widget_face_hands, 1),      // 바늘 시계
    ORBIT(R.string.widget_face_orbit, 1),      // 시와 분이 시각 둘레를 돈다
    TUNER(R.string.widget_face_tuner, 2),      // 큰 눈금판이 돌고 바늘은 서 있다
}

/** 시계 위젯. 시각은 TextClock·AnalogClock 이 스스로 그려서 앱은 1분마다 깨지 않는다 */
class ClockWidget(private val only: ClockFace? = null) : Widget() {   // only: 설정 화면에서 디자인을 늘어놓을 때
    override val opens = Intent(AlarmClock.ACTION_SHOW_ALARMS)

    override fun weight(p: WidgetPrefs) = (only ?: p.face).weight

    override fun sizes(p: WidgetPrefs) = when (only ?: p.face) {
        ClockFace.HANDS -> listOf(SizeF(56f, 56f), SizeF(100f, 100f))   // 그림이라 스스로 커진다. 작으면 숫자를 뺀다
        ClockFace.ORBIT -> listOf(56f, 80f, 110f, 150f, 220f, 300f).map { SizeF(it, it) }
        ClockFace.TUNER -> listOf(SizeF(56f, 56f), SizeF(90f, 150f), SizeF(140f, 100f), SizeF(220f, 220f), SizeF(300f, 140f))   // 크기마다 그림 두 장이라 적게
        else -> listOf(
            SizeF(56f, 56f), SizeF(75f, 75f), SizeF(90f, 160f), SizeF(140f, 60f), SizeF(140f, 100f), SizeF(150f, 150f),
            SizeF(220f, 60f), SizeF(220f, 110f), SizeF(220f, 220f), SizeF(300f, 60f), SizeF(300f, 110f), SizeF(300f, 170f),
        )
    }

    override fun drawer(context: Context, p: WidgetPrefs): (SizeF) -> RemoteViews {
        val face = only ?: p.face
        val prefs = Prefs(context)
        val s = batteryNow(context)
        val tones = Tones(context, p)
        val point = tones.seen(prefs.ringColor)
        val weight = if (p.weight < 0) weight(p) else p.weight
        val date = DateFormat.getBestDateTimePattern(context.locale, "MMMMdEEEE")
        val shortDate = DateFormat.getBestDateTimePattern(context.locale, "MMMdE")

        fun view(layout: Int, build: RemoteViews.() -> Unit) = RemoteViews(context.packageName, layout).frame(context, p, tones).apply(build)
        fun fit(formats: List<String>, weight: Int, w: Float, h: Float, most: Float = Float.MAX_VALUE, base: Float = 0.8f) = fitText(context, formats, weight, w, h, p.size, most, base)
        /** 자리에 드는 만큼 긴 날짜, 그래도 좁으면 짧은 날짜, 더 좁으면 null */
        fun dateFor(w: Float, h: Float, most: Float): Pair<String, Float>? = listOf(date, shortDate).firstNotNullOfOrNull { f -> fit(listOf(f), 1, w, h, most).takeIf { it >= 10.5f }?.let { f to it } }
        fun RemoteViews.date(at: Pair<String, Float>?) {
            show(R.id.widget_date, at != null)
            if (at != null) clock(R.id.widget_date, weighted(at.first, 1), weighted(at.first, 1), at.second, tones.soft)
        }

        return when (face) {
            ClockFace.BIG -> { size -> view(R.layout.widget_clock_big) {
                val w = size.width - 2 * PAD; val h = size.height - 16
                val d = if (size.height < 60) null else dateFor(w, h * 0.3f, max(13f, h * 0.16f))
                clock(R.id.widget_time, weighted("h:mm", weight), weighted("H:mm", weight), fit(HOURS, weight, w, if (d == null) h else h - d.second * LINE - 4, base = 0.9f), tones.ink)
                date(d)
            } }
            ClockFace.STACK -> { size -> view(R.layout.widget_clock_stack) {
                val h = size.height - 16
                // 넓으면 오른쪽에 날짜 두 줄
                val lines = "EEEE\n" + DateFormat.getBestDateTimePattern(context.locale, "MMMMd")
                val day = fit(listOf(lines), 1, size.width * 0.58f - 2 * PAD - 12, h * 0.6f, max(14f, h * 0.14f))
                val beside = size.width > size.height * 1.3f && day >= 10.5f
                val two = fit(listOf("HH\nHH"), weight, if (beside) size.width * 0.42f else size.width - 2 * PAD, h * 1.1f, base = 0.9f)   // 1.1 은 줄 사이를 좁힌 몫
                fun both(hour: String) = weighted(weighted("$hour\nmm", weight, 0, 2), 0, 3, 5)
                clock(R.id.widget_time, both("hh"), both("HH"), two, tones.ink)
                show(R.id.widget_date, beside)
                clock(R.id.widget_date, weighted(lines, 1), weighted(lines, 1), day, tones.soft)
            } }
            ClockFace.LINES -> { size -> view(R.layout.widget_clock_lines) {
                val lines = listOf(R.string.widget_lines_12, R.string.widget_lines_24).map(context::getString)
                val line = lines.map { it.replace('\n', ' ') }
                fun fit(f: List<String>) = fit(f, weight, size.width - 2 * PAD - 4, size.height - 14, base = 0.92f)
                // 납작해서 한 줄로 이어야 훨씬 커지면 잇는다
                val (formats, big) = (lines to fit(lines)).takeIf { it.second * 1.3f > fit(line) } ?: (line to fit(line))
                // 요일은 늘 가늘게 두어 시각이 먼저 읽힌다. 아주 좁으면 시각만
                if (big < 9) clock(R.id.widget_time, weighted("h:mm", weight), weighted("H:mm", weight), fit(HOURS), tones.ink)
                else formats.map { f -> f.indexOfFirst { it == ' ' || it == '\n' }.let { weighted(weighted(f, 0, 0, it), weight, it + 1) } }
                    .let { (h12, h24) -> clock(R.id.widget_time, h12, h24, big, tones.ink) }
            } }
            ClockFace.FLIP -> { size -> view(R.layout.widget_clock_flip) {
                val tall = size.height > size.width * 1.4f
                val edge = if (size.width < 100) 8 else 16
                val w = size.width - edge; val h = size.height - edge
                val cw = min(if (tall) w else (w - GAP) / 2, (if (tall) (h - GAP) / 2 else h) * 1.25f)
                val ch = min(if (tall) (h - GAP) / 2 else h, cw * 1.1f)
                val box = if (tall) R.id.widget_column else R.id.widget_row
                show(R.id.widget_row, !tall); show(R.id.widget_column, tall)
                removeAllViews(R.id.widget_row); removeAllViews(R.id.widget_column)
                val digits = fit(listOf("HH"), weight, cw * 0.94f, ch, base = 0.9f)
                for ((h12, h24) in listOf("hh" to "HH", "mm" to "mm")) addView(box, RemoteViews(context.packageName, R.layout.widget_clock_card).apply {
                    setViewLayoutWidth(R.id.widget_card, cw, COMPLEX_UNIT_DIP); setViewLayoutHeight(R.id.widget_card, ch, COMPLEX_UNIT_DIP)
                    // 글자 색으로 판을 칠하고 숫자는 배경 색으로 뚫는다
                    tint(R.id.widget_card, "setBackgroundTintList", tones.ink)
                    tint(R.id.widget_fold, "setBackgroundTintList", tones.onInk)
                    clock(R.id.widget_time, weighted(h12, weight), weighted(h24, weight), digits, tones.onInk)
                })
            } }
            ClockFace.CHARGE -> { size -> view(R.layout.widget_clock_charge) {
                setProgressBar(R.id.widget_fill, 100, s.battery, false)
                tint(R.id.widget_fill, "setProgressTintList", ringColor(s, prefs).let { Tone(it, it) }.fade(0.38f))
                val w = size.width - 2 * PAD; val h = size.height - 16
                val small = size.height < 80
                val big = fit(HOURS, weight, if (small && size.width >= 110) w * 0.68f else w, if (small) h else h * 0.62f)
                clock(R.id.widget_time, weighted("h:mm", weight), weighted("H:mm", weight), big, tones.ink)
                val text = min((h * 0.2f).coerceIn(12f, 24f) * min(1.25f, p.size / 100f), big * 0.55f)
                show(R.id.widget_battery, !small && size.width >= 90); show(R.id.widget_battery_side, small && size.width >= 110)
                (if (small) R.id.widget_battery_side else R.id.widget_battery).let { at ->
                    words(at, "${s.battery}%", if (small) min(text * 1.1f, w * 0.12f) else text, 2, tones.ink)
                    setContentDescription(at, context.getString(if (s.charging) R.string.widget_battery_charging else R.string.widget_battery_level, s.battery))
                }
            } }
            ClockFace.HANDS -> {
                val full = dial(weight, p.size, numbers = true)
                val bare = dial(weight, p.size, numbers = false);
                { size -> view(R.layout.widget_clock_hands) {
                    setImageViewBitmap(R.id.widget_dial, if (min(size.width, size.height) < 100) bare else full)
                    tint(R.id.widget_dial, "setImageTintList", tones.ink)
                    tint(R.id.widget_hands, "setHourHandTintList", tones.ink)
                    tint(R.id.widget_hands, "setMinuteHandTintList", point)
                } }
            }
            ClockFace.ORBIT -> { size -> view(R.layout.widget_clock_orbit) {
                tint(R.id.widget_hands, "setDialTintList", tones.ink)
                tint(R.id.widget_hands, "setHourHandTintList", tones.ink)
                tint(R.id.widget_hands, "setMinuteHandTintList", point)
                val across = (min(size.width, size.height) - 12) * 0.62f   // 안쪽 길의 지름
                clock(R.id.widget_time, weighted("h:mm", weight), weighted("H:mm", weight), fit(HOURS, weight, across * 0.96f, across * 0.5f, base = 0.92f), tones.ink)
                date(dateFor(across * 0.8f, across * 0.24f, 18f))
            } }
            ClockFace.TUNER -> {
                val dots = context.resources.displayMetrics.density;
                { size -> view(R.layout.widget_clock_tuner) {
                    // 두 줄 눈금이 다 보이게 아주 크게 그리고 아래쪽만 보인다. 위로 넘친 것은 잘린다. 좁고 길어도 판 전체가 드러나지는 않게
                    val across = max(min(size.height / 0.33f, size.width * 1.7f), size.height * 1.6f)
                    setViewLayoutWidth(R.id.widget_hands, across, COMPLEX_UNIT_DIP); setViewLayoutHeight(R.id.widget_hands, across, COMPLEX_UNIT_DIP)
                    val px = min(across * dots, 900f).toInt()   // 그 크기에 필요한 만큼만, 많아야 한 장에 0.8MB
                    setIcon(R.id.widget_hands, "setHourHand", disc(px, weight, p.size, hours = true)); setIcon(R.id.widget_hands, "setMinuteHand", disc(px, weight, p.size, hours = false))
                    tint(R.id.widget_hands, "setHourHandTintList", tones.ink)
                    tint(R.id.widget_hands, "setMinuteHandTintList", tones.ink)
                    setViewLayoutHeight(R.id.widget_needle, across * 0.26f, COMPLEX_UNIT_DIP)
                    tint(R.id.widget_needle, "setBackgroundTintList", point)
                    val bowl = size.height - across * 0.27f
                    date(if (bowl < 40) null else dateFor(size.width * 0.62f, bowl * 0.5f, 16f))
                } }
            }
        }
    }

    /** 배터리로 채우는 위젯만 30분마다. 폰을 깨우지 않고, 깨어 있을 때 몰아서 온다 */
    override fun redraw(context: Context, ids: IntArray) {
        super.redraw(context, ids)
        ringColor = Prefs(context).ringColor
        val alarms = context.getSystemService(AlarmManager::class.java)
        val tick = PendingIntent.getBroadcast(context, 0, Intent(context, ClockWidget::class.java).setAction(TICK), PendingIntent.FLAG_IMMUTABLE)
        if (charging(context).isEmpty()) alarms.cancel(tick)
        else alarms.setInexactRepeating(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_HALF_HOUR, AlarmManager.INTERVAL_HALF_HOUR, tick)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == TICK) super.redraw(context, charging(context))
    }

    override fun onDisabled(context: Context) = redraw(context, IntArray(0))   // 마지막 위젯이 지워지면 알람도 거둔다

    /** 링이 배터리나 색이 바뀌었다고 알릴 때 */
    fun refresh(context: Context) {
        if (ringColor != Prefs(context).ringColor) redraw(context) else super.redraw(context, charging(context))
    }

    private fun charging(context: Context) = ids(context).filter { WidgetPrefs(context, it).face == ClockFace.CHARGE }.toIntArray()

    private companion object {
        const val TICK = "app.punchring.CLOCK_BATTERY"
        const val PAD = 12f
        const val GAP = 4f
        val HOURS = listOf("H:mm")
        var ringColor = 0   // 마지막으로 그릴 때의 링 색

        /** 색은 홈 화면이 입힌다. AnalogClock 은 줄이기만 하고 키우지 못해, 판(clock_empty)과 같은 480dp 로 여기게 한다 */
        private fun art(px: Int, draw: Canvas.(Paint) -> Unit): Bitmap {
            val b = Bitmap.createBitmap(px / 3 * 3, px / 3 * 3, Bitmap.Config.ALPHA_8).apply { density = px / 3 }
            Canvas(b).apply { scale(b.width / ART, b.width / ART) }.draw(Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND })
            return b
        }
        private const val ART = 480f   // 그릴 때 쓰는 자

        /** 바늘 시계의 판: 열두 눈금, 12·3·6·9 는 숫자 */
        fun dial(weight: Int, pct: Int, numbers: Boolean) = art(720) { line ->
            val c = ART / 2
            val text = paintOf(weight).apply { textSize = min(ART * 0.12f * pct / 100, ART * 0.15f); textAlign = Paint.Align.CENTER }
            line.strokeWidth = ART * if (numbers) 0.018f else 0.035f
            for (h in 1..12) {
                val a = Math.toRadians(h * 30.0 - 90)
                val x = cos(a).toFloat(); val y = sin(a).toFloat()
                if (numbers && h % 3 == 0) drawText("$h", c + x * ART * 0.41f, c + y * ART * 0.41f - (text.ascent() + text.descent()) / 2, text)
                else drawLine(c + x * ART * 0.44f, c + y * ART * 0.44f, c + x * ART * 0.475f, c + y * ART * 0.475f, line)
            }
        }

        /** 도는 눈금판. 아래에 선 바늘이 읽는 자리라, 숫자는 시계 반대 방향으로 커지고 아래에서 바로 선다 */
        fun disc(px: Int, weight: Int, pct: Int, hours: Boolean): Icon = Icon.createWithBitmap(art(px) { line ->
            val c = ART / 2
            val text = paintOf(weight).apply { textSize = min(ART * (if (hours) 0.085f else 0.05f) * pct / 100, ART * if (hours) 0.1f else 0.06f); textAlign = Paint.Align.CENTER }
            val n = if (hours) 48 else 60
            for (i in 0 until n) {
                save()
                rotate(-i * 360f / n, c, c)
                val big = i % (if (hours) 4 else 5) == 0
                line.strokeWidth = ART * if (big) 0.005f else 0.003f
                line.alpha = if (big) 255 else 130
                val edge = c + ART * if (hours) 0.375f else 0.497f
                drawLine(c, edge - ART * if (big) 0.022f else 0.013f, c, edge, line)
                val at = c + ART * (if (hours) 0.3f else 0.435f)
                if (big) drawText(if (hours) "${if (i == 0) 12 else i / 4}" else "%02d".format(i), c, at - (text.ascent() + text.descent()) / 2, text)
                restore()
            }
        })
    }
}
