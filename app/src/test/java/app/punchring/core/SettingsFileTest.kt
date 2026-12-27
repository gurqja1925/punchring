package app.punchring.core

import app.punchring.model.Fit
import app.punchring.model.Prefs
import app.punchring.model.RingStyle
import app.punchring.model.SideItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.util.ReflectionHelpers
import java.io.File

@RunWith(RobolectricTestRunner::class)
class SettingsFileTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs get() = Prefs(app)

    @Test fun roundTrip() {
        prefs.style = RingStyle.WAVE; prefs.splitHome = true; Prefs(app, true).left = SideItem.CLOCK
        prefs.ringColor = -1; prefs.myText = "안녕 \"나\"\n둘째 줄"; prefs.hiddenApps = setOf("a.b", "c.d"); prefs.appColors = mapOf("x.y" to -5)
        prefs.setFit("cover", Fit(-12, 3, 20, 11)); Prefs.screenOf(app)
        val before = prefs.sp.all
        app.getSharedPreferences("front", 0).edit().putString("pkg", "비밀.앱").commit()
        val text = SettingsFile.export(app)
        assertFalse("앞 앱 기록은 없다", "비밀" in text)
        prefs.sp.edit().clear().putInt("timer_minutes", 9).commit()
        assertTrue(SettingsFile.load(app, text))
        assertEquals("파일에 없는 것은 처음 값", before, prefs.sp.all)
        assertTrue(SettingsFile.load(app, """{"punchring":1,"settings":{}}""")); assertTrue(prefs.sp.all.isEmpty())
    }

    @Test fun badFilesChangeNothing() {
        prefs.timerMinutes = 9; prefs.left = SideItem.CLOCK
        val before = prefs.sp.all
        fun one(entry: String) = """{"punchring":1,"settings":{"bar":false,$entry}}"""
        val bad = listOf(
            "", "안녕", "{", "[]", "null", "{}", """{"punchring":1}""", """{"punchring":1,"settings":[]}""", """{"settings":{"bar":false}}""",
            """{"punchring":2,"settings":{"bar":false}}""", """{"punchring":"1","settings":{"bar":false}}""", one("\"dots\":true").dropLast(3), one("\"dots\":true") + "x",
            "[".repeat(100_000),
            one("\"모르는_키\":1"), one("\"split_home_home\":true"), one("\"timer_minutes_home\":3"),
            one("\"timer_minutes\":\"3\""), one("\"timer_minutes\":3.5"), one("\"timer_minutes\":true"), one("\"dots\":1"), one("\"my_text\":3"), one("\"style\":{}"), one("\"dots\":null"),
            one("\"timer_minutes\":0"), one("\"timer_minutes\":99999999999"), one("\"ring_color\":4294967296"), one("\"thick_main\":0"), one("\"dx_cover\":100000"),
            one("\"style\":\"없는모양\""), one("\"left\":\"\""), one("\"hidden_apps\":\"a\""), one("\"hidden_apps\":[1]"), one("\"hidden_apps\":[[]]"), one("\"app_colors\":[\"a.b\"]"),
            one("\"my_text\":\"${"가".repeat(21)}\""), one("\"day_name\":\"${"가".repeat(11)}\""), one("\"long_press_app\":\"${"a".repeat(256)}\""),
            one("\"hidden_apps\":[\"${"a".repeat(256)}\"]"), one("\"app_colors\":[\"${"a".repeat(256)}=1\"]"),
        )
        for (text in bad) { assertFalse(text.take(80), SettingsFile.load(app, text)); assertEquals(text.take(80), before, prefs.sp.all) }
        assertTrue(SettingsFile.load(app, one("\"timer_minutes\":3")))
        assertTrue("한도까지는 된다", SettingsFile.load(app, one("\"my_text\":\"${"가".repeat(20)}\",\"day_name\":\"${"가".repeat(10)}\"")))
    }

    /** Prefs 에 새 키를 더하고 SettingsFile 에 안 적으면 그 설정이 파일에서 빠진다 */
    @Test fun knowsEveryKey() {
        val rules = ReflectionHelpers.getField<Map<String, *>>(SettingsFile, "rules").keys
        val source = File("src/main/java/app/punchring/model/Prefs.kt").readText()
        val keys = Regex("""by (?:Bool|Int_|Str|Enum)\("(\w+)"|(?:getStringSet|getBoolean)\("(\w+)"""").findAll(source).map { it.groupValues[1] + it.groupValues[2] }.toSet()
        assertTrue(keys.size > 30)
        assertEquals(emptySet<String>(), keys - rules)
        val places = ReflectionHelpers.getStaticField<Set<String>>(Prefs::class.java, "BY_PLACE")
        assertEquals(emptySet<String>(), places.map { it + "_home" }.toSet() - rules)
    }
}
