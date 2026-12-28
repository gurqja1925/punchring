package app.punchring.model

import android.content.Context
import android.content.SharedPreferences
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import app.punchring.R
import kotlin.reflect.KProperty

// 저장되는 것은 상수 이름이다. 쓰던 이름은 바꾸거나 지우지 않는다. label 은 문자열 리소스 id

enum class RingStyle(val label: Int) {
    SOLID(R.string.ring_style_solid), GRADIENT(R.string.ring_style_gradient), SEGMENT(R.string.ring_style_segment), DOUBLE(R.string.ring_style_double),
    DOTS(R.string.ring_style_dots), GLOW(R.string.ring_style_glow), WAVE(R.string.ring_style_wave), SNOW(R.string.ring_style_snow),
    // ── 링 구역: 새 모양 ──
    BLOSSOM(R.string.ring_style_blossom), SUNFLOWER(R.string.ring_style_sunflower), CAT(R.string.ring_style_cat), DUCKS(R.string.ring_style_ducks),
    TRAIN(R.string.ring_style_train), ROCKET(R.string.ring_style_rocket), STARS(R.string.ring_style_stars), BULBS(R.string.ring_style_bulbs),
    LOCK(R.string.ring_style_lock), PULSE(R.string.ring_style_pulse), GEAR(R.string.ring_style_gear), TWIST(R.string.ring_style_twist),
    PIANO(R.string.ring_style_piano), DONUT(R.string.ring_style_donut), ZIPPER(R.string.ring_style_zipper), PATCH(R.string.ring_style_patch),
}
/** 링 양옆에 쓸 것. 고르는 창에 이 순서로 나온다: 자주 볼 것부터 */
enum class SideItem(val label: Int) {
    BATTERY(R.string.side_battery), CLOCK(R.string.side_clock), DATE(R.string.side_date), WEEKDAY(R.string.side_weekday), FULL_DATE(R.string.side_full_date),
    NOTICE_COUNT(R.string.side_notice_count), TIMER_LEFT(R.string.side_timer_left),
    CONNECTION(R.string.side_connection), CONNECTION_ICON(R.string.side_connection_icon), CARRIER(R.string.side_carrier), VPN(R.string.side_vpn),
    DATA_SPEED(R.string.side_data_speed), SOUND(R.string.side_sound), STATUS_ICONS(R.string.side_status_icons),
    ALARM(R.string.side_alarm), FULL_IN(R.string.side_full_in), CHARGE_SPEED(R.string.side_charge_speed),   // 알릴 것이 있을 때만 나온다
    DAYS_LEFT(R.string.side_days_left), MY_TEXT(R.string.side_my_text),
    HEAT(R.string.side_heat), FREE_SPACE(R.string.side_free_space), MEMORY(R.string.side_memory),
    EMPTY(R.string.side_empty),
}
/** NOTICES(쌓인 알림을 카드로)와 REDRAW(링 다시 그리기)는 RingOverlay 가, 나머지는 Quick 이 한다 */
enum class LongPress(val label: Int) {
    TORCH(R.string.press_torch), TIMER(R.string.press_timer), NOTICES(R.string.press_notices), REDRAW(R.string.press_redraw),
    APP(R.string.press_app), NONE(R.string.press_none),
}
/** 짧게 누르기. 바가 떠 있거나 타이머가 울리면 그 일이 먼저다. TO_START(보던 목록을 처음으로)는 Quick 이, PHONE(폰 상태 카드)은 RingOverlay 가 한다 */
enum class Tap(val label: Int) { TO_START(R.string.tap_to_start), PHONE(R.string.tap_phone), NONE(R.string.press_none) }
/** 링을 놓는 곳: 카메라 구멍 둘레, 상단바 왼쪽 끝, 상단바 오른쪽 끝 */
enum class Mount(val label: Int) { CAMERA(R.string.mount_camera), BAR_START(R.string.mount_bar_start), BAR_END(R.string.mount_bar_end) }
/** 상단바에 놓은 링의 가운데. CAMERA 에서는 안 쓴다 */
enum class Inside(val label: Int) { NONE(R.string.inside_none), BATTERY(R.string.inside_battery), LINK(R.string.inside_link) }
enum class BarShape(val label: Int) { PILL(R.string.bar_shape_pill), BOX(R.string.bar_shape_box), BARE(R.string.bar_shape_bare) }
/** SHORT 는 구멍을 한가운데 두고 양옆에 그림 하나, 값 하나. LONG 은 0.4 까지의 배치(오른쪽에 긴 글) */
enum class BarLength(val label: Int) { SHORT(R.string.bar_length_short), LONG(R.string.bar_length_long) }
/** 카드가 열리는 자리: 링을 덮고, 링 아래로 띄우고, 화면 아래 엄지 가까이 */
enum class CardPlace(val label: Int) { OVER_RING(R.string.card_place_over), UNDER_RING(R.string.card_place_under), BOTTOM(R.string.card_place_bottom) }

/** 모양·색·옆 글자를 한 번에 입히는 묶음. [Prefs.wear] 로 입힌다 */
data class Preset(val label: Int, val style: RingStyle, val ringColor: Int, val leftItems: List<SideItem>, val rightItems: List<SideItem>)
val PRESETS = listOf(
    Preset(R.string.ring_preset_plain, RingStyle.SOLID, 0xFF4F8CFF.toInt(), listOf(), listOf(SideItem.BATTERY)),
    Preset(R.string.ring_preset_sea, RingStyle.WAVE, 0xFF35C2F0.toInt(), listOf(SideItem.CLOCK), listOf(SideItem.BATTERY)),
    // ── 링 구역: 새 조합 ──
    Preset(R.string.ring_preset_spring, RingStyle.BLOSSOM, 0xFFFF6FA5.toInt(), listOf(SideItem.FULL_DATE), listOf(SideItem.BATTERY)),
    Preset(R.string.ring_preset_cat, RingStyle.CAT, 0xFFFFD23F.toInt(), listOf(), listOf(SideItem.CLOCK)),
    Preset(R.string.ring_preset_night, RingStyle.STARS, 0xFFA678FF.toInt(), listOf(SideItem.CLOCK), listOf(SideItem.ALARM)),
    Preset(R.string.ring_preset_commute, RingStyle.TRAIN, 0xFF1FC7B0.toInt(), listOf(SideItem.CLOCK), listOf(SideItem.CONNECTION_ICON)),
)

/**
 * 설정 저장소. 위치·크기는 화면(접음 cover / 펼침 main)마다 따로 둔다.
 * [splitHome] 을 켜면 [BY_PLACE] 의 값은 홈 화면용이 따로 있다: 링은 `Prefs(context, Hub.state.home)`, 설정의 홈 탭은 `Prefs(context, true)`.
 * [splitTall] 을 켜면 펼친 화면을 세로로 길게 들 때용이 또 따로 있다: 링은 tall 에 [tallNow] 를, 설정의 세로 탭은 true 를 넘긴다.
 * 둘 다 켜면 넷으로 갈린다. 꺼져 있는 쪽은 home·tall 이 무엇이든 같은 값을 읽고 쓴다.
 */
class Prefs(context: Context, private val home: Boolean = false, private val tall: Boolean = false) {
    val sp: SharedPreferences = context.applicationContext.getSharedPreferences("ring", Context.MODE_PRIVATE)
    private fun key(k: String) = if (k !in BY_PLACE) k else k + (if (home && splitHome) HOME else "") + (if (tall && splitTall) TALL else "")

    var enabled by Bool("enabled", true)
    var style by Enum("style", RingStyle.SOLID, RingStyle.entries)
    var ringColor by Int_("ring_color", 0xFF4F8CFF.toInt())
    var chargeColor by Int_("charge_color", 0xFF35C46A.toInt())
    var lowColor by Int_("low_color", 0xFFFF5247.toInt())
    var textColor by Int_("text_color", 0xFFFFFFFF.toInt())
    var showSignal by Bool("dots", true)              // 링 아래 신호 막대
    // 자리마다 고른 차례대로 SIDE_MAX 개까지. 비우려면 빈 목록을 넣는다
    var leftItems by Items("left")
    var rightItems by Items("right", SideItem.BATTERY)
    var belowItems by Items("below")
    var gauge by Bool("gauge", true)                  // 소리·밝기 게이지
    var privacyColor by Bool("privacy", true)         // 카메라·마이크 사용 표시
    var modeBlip by Bool("mode_blip", true)
    var bar by Bool("bar", true)                      // 링 옆 바 전체
    var barMusic by Bool("bar_music", true)
    var barNotice by Bool("bar_notice", true)
    var barCharging by Bool("bar_charging", true)
    var longPress by Enum("long_press", LongPress.TIMER, LongPress.entries)
    var longPressApp by Str("long_press_app", "")
    var timerMinutes by Int_("timer_minutes", 3)
    var hideFinance by Bool("hide_finance", true)
    var hideLandscape by Bool("hide_landscape", true)
    var dimNight by Bool("dim_night", false)          // 22시~7시 어둡게
    var hiddenApps: Set<String>
        get() = sp.getStringSet("hidden_apps", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("hidden_apps", v).apply()
    var mutedApps: Set<String>                        // 바에 알림을 안 띄울 앱
        get() = sp.getStringSet("muted_apps", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("muted_apps", v).apply()

    // ── core 구역 (타이머·숨기기) ──
    var timerSound by Bool("timer_sound", false)      // 끝나면 폰 알람 소리로, 알람 음량으로. 꺼 두면 0.1.2 처럼 알림 소리 한 번
    var timerVibrate by Bool("timer_vibrate", true)
    var timerFlash by Bool("timer_flash", false)      // 손전등 깜빡임
    var hideUpsideDown by Bool("hide_upside_down", false)   // 안쪽(main) 화면을 거꾸로 돌렸을 때
    var hideGames by Bool("hide_games", false)
    var hideVideos by Bool("hide_videos", false)
    var barCall by Bool("bar_call", true)             // 전화
    var barRoute by Bool("bar_route", true)           // 길 안내
    var barProgress by Bool("bar_progress", true)     // 배달·내려받기처럼 진행 중인 일
    var swipeClears by Bool("swipe_clears", false)    // 알림 카드를 밀어 치우면 알림창의 알림도 지우기

    // ── 링 구역 (링·옆 글자·바) ──
    var antiBurn by Bool("anti_burn", true)           // 화면 자국 막기
    var timerRing by Bool("timer_ring", false)        // 타이머가 도는 동안 링이 남은 시간만큼
    var textSize by Int_("text_size", 13)             // 옆 글자 크기(dp)
    var textWeight by Int_("text_weight", 600)        // 옆 글자 굵기(100~900)
    var dayDate by Int_("day_date", 0)                // 남은 날을 셀 날짜(LocalDate.toEpochDay). 안 정했으면 0
    var dayName by Str("day_name", "")
    var myText by Str("my_text", "")
    var appColors: Map<String, Int>                   // 앱(패키지 이름)마다 링 색
        get() = sp.getStringSet("app_colors", emptySet())!!
            .mapNotNull { s -> s.substringAfterLast('=').toIntOrNull()?.let { s.substringBeforeLast('=') to it } }.toMap()
        set(v) = sp.edit().putStringSet("app_colors", v.map { "${it.key}=${it.value}" }.toSet()).apply()
    var matchBackdrop by Bool("match_backdrop", false)   // 링 색을 뒤 배경에 맞추기
    var barShape by Enum("bar_shape", BarShape.PILL, BarShape.entries)
    var barLength by Enum("bar_length", BarLength.SHORT, BarLength.entries)
    var cardPlace by Enum("card_place", CardPlace.OVER_RING, CardPlace.entries)
    var barWave by Bool("bar_wave", false)            // 재생 중 움직이는 표시. LONG 에서만 듣는다(SHORT 에는 늘 있다)
    var barRecording by Bool("bar_recording", false)  // 화면 녹화 중 표시
    var tap by Enum("tap", Tap.NONE, Tap.entries)
    var mount by Enum("mount", Mount.CAMERA, Mount.entries)
    var inside by Enum("inside", Inside.BATTERY, Inside.entries)

    // ── 설정 화면 구역 ──
    /** 홈과 앱 따로. 처음 켤 때 지금 값을 홈용으로 베껴, 켠 순간에는 그대로 보이고 그 뒤로는 서로 안 흔들린다. */
    var splitHome by Split("split_home", "" to HOME, TALL to HOME + TALL)
    /** 펼친 화면을 세로로 길게 들 때 따로. 켜는 뜻은 [splitHome] 과 같다. */
    var splitTall by Split("split_tall", "" to TALL, HOME to HOME + TALL)

    /** 아래 자리는 비운다: 어느 묶음이든 고르면 그림에 보인 그대로가 된다 */
    fun wear(p: Preset) { style = p.style; ringColor = p.ringColor; leftItems = p.leftItems; rightItems = p.rightItems; belowItems = listOf() }

    // ── 자리 ──

    /**
     * 화면마다 따로: 자동으로 찾은 구멍에서 얼마나 옮길지(px), 링 안지름 더하기(px), 굵기(px).
     * 상단바에 놓을 때 것은 또 따로이고 왼쪽 끝과 오른쪽 끝이 같이 쓴다. mount 를 안 적으면 지금 놓은 곳.
     */
    fun fit(screen: String, mount: Mount = this.mount): Fit {
        val at = slot(screen, mount)
        val d = if (mount == Mount.CAMERA) CAMERA_FIT else BAR_FIT
        return Fit(sp.getInt(key("dx_$at"), d.dx), sp.getInt(key("dy_$at"), d.dy), sp.getInt(key("grow_$at"), d.grow), sp.getInt(key("thick_$at"), d.thick))
    }
    fun setFit(screen: String, f: Fit, mount: Mount = this.mount) = sp.edit().put(slot(screen, mount), f).apply()
    fun resetFit(screen: String, mount: Mount = this.mount) = sp.edit().put(slot(screen, mount), null).apply()
    private fun slot(screen: String, mount: Mount) = if (mount == Mount.CAMERA) screen else "${screen}_bar"

    private fun SharedPreferences.Editor.put(screen: String, f: Fit?) = apply {
        for ((k, v) in listOf("dx" to f?.dx, "dy" to f?.dy, "grow" to f?.grow, "thick" to f?.thick))
            key("${k}_$screen").let { if (v == null) remove(it) else putInt(it, v) }
    }

    /**
     * 0.1.2 는 가로세로 비로 갈라 폴드8 바깥 화면도 main 에 적었다([was]). 지금은 다른 이름인 화면을 처음 만나면 그 값을 한 번 물려준다.
     * 업데이트 뒤 맨 처음에 옛 값을 떠 두어, 그 전에 안쪽(main)을 먼저 고쳐도 바깥은 옛 자리 그대로다.
     */
    private fun inherit(was: String, now: String) {
        val first = !sp.contains("fit_kept")
        val from = if (first) was else "kept"
        if (!sp.contains("dx_$from")) { if (first) sp.edit().putBoolean("fit_kept", true).apply(); return }
        if (was == now && !first) return
        val e = sp.edit().putBoolean("fit_kept", true)
        if (was == now) e.put("kept", fit(from, Mount.CAMERA))
        else {
            // 벌써 홈과 앱을(가로와 세로를) 따로 쓰고 있으면 그쪽 것도
            for (s in PLACES) if (!sp.contains("dx_$now$s")) e.put(now + s, fit(from, Mount.CAMERA))
            e.put("kept", null)
        }
        e.apply()
    }

    private inner class Bool(val k: String, val d: Boolean) {
        operator fun getValue(t: Any?, p: KProperty<*>) = sp.getBoolean(key(k), d)
        operator fun setValue(t: Any?, p: KProperty<*>, v: Boolean) = sp.edit().putBoolean(key(k), v).apply()
    }
    private inner class Int_(val k: String, val d: Int) {
        operator fun getValue(t: Any?, p: KProperty<*>) = sp.getInt(key(k), d)
        operator fun setValue(t: Any?, p: KProperty<*>, v: Int) = sp.edit().putInt(key(k), v).apply()
    }
    private inner class Str(val k: String, val d: String) {
        operator fun getValue(t: Any?, p: KProperty<*>) = sp.getString(key(k), d)!!
        operator fun setValue(t: Any?, p: KProperty<*>, v: String) = sp.edit().putString(key(k), v).apply()
    }
    private inner class Enum<E : kotlin.Enum<E>>(val k: String, val d: E, val all: List<E>) {
        operator fun getValue(t: Any?, p: KProperty<*>): E = sp.getString(key(k), null).let { n -> all.firstOrNull { it.name == n } ?: d }
        operator fun setValue(t: Any?, p: KProperty<*>, v: E) = sp.edit().putString(key(k), v.name).apply()
    }
    /** 상수 이름을 쉼표로 이은 글. 빈 목록은 EMPTY 로 적어, 아직 안 고른 것(처음 값)과 가른다. 아는 이름이 하나도 없으면 처음 값 */
    private inner class Items(val k: String, vararg val d: SideItem) {
        operator fun getValue(t: Any?, p: KProperty<*>): List<SideItem> =
            tidy(sp.getString(key(k), "")!!.split(',').mapNotNull { n -> SideItem.entries.firstOrNull { it.name == n } }.ifEmpty { d.asList() })
        operator fun setValue(t: Any?, p: KProperty<*>, v: List<SideItem>) = sp.edit().putString(key(k), tidy(v).ifEmpty { listOf(SideItem.EMPTY) }.joinToString(",") { it.name }).apply()
        private fun tidy(v: List<SideItem>) = (v.distinct() - SideItem.EMPTY).take(SIDE_MAX)
    }
    /** 따로 쓰기 스위치. 처음 켤 때 [copies] 의 앞 갈래를 뒤 갈래로 베낀다. 앞에 없는 값은 처음 값이라는 뜻이므로 뒤에서도 지운다 */
    private inner class Split(val k: String, vararg val copies: Pair<String, String>) {
        operator fun getValue(t: Any?, p: KProperty<*>) = sp.getBoolean(k, false)
        operator fun setValue(t: Any?, p: KProperty<*>, on: Boolean) {
            val e = sp.edit().putBoolean(k, on)
            if (on && !sp.contains(k)) {
                val all = sp.all
                for (name in BY_PLACE) for ((from, to) in copies) when (val v = all[name + from]) {
                    is Boolean -> e.putBoolean(name + to, v)
                    is Int -> e.putInt(name + to, v)
                    is String -> e.putString(name + to, v)
                    else -> e.remove(name + to)
                }
            }
            e.apply()
        }
    }

    companion object {
        private const val HOME = "_home"
        private const val TALL = "_tall"
        /** [BY_PLACE] 의 키에 붙는 뒷말 넷 */
        val PLACES = listOf("", HOME, TALL, HOME + TALL)
        /** 옆·아래 자리마다 넣을 수 있는 개수 */
        const val SIDE_MAX = 4
        // 위치·크기의 처음 값. 상단바용 grow 는 링이 스스로 정한 크기에 더하는 값이라 0
        private val CAMERA_FIT = Fit(0, 0, 6, 9)
        private val BAR_FIT = Fit(0, 0, 0, 7)
        // 직접 쓰는 글의 길이 한도. 설정 화면의 입력 칸과 설정 파일(SettingsFile)이 같이 쓴다
        const val DAY_NAME_MAX = 10
        const val MY_TEXT_MAX = 20
        /** 홈과 앱, 가로와 세로에서 따로 쓰는 값의 키: 모양·색·옆 글자·놓는 곳·위치·크기 */
        val BY_PLACE = setOf("style", "dots", "ring_color", "charge_color", "low_color", "text_color", "left", "right", "below", "text_size", "text_weight", "mount", "inside") +
            listOf("dx", "dy", "grow", "thick").flatMap { listOf("${it}_cover", "${it}_main", "${it}_cover_bar", "${it}_main_bar") }

        /** 접는 폰: 펼친 큰 화면은 main, 접은 화면·보통 폰은 cover. 큰 태블릿도 main. */
        fun screenOf(context: Context): String {
            val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return "cover"
            val m = DisplayMetrics().also { @Suppress("DEPRECATION") display.getRealMetrics(it) }
            // 해상도 설정이 바꾸는 m 의 크기 말고 패널의 진짜 픽셀을 쓴다. xdpi 도 패널 값이라 화면 배율을 안 탄다
            val w = display.mode.physicalWidth
            val h = display.mode.physicalHeight
            return screenKind(w, h, m.xdpi).also { Prefs(context).inherit(was = if (maxOf(w, h) < minOf(w, h) * 1.6f) "main" else "cover", now = it) }
        }

        /** 펼친 화면(main)이고 지금 세로가 더 긴가. 분할 화면에 안 흔들리게 창이 아니라 화면 전체를 본다. [splitTall] 은 안 본다 */
        fun tallNow(context: Context): Boolean {
            val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return false
            val m = DisplayMetrics().also { @Suppress("DEPRECATION") display.getRealMetrics(it) }
            return m.heightPixels > m.widthPixels && screenOf(context) == "main"
        }

        /** 짧은 변의 진짜 길이로 가른다. 폰과 접은 화면은 3.2인치를 안 넘고(폴드8 바깥 2.9), 펼친 화면은 4.5인치가 넘는다. */
        fun screenKind(w: Int, h: Int, dpi: Float) = if (minOf(w, h) / dpi >= 3.8f) "main" else "cover"
    }
}

data class Fit(val dx: Int, val dy: Int, val grow: Int, val thick: Int)
