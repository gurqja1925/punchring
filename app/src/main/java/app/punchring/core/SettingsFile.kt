package app.punchring.core

import android.content.Context
import app.punchring.model.BarShape
import app.punchring.model.CardPlace
import app.punchring.model.LongPress
import app.punchring.model.Prefs
import app.punchring.model.RingStyle
import app.punchring.model.SideItem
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
        fun add(vararg keys: String, home: Boolean = false, ok: (Any) -> Boolean) = keys.forEach { put(it, ok); if (home) put(it + "_home", ok) }
        fun name(all: List<Enum<*>>) = { v: Any -> all.any { it.name == v } }
        fun number(range: IntRange) = { v: Any -> v is Int && v in range }
        fun text(max: Int) = { v: Any -> v is String && v.length <= max }
        fun words(ok: (String) -> Boolean) = { v: Any -> v is Set<*> && v.all { it is String && ok(it) } }

        add(
            "enabled", "gauge", "privacy", "mode_blip", "bar", "bar_music", "bar_notice", "bar_charging", "hide_finance", "hide_landscape", "dim_night",
            "timer_sound", "timer_vibrate", "timer_flash", "hide_upside_down",
            "anti_burn", "timer_ring", "match_backdrop", "bar_wave", "bar_recording", "split_home", "fit_kept",
        ) { it is Boolean }
        add("dots", home = true) { it is Boolean }
        add("ring_color", "charge_color", "low_color", "text_color", home = true) { it is Int }
        add("style", home = true, ok = name(RingStyle.entries))
        add("left", "right", home = true, ok = name(SideItem.entries))
        add("long_press", ok = name(LongPress.entries))
        add("bar_shape", ok = name(BarShape.entries))
        add("card_place", ok = name(CardPlace.entries))
        add("timer_minutes", ok = number(1..24 * 60))
        add("text_size", home = true, ok = number(6..40))
        add("text_weight", home = true, ok = number(100..900))
        add("day_date", ok = number(-100_000..100_000))
        add("long_press_app", ok = text(PKG_MAX))
        add("day_name", ok = text(Prefs.DAY_NAME_MAX))
        add("my_text", ok = text(Prefs.MY_TEXT_MAX))
        add("hidden_apps", "muted_apps", ok = words { it.length <= PKG_MAX })
        add("app_colors", ok = words { "=" in it && it.substringBeforeLast('=').length <= PKG_MAX && it.substringAfterLast('=').toIntOrNull() != null })
        for (screen in listOf("cover", "main", "kept")) {       // kept: 0.1.2 에서 이어받을 자리(Prefs.inherit)
            add("dx_$screen", "dy_$screen", home = true, ok = number(-5_000..5_000))
            add("grow_$screen", home = true, ok = number(-500..500))
            add("thick_$screen", home = true, ok = number(1..100))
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
