package app.punchring.core

import android.graphics.Path
import android.graphics.RectF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CutoutLocatorTest {
    private val w = 1080f
    private val h = 2400f
    private fun rect(l: Int, t: Int, r: Int, b: Int) = RectF(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat())
    private fun circle(vararg c: Triple<Float, Float, Float>) = Path().apply { c.forEach { addCircle(it.first, it.second, it.third, Path.Direction.CW) } }
    private fun check(cx: Float, cy: Float, d: Float, hole: Hole?) {
        assertEquals(cx, hole!!.cx, 1f); assertEquals(cy, hole.cy, 1f); assertEquals(d, hole.diameter, 1.5f)
    }

    @Test fun roundHole() = check(540f, 60f, 60f, CutoutLocator.locate(listOf(rect(500, 0, 580, 90)), circle(Triple(540f, 60f, 30f)), w, h))

    @Test fun stretchedToTopEdge() {
        check(540f, 60f, 80f, CutoutLocator.locate(listOf(rect(500, 0, 580, 100)), null, w, h))
        val bar = Path().apply { addRect(500f, 0f, 580f, 100f, Path.Direction.CW) }
        check(540f, 60f, 80f, CutoutLocator.locate(listOf(rect(500, 0, 580, 100)), bar, w, h))
    }

    @Test fun rotated() {
        check(60f, 540f, 80f, CutoutLocator.locate(listOf(rect(0, 500, 100, 580)), null, h, w))
        check(h - 60f, 540f, 80f, CutoutLocator.locate(listOf(rect(2300, 500, 2400, 580)), null, h, w))
        check(540f, h - 60f, 80f, CutoutLocator.locate(listOf(rect(500, 2300, 580, 2400)), null, w, h))
    }

    @Test fun severalHolesPicksTop() {
        val both = listOf(rect(500, 0, 580, 90), rect(500, 2330, 580, 2400))
        check(540f, 60f, 60f, CutoutLocator.locate(both, circle(Triple(540f, 2360f, 30f), Triple(540f, 60f, 30f)), w, h))
        check(540f, 50f, 80f, CutoutLocator.locate(both, null, w, h))
    }

    @Test fun wrongScalePathIsIgnored() =
        check(540f, 60f, 80f, CutoutLocator.locate(listOf(rect(500, 0, 580, 100)), circle(Triple(900f, 60f, 40f)), w, h))

    @Test fun none() {
        assertNull(CutoutLocator.locate(emptyList(), null, w, h))
        assertNull(CutoutLocator.locate(emptyList(), circle(Triple(540f, 60f, 30f)), w, h))
    }
}
