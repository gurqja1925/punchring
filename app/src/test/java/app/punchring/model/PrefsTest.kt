package app.punchring.model

import android.content.Context
import android.content.res.Configuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.hypot

@RunWith(RobolectricTestRunner::class)
class PrefsTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = Prefs(app)

    /** 폴드8 바깥(1.58:1, 짧은 변 2.9인치)과 안쪽(4:3). 시험 화면의 xdpi 는 정한 dpi 그대로다 */
    private fun fold8(open: Boolean) = RuntimeEnvironment.setQualifiers(if (open) "ko-rKR-w970dp-h728dp-land-420dpi" else "ko-rKR-w475dp-h751dp-port-420dpi")

    // ── 화면 구분 ──

    @Test fun screenKinds() {
        fun check(want: String, name: String, w: Int, h: Int, inches: Double) {
            val dpi = (hypot(w.toDouble(), h.toDouble()) / inches).toFloat()
            assertEquals(name, want, Prefs.screenKind(w, h, dpi)); assertEquals("$name 눕힘", want, Prefs.screenKind(h, w, dpi))
        }
        check("cover", "폴드8 바깥", 1248, 1972, 5.5); check("main", "폴드8 안쪽", 2448, 1836, 7.6)
        check("cover", "폴드5 바깥", 904, 2316, 6.2); check("main", "폴드5 안쪽", 1812, 2176, 7.6)
        check("cover", "폴드7 바깥", 1080, 2520, 6.5); check("main", "폴드7 안쪽", 1968, 2184, 8.0)
        check("cover", "보통 폰", 1080, 2340, 6.2); check("cover", "가장 큰 폰", 1440, 3120, 6.9)
        check("main", "8.7인치 태블릿", 800, 1340, 8.7); check("main", "11인치 태블릿", 1600, 2560, 11.0)
    }

    /** 앱 창이 작아지거나(분할 화면) 화면 배율을 바꿔도 그대로다 */
    @Test fun screenKindIgnoresWindowAndZoom() {
        for (open in listOf(false, true)) {
            fold8(open)
            val want = if (open) "main" else "cover"
            assertEquals(want, Prefs.screenOf(app))
            for ((dp, dpi) in listOf(340 to 420, 300 to 560, 900 to 300)) {
                val c = app.createConfigurationContext(Configuration(app.resources.configuration).apply { smallestScreenWidthDp = dp; screenWidthDp = dp; densityDpi = dpi })
                assertEquals("$dp $dpi", want, Prefs.screenOf(c))
            }
        }
    }

    // ── 0.1.2 의 자리 이어받기 ──

    private val old = Fit(-12, 4, 14, 11)
    private val new = Fit(30, 0, 6, 9)
    private val default = Fit(0, 0, 6, 9)

    @Test fun fold8CoverInheritsMainOnce() {
        prefs.setFit("main", old)
        fold8(false); assertEquals("cover", Prefs.screenOf(app))
        assertEquals(old, prefs.fit("cover")); assertEquals(old, prefs.fit("main"))
        prefs.resetFit("cover"); Prefs.screenOf(app)
        assertEquals("처음 값으로 돌린 뒤에는 다시 물려주지 않는다", default, prefs.fit("cover"))
    }

    /** 업데이트 뒤 안쪽을 먼저 고치고, 홈과 앱을 나누고 나서 접어도 바깥은 옛 자리다 */
    @Test fun fold8CoverKeepsOldPlaceWhenMainIsEditedFirst() {
        prefs.setFit("main", old)
        fold8(true); Prefs.screenOf(app)
        prefs.setFit("main", new); prefs.splitHome = true
        fold8(false); Prefs.screenOf(app)
        assertEquals(old, prefs.fit("cover")); assertEquals(old, Prefs(app, true).fit("cover")); assertEquals(new, prefs.fit("main"))
        prefs.setFit("cover", default); fold8(true); Prefs.screenOf(app)
        assertEquals(new, prefs.fit("main"))
    }

    @Test fun othersInheritNothing() {
        fold8(true); Prefs.screenOf(app); prefs.setFit("main", new)
        fold8(false); Prefs.screenOf(app)
        assertEquals("새로 깐 폰", default, prefs.fit("cover"))
        prefs.sp.edit().clear().apply()
        prefs.setFit("main", old)                      // 폴드5: 안쪽만 맞춰 둔 사람
        for (q in listOf("sw344dp-w344dp-h882dp-port-420dpi", "sw690dp-w690dp-h829dp-port-420dpi", "sw344dp-w344dp-h882dp-port-420dpi")) { RuntimeEnvironment.setQualifiers(q); Prefs.screenOf(app) }
        assertEquals(default, prefs.fit("cover")); assertEquals(old, prefs.fit("main"))
    }

    // ── 홈과 앱 따로 ──

    @Test fun splitHome() {
        val home = Prefs(app, true)
        prefs.style = RingStyle.DOTS; prefs.setFit("cover", old)
        assertEquals("꺼져 있으면 같은 값", RingStyle.DOTS, home.style); assertEquals(old, home.fit("cover"))
        prefs.splitHome = true
        assertEquals("켠 순간에는 그대로", RingStyle.DOTS, home.style); assertEquals(old, home.fit("cover")); assertEquals(prefs.ringColor, home.ringColor)
        prefs.ringColor = 1; home.left = SideItem.CLOCK; home.setFit("cover", new)
        assertEquals(0xFF4F8CFF.toInt(), home.ringColor); assertEquals(SideItem.EMPTY, prefs.left); assertEquals(old, prefs.fit("cover"))
        home.timerMinutes = 9
        assertEquals("나머지 설정은 하나다", 9, prefs.timerMinutes)
        prefs.splitHome = false
        assertEquals(1, home.ringColor); assertEquals(SideItem.EMPTY, home.left)
        prefs.splitHome = true
        assertEquals("다시 켜면 홈용이 돌아온다", SideItem.CLOCK, home.left)
    }

    @Test fun appColors() {
        assertTrue(prefs.appColors.isEmpty())
        prefs.appColors = mapOf("com.kakao.talk" to 0xFFFFD23F.toInt(), "a.b" to 7)
        assertEquals(mapOf("com.kakao.talk" to 0xFFFFD23F.toInt(), "a.b" to 7), prefs.appColors)
        prefs.sp.edit().putStringSet("app_colors", setOf("깨짐", "a=", "ok=5")).apply()
        assertEquals(mapOf("ok" to 5), prefs.appColors)
    }

    // ── 문자열 ──

    /** 한국어와 영어 파일에 같은 이름이 있고 %d·%s 자리도 같다 */
    @Test fun bothLanguages() {
        fun read(f: File) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).getElementsByTagName("string").let { n ->
            (0 until n.length).associate { n.item(it).attributes.getNamedItem("name").nodeValue to Regex("%[0-9$]*[a-z]").findAll(n.item(it).textContent).map { m -> m.value }.sorted().toList() }
        }
        val files = File("src/main/res/values").listFiles()!!.filter { it.name.startsWith("strings") }
        assertFalse(files.isEmpty())
        for (f in files) assertEquals(f.name, read(f), read(File("src/main/res/values-en", f.name)))
    }
}
