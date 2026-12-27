package app.punchring.ui

import android.app.LocaleManager
import android.app.PendingIntent
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.icu.text.SimpleDateFormat
import android.os.BatteryManager
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import app.punchring.R
import app.punchring.model.RingState
import java.util.Date
import kotlin.math.min
import kotlin.reflect.KProperty

/**
 * 위젯 하나의 설정. 링 설정과 다른 저장소라 설정 파일(K)에 안 섞인다.
 * 색 0, 굵기 -1, 앱 "" 은 안 정한 것: 밝은·어두운 화면, 디자인, 위젯 종류를 따른다.
 */
class WidgetPrefs(context: Context, val id: Int) {
    val sp: SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var size by Value("size", 100)                    // 글자 크기(%)
    var weight by Value("weight", -1)                 // WEIGHTS 의 자리
    var ink by Value("ink", 0)
    var paper by Value("paper", 0)
    var density by Value("density", 100)              // 배경 진하기(%)
    var app by Value("app", "")                       // 누르면 열 앱
    var wifi by Value("wifi", false)                  // 링 위젯
    var cell by Value("cell", false)
    var month by Value("month", true)                 // 달력 위젯: 한 달 / 한 주
    var page by Value("page", 0)                      // 지금에서 몇 달(주) 넘겼나
    private var faceName by Value("face", ClockFace.BIG.name)
    var face: ClockFace                               // 시계 위젯
        get() = ClockFace.entries.firstOrNull { it.name == faceName } ?: ClockFace.BIG
        set(v) { faceName = v.name }

    fun clear() = sp.edit().apply { for (k in sp.all.keys) if (k.startsWith("$id.")) remove(k) }.apply()

    private inner class Value<T : Any>(k: String, val d: T) {
        val key = "$id.$k"
        @Suppress("UNCHECKED_CAST")
        operator fun getValue(t: Any?, p: KProperty<*>): T = when (d) {
            is Int -> sp.getInt(key, d)
            is Boolean -> sp.getBoolean(key, d)
            else -> sp.getString(key, d as String)
        } as T
        operator fun setValue(t: Any?, p: KProperty<*>, v: T) = sp.edit().apply {
            when (v) { is Int -> putInt(key, v); is Boolean -> putBoolean(key, v); else -> putString(key, v as String) }
        }.apply()
    }

    companion object {
        private const val FILE = "widgets"

        /** 복원하면 위젯 번호가 바뀐다. 옛 번호와 새 번호가 겹칠 수 있어 다 떠 둔 뒤에 옮긴다 */
        fun move(context: Context, from: IntArray, to: IntArray) {
            val sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            val moved = from.zip(to).toMap()
            val old = sp.all.filterKeys { it.substringBefore('.').toIntOrNull() in moved }
            val e = sp.edit()
            old.keys.forEach { e.remove(it) }
            e.apply()
            for ((k, v) in old) {
                val key = "${moved[k.substringBefore('.').toInt()]}.${k.substringAfter('.')}"
                when (v) { is Int -> e.putInt(key, v); is Boolean -> e.putBoolean(key, v); is String -> e.putString(key, v) }
            }
            e.apply()
        }
    }
}

/** 배터리 링·시계·달력 위젯이 같이 쓰는 뼈대 */
abstract class Widget : AppWidgetProvider() {
    /** 그려 둘 크기(dp). 홈 화면이 실제 자리에 드는 가장 큰 것을 골라 쓰니, 접고 펴거나 늘리는 순간에도 안 잘린다 */
    abstract fun sizes(p: WidgetPrefs): List<SizeF>
    /** 지금 놓인 크기에 꼭 맞춘 것도 더할지 */
    protected open val exact = true
    /** 크기와 상관없는 것(색, 그림)을 한 번만 만들어 두고, 크기마다 그리는 일을 돌려준다 */
    abstract fun drawer(context: Context, p: WidgetPrefs): (SizeF) -> RemoteViews
    /** 앱을 안 골랐을 때 열 것을 찾는 물음. 없으면 펀치링 */
    protected open val opens: Intent? = null
    /** 굵기를 안 골랐을 때의 값 */
    open fun weight(p: WidgetPrefs) = 2

    fun views(context: Context, p: WidgetPrefs, placed: List<SizeF> = emptyList()) =
        RemoteViews((if (exact) placed + sizes(p) else sizes(p)).distinct().take(16).associateWith(drawer(context.phoneLanguage(), p)))   // 16개가 시스템 한도

    open fun redraw(context: Context, ids: IntArray = ids(context)) {
        val m = AppWidgetManager.getInstance(context) ?: return   // 위젯이 없는 기기
        for (id in ids) m.updateAppWidget(id, views(context, WidgetPrefs(context, id), placed(m.getAppWidgetOptions(id))))
    }

    fun ids(context: Context): IntArray =
        AppWidgetManager.getInstance(context)?.getAppWidgetIds(ComponentName(context, javaClass)) ?: IntArray(0)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action in REDRAW) redraw(context)
    }
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = redraw(context, ids)
    override fun onAppWidgetOptionsChanged(context: Context, m: AppWidgetManager, id: Int, options: Bundle) { if (exact) redraw(context, intArrayOf(id)) }
    override fun onDeleted(context: Context, ids: IntArray) = ids.forEach { WidgetPrefs(context, it).clear() }
    override fun onRestored(context: Context, old: IntArray, new: IntArray) = WidgetPrefs.move(context, old, new)

    /** 배경 색과 누르면 열 앱 */
    protected fun RemoteViews.frame(context: Context, p: WidgetPrefs, tones: Tones) = apply {
        tint(android.R.id.background, "setBackgroundTintList", tones.paper.fade(p.density / 100f))
        setOnClickPendingIntent(android.R.id.background, open(context, p))
    }
    protected fun open(context: Context, p: WidgetPrefs): PendingIntent = PendingIntent.getActivity(context, 0, target(context, p.app), PendingIntent.FLAG_IMMUTABLE)

    /** 열 앱. 고른 앱이 지워졌으면 처음 값으로 */
    fun target(context: Context, chosen: String): Intent {
        val pm = context.packageManager
        return pm.getLaunchIntentForPackage(chosen)
            ?: opens?.let { pm.queryIntentActivities(it, 0) }?.firstNotNullOfOrNull { pm.getLaunchIntentForPackage(it.activityInfo.packageName) }
            ?: Intent(context, MainActivity::class.java)
    }

    /** 홈 화면이 알려 준 크기(dp): 세로와 가로, 접은 화면과 펼친 화면. 모르면 빈 목록 */
    fun placed(options: Bundle): List<SizeF> {
        options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)?.let { if (it.isNotEmpty()) return it }
        fun side(k: String) = options.getInt(k).toFloat()
        return listOf(
            SizeF(side(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), side(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)),
            SizeF(side(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), side(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)),
        ).filter { it.width > 0 && it.height > 0 }
    }

    companion object {
        private val REDRAW = setOf(Intent.ACTION_LOCALE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)
        val ALL = listOf(RingWidget(), ClockWidget(), CalendarWidget())
    }
}

/** TextClock 은 홈 화면 앱이 폰 언어로 그리고 앱별 언어를 모른다. 말이 섞이지 않게 위젯의 다른 글도 폰 언어로 쓴다 */
fun Context.phoneLanguage(): Context {
    val l = getSystemService(LocaleManager::class.java).systemLocales
    return if (l.isEmpty) this else createConfigurationContext(Configuration().apply { setLocales(l) })
}
val Context.locale: java.util.Locale get() = resources.configuration.locales[0]

fun batteryNow(context: Context): RingState {
    val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return RingState()
    return RingState(
        battery = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1),
        charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
    )
}

// ── 색 ──

/** 밝은 화면용과 어두운 화면용 색 한 쌍. 어느 쪽인지는 홈 화면이 그릴 때 고른다 */
data class Tone(val day: Int, val night: Int) {
    fun fade(a: Float) = Tone(faded(day, a), faded(night, a))
    private fun faded(c: Int, a: Float) = (c and 0xFFFFFF) or ((a * 255).toInt() shl 24)
}

/** 위젯 하나에 쓰는 색들 */
class Tones(context: Context, p: WidgetPrefs) {
    private val clear = p.density < 40                    // 배경 화면이 비쳐서 배경 색을 믿을 수 없다
    val paper = if (p.paper != 0) Tone(p.paper, p.paper) else context.tone(R.color.surface)
    val ink: Tone
    val soft: Tone
    init {
        val base = context.tone(R.color.ink)
        ink = when {
            p.ink != 0 -> Tone(p.ink, p.ink)
            // shortcut: 배경 화면을 바꿔도 다음에 새로 그릴 때까지 옛 글자 색이다. 불편하다는 말이 나오면 배경 바뀜을 듣는다
            clear -> behind(context).let { wall ->
                fun on(paper: Int) = mix(wall, paper, p.density / 100f).let { bg -> listOf(Color.BLACK, Color.WHITE).maxBy { contrast(it, bg) } }   // 순검정·순백이라야 어떤 색에서도 4.5:1 이 된다
                Tone(on(paper.day), on(paper.night))
            }
            p.paper != 0 -> listOf(base.day, base.night).maxBy { contrast(it, p.paper) }.let { Tone(it, it) }
            else -> base
        }
        fun soften(ink: Int, paper: Int) = mix(ink, paper, 0.25f).takeIf { !clear && contrast(it, paper) >= 4.5f } ?: ink
        soft = if (p.ink == 0 && p.paper == 0 && !clear) context.tone(R.color.ink2) else Tone(soften(ink.day, paper.day), soften(ink.night, paper.night))
    }

    /** 배경에서 안 보이는 색이면 글자 색으로 */
    fun seen(color: Int, need: Float = 3f, instead: Tone = ink) = Tone(
        if (clear || contrast(color, paper.day) >= need) color else instead.day,
        if (clear || contrast(color, paper.night) >= need) color else instead.night,
    )

    /** 글자 색으로 칠한 곳 위에 쓰는 색 */
    val onInk = Tone(cut(ink.day, paper.day), cut(ink.night, paper.night))
    private fun cut(ink: Int, paper: Int) = if (contrast(ink, paper) >= 4.5f) paper else if (contrast(ink, Color.BLACK) > contrast(ink, Color.WHITE)) Color.BLACK else Color.WHITE

    /** 배경 화면에서 가장 넓은 색. 모르면 어둡다고 본다 */
    private fun behind(context: Context) = runCatching {
        WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)!!.primaryColor.toArgb()
    }.getOrDefault(Color.BLACK)

    private fun Context.tone(res: Int): Tone {
        fun at(night: Int) = createConfigurationContext(Configuration().apply { uiMode = night }).getColor(res)
        return Tone(at(Configuration.UI_MODE_NIGHT_NO), at(Configuration.UI_MODE_NIGHT_YES))
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun part(shift: Int) = ((a shr shift and 255) + ((b shr shift and 255) - (a shr shift and 255)) * t).toInt()
        return Color.rgb(part(16), part(8), part(0))
    }
}

/** 홈 화면은 크기가 바뀌어도 있던 뷰를 다시 쓴다. 앞 크기에서 숨긴 것이 남지 않게 늘 켜고 끄기를 둘 다 적는다 */
fun RemoteViews.show(id: Int, on: Boolean) = setViewVisibility(id, if (on) View.VISIBLE else View.GONE)

fun RemoteViews.tint(id: Int, method: String, t: Tone) = setColorStateList(id, method, ColorStateList.valueOf(t.day), ColorStateList.valueOf(t.night))

// ── 글자 ──

/** 굵기 네 가지. RemoteViews 로는 글꼴을 못 바꿔 글에 입혀 보낸다 */
val WEIGHTS = listOf(R.string.widget_weight_light, R.string.widget_weight_normal, R.string.widget_weight_bold, R.string.widget_weight_black)
private val FAMILIES = listOf("sans-serif-light", "sans-serif", "sans-serif", "sans-serif-black")

fun weighted(s: CharSequence, weight: Int, from: Int = 0, to: Int = s.length): SpannableString = SpannableString(s).apply {
    setSpan(TypefaceSpan(FAMILIES[weight]), from, to, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
    if (weight == 2) setSpan(StyleSpan(Typeface.BOLD), from, to, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
}

fun paintOf(weight: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(FAMILIES[weight], if (weight == 2) Typeface.BOLD else Typeface.NORMAL) }

fun RemoteViews.words(id: Int, s: CharSequence, size: Float, weight: Int, tone: Tone) {
    setTextViewText(id, weighted(s, weight))
    style(id, size, tone)
}

/** 시스템이 그리는 시각·날짜. 꼴은 12시간·24시간 따로 */
fun RemoteViews.clock(id: Int, h12: CharSequence, h24: CharSequence, size: Float, tone: Tone) {
    setCharSequence(id, "setFormat12Hour", h12)
    setCharSequence(id, "setFormat24Hour", h24)
    style(id, size, tone)
}

private fun RemoteViews.style(id: Int, size: Float, tone: Tone) {
    setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, size)
    setColorInt(id, "setTextColor", tone.day, tone.night)
}

private val widths = HashMap<String, Float>()
/** 글자 크기 1 일 때의 폭. [formats] 가운데, 또 한 해의 날짜·시각 가운데 가장 긴 것으로 잰다 */
private fun widest(context: Context, formats: List<String>, weight: Int): Float = widths.getOrPut("${context.locale}|$weight|$formats") {
    val paint = paintOf(weight).apply { textSize = 100f }
    formats.maxOf { f ->
        val name = SimpleDateFormat(f, context.locale)
        // 하루와 67분씩 나아가면 열두 달, 요일, 시, 분이 고루 섞인다
        (0L until 366).maxOf { i -> name.format(Date(i * (86_400_000 + 67 * 60_000))).lines().maxOf(paint::measureText) }
    } / 100
}

/**
 * [w]×[h] dp 에 드는 가장 큰 글자 크기의 [base] 배가 처음 값이고, 사용자가 키워도([pct]) 자리를 안 넘는다. [most] 는 자리가 남아도 안 넘을 크기.
 * 폭의 여유 6% 는 폰의 '굵은 글꼴' 설정 몫이다.
 */
fun fitText(context: Context, formats: List<String>, weight: Int, w: Float, h: Float, pct: Int, most: Float = Float.MAX_VALUE, base: Float = 0.8f): Float {
    val lines = formats.maxOf { it.count { c -> c == '\n' } + 1 }
    val room = min(w / widest(context, formats, weight) * 0.94f, h / lines / LINE)
    return min(room, min(room * base, most) * pct / 100)
}
/** 글꼴 여백을 뺀 한 줄의 높이. 글자 크기에 대한 비율 */
const val LINE = 1.18f
