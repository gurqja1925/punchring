package app.punchring.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import app.punchring.model.Fit
import app.punchring.model.Hub
import app.punchring.model.Mount
import app.punchring.model.Prefs
import app.punchring.model.RingState
import app.punchring.ui.contrast
import app.punchring.ui.ringColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
class BackdropTest {
    /** 상단바 자리만 보고, 글자와 링은 안 섞인다 */
    @Test fun measuresOnlyTheBarWithoutRing() {
        val b = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)
        Canvas(b).apply {
            drawColor(Color.RED)                                                        // 앱 내용
            drawRect(0f, 0f, 400f, 80f, Paint().apply { color = 0xFF203040.toInt() })
            drawRect(120f, 0f, 280f, 80f, Paint().apply { color = Color.GREEN })         // 링
            drawText("12:34 LTE", 10f, 50f, Paint().apply { color = Color.WHITE; textSize = 30f })
        }
        assertEquals(0xFF203040.toInt(), Backdrop.middle(Backdrop.strip(b, 80, 120..280)))
        assertTrue(Backdrop.strip(b, 5_000, IntRange.EMPTY).size == 100 * 200)
    }

    /** 어디에 놓아도 링 자신은 안 잰다 */
    @Test fun skipsTheRingWhereverItIs() {
        fun columns(mount: Mount, dx: Int = 0, hole: Hole? = null) = Backdrop.columns(mount, Fit(dx, 0, 6, 9), hole, 1000, 80)
        val hole = Hole(300f, 40f, 60f)
        assertEquals(245..395, columns(Mount.CAMERA, dx = 20, hole = hole))
        assertTrue("구멍을 못 찾으면 가운데", 500 in columns(Mount.CAMERA))
        assertEquals(0..160, columns(Mount.BAR_START, hole = hole)); assertEquals(0..190, columns(Mount.BAR_START, dx = 30)); assertEquals(0..160, columns(Mount.BAR_START, dx = -30))
        assertEquals(840..1000, columns(Mount.BAR_END, hole = hole)); assertEquals(810..1000, columns(Mount.BAR_END, dx = -30))
    }

    @Test fun blockedScreenIsUnknown() {
        assertNull(Backdrop.middle(IntArray(0)))
        assertNull("찍기를 막은 화면 위에 상단바 글자만", Backdrop.middle(IntArray(100) { if (it < 40) Color.WHITE else Color.BLACK }))
        assertEquals(Color.WHITE, Backdrop.middle(IntArray(100) { if (it < 40) Color.BLACK else Color.WHITE }))
    }

    /** core 가 넣는 값부터 링이 고르는 색까지. 둘 다 배경을 피해 색을 바꾸면 도로 배경에 묻힌다 */
    @Test fun ringStandsOutOnWhatWasMeasured() {
        val service = Robolectric.buildService(RingService::class.java).create().get()
        val backdrop = Backdrop(service).apply { soon() }
        val grays = (0x10..0xF0).map { Color.rgb(it, it, it) }
        for (bg in listOf(Color.WHITE, 0xFFBACEE0.toInt(), 0xFFFEE500.toInt(), 0xFF121212.toInt()) + grays) {
            val screen = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(bg) }
            val seen = Backdrop.middle(Backdrop.strip(screen, 80, 120..280))
            ReflectionHelpers.callInstanceMethod<Unit>(backdrop, "show", ReflectionHelpers.ClassParameter(Integer::class.java, seen))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("잰 색 그대로", bg, Hub.state.backdrop)
            val ring = ringColor(RingState(battery = 60, backdrop = Hub.state.backdrop), Prefs(service))
            assertTrue("%x 위의 %x".format(bg, ring), contrast(ring, bg) >= 3f)
        }
        backdrop.stop(); Hub.update { it.copy(backdrop = 0) }
    }
}
