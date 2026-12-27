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
        prefs.ringColor = 1; home.leftItems = listOf(SideItem.CLOCK); home.setFit("cover", new)
        assertEquals(0xFF4F8CFF.toInt(), home.ringColor); assertTrue(prefs.leftItems.isEmpty()); assertEquals(old, prefs.fit("cover"))
        home.timerMinutes = 9
        assertEquals("나머지 설정은 하나다", 9, prefs.timerMinutes)
        prefs.splitHome = false
        assertEquals(1, home.ringColor); assertTrue(home.leftItems.isEmpty())
        prefs.splitHome = true
        assertEquals("다시 켜면 홈용이 돌아온다", listOf(SideItem.CLOCK), home.leftItems)
    }

    // ── 가로와 세로 따로 ──

    @Test fun tallOnlyWhenOpenAndUpright() {
        for ((q, want) in listOf("w728dp-h970dp-port" to true, "w970dp-h728dp-land" to false, "w475dp-h751dp-port" to false, "w751dp-h475dp-land" to false)) {
            RuntimeEnvironment.setQualifiers("ko-rKR-$q-420dpi"); assertEquals(q, want, Prefs.tallNow(app))
        }
    }

    /** 홈·앱 × 가로·세로. 어느 쪽을 먼저 켜도 켠 순간에는 그대로이고, 그 뒤로 넷이 서로 안 흔들린다 */
    @Test fun fourPlaces() {
        val all = listOf(false to false, true to false, false to true, true to true).map { (home, tall) -> Prefs(app, home, tall) }
        val (app0, home, tall, both) = all
        fun colors() = all.map { it.ringColor }
        for (homeFirst in listOf(true, false)) {
            prefs.sp.edit().clear().apply()
            app0.ringColor = 1; app0.mount = Mount.BAR_END; app0.belowItems = listOf(SideItem.CLOCK); app0.setFit("main", old)
            assertEquals("둘 다 꺼짐", listOf(1, 1, 1, 1), colors())
            if (homeFirst) { prefs.splitHome = true; home.ringColor = 2; assertEquals(listOf(1, 2, 1, 2), colors()); prefs.splitTall = true; assertEquals(listOf(1, 2, 1, 2), colors()) }
            else { prefs.splitTall = true; tall.ringColor = 2; assertEquals(listOf(1, 1, 2, 2), colors()); prefs.splitHome = true; assertEquals(listOf(1, 1, 2, 2), colors()) }
            for (p in all) { assertEquals(Mount.BAR_END, p.mount); assertEquals(listOf(SideItem.CLOCK), p.belowItems); assertEquals(old, p.fit("main")) }
            all.forEachIndexed { i, p -> p.ringColor = 10 + i; p.leftItems = listOf(SideItem.entries[i]); p.setFit("main", Fit(i, i, i, i + 1)) }
            assertEquals(listOf(10, 11, 12, 13), colors())
            all.forEachIndexed { i, p -> assertEquals(listOf(SideItem.entries[i]), p.leftItems); assertEquals(Fit(i, i, i, i + 1), p.fit("main")) }
            prefs.splitHome = false; assertEquals(listOf(10, 10, 12, 12), colors())
            prefs.splitTall = false; assertEquals(listOf(10, 10, 10, 10), colors())
            prefs.splitHome = true; prefs.splitTall = true; assertEquals("다시 켜면 따로 쓰던 것이 돌아온다", listOf(10, 11, 12, 13), colors())
        }
        assertEquals("나머지 설정은 하나다", 9, both.run { timerMinutes = 9; prefs.timerMinutes })
    }

    /** 이어받은 자리를 처음 값으로 돌리고 나서 나누면 홈도 처음 값이다 */
    @Test fun splitCopiesDefaultsToo() {
        prefs.setFit("main", old); fold8(false); Prefs.screenOf(app)
        prefs.resetFit("cover"); prefs.splitHome = true; prefs.splitTall = true
        for (h in listOf(false, true)) for (t in listOf(false, true)) assertEquals("$h $t", default, Prefs(app, h, t).fit("cover"))
    }

    // ── 옆·아래 글자, 놓는 곳 ──

    @Test fun sideItems() {
        assertEquals(listOf(emptyList(), listOf(SideItem.BATTERY), emptyList()), prefs.run { listOf(leftItems, rightItems, belowItems) })
        prefs.sp.edit().putString("left", "CLOCK").putString("right", "EMPTY").apply()
        assertEquals("0.2 의 값 하나", listOf(SideItem.CLOCK), prefs.leftItems); assertTrue("0.2 에서 비운 자리", prefs.rightItems.isEmpty())
        val some = listOf(SideItem.DATE, SideItem.CLOCK, SideItem.VPN, SideItem.HEAT)
        prefs.belowItems = some; assertEquals("고른 차례대로", some, prefs.belowItems); assertEquals(listOf(SideItem.CLOCK), prefs.leftItems)
        prefs.rightItems = listOf(SideItem.EMPTY, SideItem.DATE, SideItem.DATE) + some + SideItem.MEMORY; assertEquals("겹치지 않게 넷까지", some, prefs.rightItems)
        prefs.rightItems = listOf(); assertTrue("비우면 처음 값으로 안 돌아온다", prefs.rightItems.isEmpty())
        prefs.sp.edit().putString("left", "NET_SPEED,CLOCK,,EMPTY,CLOCK,DATE").putString("right", "NET_SPEED").apply()
        assertEquals("모르는 이름은 버린다", listOf(SideItem.CLOCK, SideItem.DATE), prefs.leftItems); assertEquals("아는 이름이 없으면 처음 값", listOf(SideItem.BATTERY), prefs.rightItems)
        prefs.wear(PRESETS[1]); assertEquals(listOf(SideItem.CLOCK), prefs.leftItems); assertTrue(prefs.belowItems.isEmpty())
    }

    @Test fun mountHasItsOwnFit() {
        prefs.setFit("main", old)
        prefs.mount = Mount.BAR_START; val fresh = prefs.fit("main")
        prefs.setFit("main", new)
        assertEquals(new, prefs.fit("main", Mount.BAR_END)); assertEquals(old, prefs.fit("main", Mount.CAMERA)); assertEquals("화면마다 따로", fresh, prefs.fit("cover"))
        prefs.mount = Mount.CAMERA; assertEquals(old, prefs.fit("main"))
        prefs.resetFit("main", Mount.BAR_START); assertEquals(fresh, prefs.fit("main", Mount.BAR_START)); assertEquals(old, prefs.fit("main"))
        // 상단바에 놓아 둔 채 옛 자리를 이어받아도 구멍 둘레용끼리 물려준다
        prefs.mount = Mount.BAR_END; fold8(false); Prefs.screenOf(app)
        assertEquals(old, prefs.fit("cover", Mount.CAMERA)); assertEquals(fresh, prefs.fit("cover"))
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
