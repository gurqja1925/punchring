package app.punchring.core

import android.content.Context
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import kotlin.math.min

/** 화면 좌표(px)로 본 카메라 구멍 */
data class Hole(val cx: Float, val cy: Float, val diameter: Float)

object CutoutLocator {
    /** 지금 화면의 카메라 구멍. 못 찾으면 null */
    fun find(context: Context): Hole? {
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return null
        val cutout = display.cutout ?: return null
        val size = DisplayMetrics().also { @Suppress("DEPRECATION") display.getRealMetrics(it) }
        return locate(cutout.boundingRects.map { RectF(it) }, cutout.cutoutPath, size.widthPixels.toFloat(), size.heightPixels.toFloat())
    }

    /** 사각형은 화면 변마다 하나로 뭉쳐 오므로, 구멍이 여럿이면 모양(path)에서 하나씩 떼어 본다. */
    fun locate(rects: List<RectF>, path: Path?, width: Float, height: Float): Hole? {
        // 해상도를 낮춘 폰에서 모양만 옛 크기로 올 때가 있어, 사각형과 겹치는 모양만 믿는다
        val shapes = path?.let(::contours).orEmpty().filter { s -> rects.any { RectF.intersects(it, s) } }
        return shapes.ifEmpty { rects }.filter { min(it.width(), it.height()) >= MIN_PX }
            .map { hole(it, width, height) }.minByOrNull { it.cy }
    }

    /** 화면 가장자리까지 늘어진 모양이면 안쪽 끝의 원이 렌즈다. */
    private fun hole(r: RectF, width: Float, height: Float): Hole {
        val d = min(r.width(), r.height())
        val cx = when {
            r.width() <= d -> r.centerX()
            r.left <= 0 && r.right < width -> r.right - d / 2
            r.right >= width && r.left > 0 -> r.left + d / 2
            else -> r.centerX()
        }
        val cy = when {
            r.height() <= d -> r.centerY()
            r.top <= 0 && r.bottom < height -> r.bottom - d / 2
            r.bottom >= height && r.top > 0 -> r.top + d / 2
            else -> r.centerY()
        }
        return Hole(cx, cy, d)
    }

    private fun contours(path: Path): List<RectF> {
        val out = ArrayList<RectF>()
        val measure = PathMeasure(path, false)
        do {
            val part = Path()
            if (measure.length > 0 && measure.getSegment(0f, measure.length, part, true))
                out += RectF().also { @Suppress("DEPRECATION") part.computeBounds(it, true) }
        } while (measure.nextContour())
        return out
    }

    private const val MIN_PX = 8f
}
