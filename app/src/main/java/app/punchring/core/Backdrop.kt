package app.punchring.core

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Display
import app.punchring.model.Hub
import app.punchring.model.Prefs
import kotlin.math.min

/**
 * 상단바 뒤 배경 색을 재서 그대로 Hub.state.backdrop 에 넣는다. 그 위에서 잘 보이는 링 색은 ui 의 against() 가 고른다.
 * 화면은 상단바 높이만 보고 바로 버린다. 저장하거나 밖으로 내보내지 않는다.
 */
class Backdrop(private val service: AccessibilityService) {
    private val handler = Handler(Looper.getMainLooper())
    private val shoot = Runnable { shoot() }
    private var on = false

    /** 앱이나 화면이 바뀌었다. 바뀌는 움직임이 끝나면 재고, 그 뒤로는 드물게 잰다. */
    fun soon() { stop(); on = true; handler.postDelayed(shoot, SETTLE_MS) }
    fun stop() { on = false; handler.removeCallbacks(shoot) }

    private fun shoot() {
        handler.postDelayed(shoot, EVERY_MS)
        runCatching {
            val bar = service.resources.run { getIdentifier("status_bar_height", "dimen", "android").let { if (it > 0) getDimensionPixelSize(it) else (28 * displayMetrics.density).toInt() } }
            val ring = CutoutLocator.find(service)?.let { hole ->
                val fit = Prefs(service, Hub.state.home).fit(Prefs.screenOf(service))
                val reach = (hole.diameter + fit.grow + fit.thick).toInt()
                (hole.cx + fit.dx).toInt().let { it - reach..it + reach }
            } ?: IntRange.EMPTY
            // 화면 한 장을 옮겨 담는 일이라 메인 스레드에서 하지 않는다. 몇십 초에 한 번이라 스레드는 그때그때 만든다
            service.takeScreenshot(Display.DEFAULT_DISPLAY, { Thread(it, "backdrop").start() }, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(shot: AccessibilityService.ScreenshotResult) = show(runCatching { measure(shot, bar, ring) }.getOrNull())
                override fun onFailure(code: Int) = show(null)
            })
        }.onFailure { show(null) }
    }

    /** 못 쟀으면(null) 고른 색 그대로 */
    private fun show(back: Int?) {
        handler.post { if (on) Hub.update { it.copy(backdrop = back ?: 0) } }
    }

    private fun measure(shot: AccessibilityService.ScreenshotResult, bar: Int, ring: IntRange): Int? = shot.hardwareBuffer.use { buffer ->
        val hard = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace) ?: return null
        val soft = hard.copy(Bitmap.Config.ARGB_8888, false)
        hard.recycle()
        try { middle(strip(soft, bar, ring)) } finally { soft.recycle() }
    }

    companion object {
        private const val SETTLE_MS = 700L
        private const val EVERY_MS = 60_000L
        private const val STEP = 4

        /** 상단바 높이의 점들. 구멍과 링이 있는 세로 줄([ring])은 뺀다. */
        fun strip(bitmap: Bitmap, bar: Int, ring: IntRange): IntArray {
            val xs = (0 until bitmap.width step STEP).filter { it !in ring }
            val row = IntArray(bitmap.width)
            return (0 until min(bar, bitmap.height) step STEP).flatMap { y -> bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1); xs.map { row[it] } }.toIntArray()
        }

        /** 가운데값이라 시계·아이콘 글자에 안 흔들린다. 찍기를 막은 화면(은행 등)은 새까맣게 오므로 못 잰 것으로 친다. */
        fun middle(pixels: IntArray): Int? {
            if (pixels.count { it and 0xFFFFFF == 0 } * 2 >= pixels.size) return null
            fun mid(shift: Int) = pixels.map { it shr shift and 255 }.sorted()[pixels.size / 2]
            return Color.rgb(mid(16), mid(8), mid(0))
        }
    }
}
