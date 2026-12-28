package app.punchring.core

import android.content.Context
import app.punchring.model.BarLength
import app.punchring.model.BarShape
import app.punchring.model.CardPlace
import app.punchring.model.Inside
import app.punchring.model.LongPress
import app.punchring.model.Mount
import app.punchring.model.Prefs
import app.punchring.model.RingStyle
import app.punchring.model.SideItem
import app.punchring.model.Tap
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** 설정을 글 하나로 내보내고 불러온다. 파일 고르기와 읽고 쓰기는 설정 화면이 한다. */
object SettingsFile {
    private const val VERSION = 1
    private const val PKG_MAX = 255      // 패키지 이름은 폴더 이름이 되므로 이보다 길 수 없다

    /**
     * 키마다 받아들이는 값. [Prefs] 에 키를 더하면 여기에도 적는다(SettingsFileTest 가 빠진 것을 잡는다).
     * 자료형이 틀린 값이 저장소에 들어가면 앱이 켜질 때마다 죽으므로, 여기 맞는 것만 넣는다.
     */
    private val rules: Map<String, (Any) -> Boolean> = buildMap {
        fun add(vararg keys: String, ok: (Any) -> Boolean) = keys.forEach { k -> for (place in if (k in Prefs.BY_PLACE) Prefs.PLACES else listOf("")) put(k + place, ok) }
        fun name(all: List<Enum<*>>) = { v: Any -> all.any { it.name == v } }
        fun number(range: IntRange) = { v: Any -> v is Int && v in range }
        fun text(max: Int) = { v: Any -> v is String && v.length <= max }
        fun items(v: Any) = v is String && v.split(',').let { all -> all.size <= Prefs.SIDE_MAX && all.toSet().size == all.size && all.all { n -> SideItem.entries.any { it.name == n } } }
        fun words(ok: (String) -> Boolean) = { v: Any -> v is Set<*> && v.all { it is String && ok(it) } }

        add(
            "enabled", "gauge", "privacy", "mode_blip", "bar", "bar_music", "bar_notice", "bar_charging", "bar_call", "bar_route", "bar_progress", "hide_finance", "hide_landscape", "dim_night",
            "timer_sound", "timer_vibrate", "timer_flash", "hide_upside_down", "hide_games", "hide_videos", "swipe_clears",
            "anti_burn", "timer_ring", "match_backdrop", "bar_wave", "bar_recording", "split_home", "split_tall", "fit_kept",
        ) { it is Boolean }
        add("dots") { it is Boolean }
        add("ring_color", "charge_color", "low_color", "text_color") { it is Int }
        add("style", ok = name(RingStyle.entries))
        add("left", "right", "below", ok = ::items)
        add("long_press", ok = name(LongPress.entries))
        add("tap", ok = name(Tap.entries))
        add("mount", ok = name(Mount.entries))
        add("inside", ok = name(Inside.entries))
        add("bar_shape", ok = name(BarShape.entries))
        add("bar_length", ok = name(BarLength.entries))
        add("card_place", ok = name(CardPlace.entries))
        add("timer_minutes", ok = number(1..24 * 60))
        add("text_size", ok = number(6..40))
        add("text_weight", ok = number(100..900))
        add("day_date", ok = number(-100_000..100_000))
        add("long_press_app", ok = text(PKG_MAX))
        add("day_name", ok = text(Prefs.DAY_NAME_MAX))
        add("my_text", ok = text(Prefs.MY_TEXT_MAX))
        add("hidden_apps", "muted_apps", ok = words { it.length <= PKG_MAX })
        add("app_colors", ok = words { "=" in it && it.substringBeforeLast('=').length <= PKG_MAX && it.substringAfterLast('=').toIntOrNull() != null })
        for (screen in listOf("cover", "main", "cover_bar", "main_bar", "kept")) {       // kept: 0.1.2 에서 이어받을 자리(Prefs.inherit)
            // 설정 화면의 눈금이 낼 수 있는 값(좌우는 긴 변 3120px 의 절반까지)보다 조금 넉넉히
            add("dx_$screen", ok = number(-2_000..2_000))
            add("dy_$screen", ok = number(-300..300))
            add("grow_$screen", ok = number(-150..200))
            add("thick_$screen", ok = number(1..40))
        }
    }

    fun export(context: Context): String {
        val settings = JSONObject()
        for ((k, v) in Prefs(context).sp.all.toSortedMap()) if (v != null && rules[k]?.invoke(v) == true) settings.put(k, if (v is Set<*>) JSONArray(v) else v)
        return JSONObject().put("punchring", VERSION).put("settings", settings).toString(2)
    }

    /** 하나라도 틀린 글이면 아무것도 바꾸지 않고 false. 글에 없는 설정은 처음 값이 된다. */
    fun load(context: Context, text: String): Boolean {
        val settings = runCatching { read(text) }.getOrNull() ?: return false
        val e = Prefs(context).sp.edit().clear()
        for ((k, v) in settings) when (v) {
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is String -> e.putString(k, v)
            is Set<*> -> e.putStringSet(k, v.map { "$it" }.toSet())
        }
        return e.commit()
    }

    private fun read(text: String): Map<String, Any>? {
        val reader = JSONTokener(text)
        val file = reader.nextValue() as JSONObject
        if (reader.nextClean() != '\u0000' || file.get("punchring") != VERSION) return null
        val settings = file.getJSONObject("settings")
        val out = settings.keys().asSequence().associateWith { k -> settings.get(k).let { v -> if (v is JSONArray) List(v.length(), v::get).toSet() else v } }
        return out.takeIf { it.all { (k, v) -> rules[k]?.invoke(v) == true } }
    }
}
