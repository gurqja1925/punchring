package app.punchring.core

import app.punchring.model.BarLength
import app.punchring.model.Fit
import app.punchring.model.Mount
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
        prefs.style = RingStyle.WAVE; prefs.splitHome = true; Prefs(app, true).leftItems = listOf(SideItem.CLOCK)
        prefs.splitTall = true; Prefs(app, true, true).run { belowItems = listOf(SideItem.DATE, SideItem.VPN); mount = Mount.BAR_END; setFit("main", Fit(1, 2, 3, 4)) }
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

    /** 0.2.0 이 내보낸 파일 */
    @Test fun loadsOldFile() {
        assertTrue(SettingsFile.load(app, """{"punchring":1,"settings":{"app_colors":["a.b=-5"],"dots":false,"dx_cover":-12,"dx_cover_home":3,"dy_cover":4,"fit_kept":true,"grow_cover":14,
            "hide_finance":true,"left":"CLOCK","left_home":"EMPTY","long_press":"TORCH","right":"EMPTY","right_home":"ALARM","split_home":true,"style":"WAVE","style_home":"CAT","text_size":15,"thick_cover":11,"timer_minutes":9}}"""))
        prefs.run { assertEquals(listOf(SideItem.CLOCK), leftItems); assertTrue(rightItems.isEmpty()); assertEquals(Fit(-12, 4, 14, 11), fit("cover")); assertEquals(9, timerMinutes); assertEquals(Mount.CAMERA, mount) }
        Prefs(app, true, true).run { assertTrue(leftItems.isEmpty()); assertEquals(listOf(SideItem.ALARM), rightItems); assertEquals(RingStyle.CAT, style); assertEquals(3, fit("cover").dx) }
    }

    @Test fun badFilesChangeNothing() {
        prefs.timerMinutes = 9; prefs.leftItems = listOf(SideItem.CLOCK)
        val before = prefs.sp.all
        fun one(entry: String) = """{"punchring":1,"settings":{"bar":false,$entry}}"""
        val bad = listOf(
            "", "안녕", "{", "[]", "null", "{}", """{"punchring":1}""", """{"punchring":1,"settings":[]}""", """{"settings":{"bar":false}}""",
            """{"punchring":2,"settings":{"bar":false}}""", """{"punchring":"1","settings":{"bar":false}}""", one("\"dots\":true").dropLast(3), one("\"dots\":true") + "x",
            "[".repeat(100_000),
            one("\"모르는_키\":1"), one("\"split_home_home\":true"), one("\"timer_minutes_home\":3"),
            one("\"timer_minutes\":\"3\""), one("\"timer_minutes\":3.5"), one("\"timer_minutes\":true"), one("\"dots\":1"), one("\"my_text\":3"), one("\"style\":{}"), one("\"dots\":null"),
            one("\"timer_minutes\":0"), one("\"timer_minutes\":99999999999"), one("\"ring_color\":4294967296"), one("\"thick_main\":0"), one("\"dx_cover\":-2001"), one("\"dy_main_bar\":301"), one("\"grow_cover\":-151"), one("\"thick_main_home\":41"),
            one("\"style\":\"없는모양\""), one("\"left\":\"\""),
            one("\"left\":\"CLOCK,없는것\""), one("\"left\":\"CLOCK,\""), one("\"left\":\"CLOCK, DATE\""), one("\"right\":\"CLOCK,CLOCK\""), one("\"below\":\"CLOCK,DATE,VPN,HEAT,ALARM\""), one("\"below\":[\"CLOCK\"]"),
            one("\"bar_length\":\"MIDDLE\""), one("\"bar_length\":true"), one("\"bar_length_home\":\"LONG\""),
            one("\"mount\":\"BAR\""), one("\"tap_home\":\"NONE\""), one("\"thick_main_bar\":0"), one("\"left_tall_home\":\"CLOCK\""),
            one("\"hidden_apps\":\"a\""), one("\"hidden_apps\":[1]"), one("\"hidden_apps\":[[]]"), one("\"app_colors\":[\"a.b\"]"),
            one("\"my_text\":\"${"가".repeat(21)}\""), one("\"day_name\":\"${"가".repeat(11)}\""), one("\"long_press_app\":\"${"a".repeat(256)}\""),
            one("\"hidden_apps\":[\"${"a".repeat(256)}\"]"), one("\"app_colors\":[\"${"a".repeat(256)}=1\"]"),
        )
        for (text in bad) { assertFalse(text.take(80), SettingsFile.load(app, text)); assertEquals(text.take(80), before, prefs.sp.all) }
        assertTrue(SettingsFile.load(app, one("\"timer_minutes\":3"))); assertEquals("0.4 의 파일은 짧은 알약이 된다", BarLength.SHORT, prefs.barLength)
        assertTrue(SettingsFile.load(app, one("\"bar_length\":\"LONG\""))); assertEquals(BarLength.LONG, prefs.barLength)
        assertTrue(SettingsFile.load(app, one("\"below_home_tall\":\"CLOCK,DATE,VPN,HEAT\",\"tap\":\"PHONE\",\"inside_tall\":\"LINK\",\"dx_main_bar_tall\":-9")))
        // 설정 화면의 눈금 끝: 구멍을 못 찾은 3120px 폰을 눕혔을 때
        assertTrue(SettingsFile.load(app, one("\"dx_cover\":-1560,\"dy_cover\":200,\"grow_cover\":80,\"thick_cover\":30,\"dx_main_bar\":1184,\"grow_main_bar\":-100")))
        assertTrue("한도까지는 된다", SettingsFile.load(app, one("\"my_text\":\"${"가".repeat(20)}\",\"day_name\":\"${"가".repeat(10)}\"")))
    }

    /** Prefs 에 새 키를 더하고 SettingsFile 에 안 적으면 그 설정이 파일에서 빠진다 */
    @Test fun knowsEveryKey() {
        val rules = ReflectionHelpers.getField<Map<String, *>>(SettingsFile, "rules").keys
        val source = File("src/main/java/app/punchring/model/Prefs.kt").readText()
        val keys = Regex("""by (?:Bool|Int_|Str|Enum|Items|Split)\("(\w+)"|getStringSet\("(\w+)"""").findAll(source).map { it.groupValues[1] + it.groupValues[2] }.toSet()
        assertTrue(keys.size > 30)
        assertEquals(emptySet<String>(), keys - rules)
        assertEquals(emptySet<String>(), Prefs.BY_PLACE.flatMap { k -> Prefs.PLACES.map { k + it } }.toSet() - rules)
    }
}
