package app.punchring.ui

import android.content.Context
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import android.view.RoundedCorner
import android.view.Surface
import app.punchring.core.CutoutLocator
import app.punchring.model.Fit
import app.punchring.model.Mount
import app.punchring.model.Prefs
import app.punchring.model.RingStyle
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** 링이 앉은 자리(화면 좌표)와 크기. 모두 px. [reach] 는 상단바에 놓았을 때만 있다 */
internal class RingSeat(val cx: Float, val cy: Float, val hole: Float, val thick: Float, val reach: Reach? = null)

/** [Fit] 의 값마다 링이 따라 움직이는 범위. 벗어난 값은 끝의 값과 같다 */
internal class Reach(val dx: IntRange, val dy: IntRange, val grow: IntRange, val thick: IntRange)

/**
 * 상단바 끝에 놓는 작은 링. 무엇을 저장해 두었든 링은 상단바보다 커지지 않고, 제 쪽 끝을 벗어나거나 화면 가운데(카메라)로 넘어가지 않는다.
 * [corner] 는 그쪽 화면 모서리의 둥근 반지름, [bar] 는 상단바 높이, [d] 는 화면 배율.
 */
internal fun barSeat(atEnd: Boolean, fit: Fit, style: RingStyle, bars: Boolean, width: Float, bar: Float, corner: Float, d: Float): RingSeat {
    val full = min(bar * 0.9f, 26 * d) / 2                  // 처음 크기의 바깥 반지름
    val thickest = full * 0.3f
    val thick = fit.thick.toFloat().coerceIn(1f, thickest)
    fun look(hole: Float) = RingLook(style, 0, hole, thick, 0f, bars, 0, mini = true)
    val margin = look(bar).margin                           // 구멍이 가장 클 때의 것이라 모자라지 않는다
    val most = max(1f, bar - 2 * (thick + margin))
    val least = min(8 * d, most)
    val usual = 2 * (full - thick - margin)
    val hole = (usual + fit.grow).coerceIn(least, most)
    val r = look(hole).outer
    val cy = (bar / 2 + fit.dy).coerceIn(r, bar + r)        // 내려도 상단바 바로 아래까지
    val edge = max(r, inset(corner - r, corner - cy) + r)   // 둥근 모서리에 링이 깎이지 않는 곳
    val start = max(edge + 4 * d, r + 10 * d)
    val far = max(edge, width * 0.4f)
    val x = (start + if (atEnd) -fit.dx else fit.dx).coerceIn(edge, far)
    fun range(from: Float, to: Float) = from.toInt()..to.toInt()
    return RingSeat(if (atEnd) width - x else x, cy, hole, thick, Reach(
        if (atEnd) range(start - far, start - edge) else range(edge - start, far - start),
        range(r - bar / 2, bar / 2 + r), range(least - usual, most - usual), range(2f, thickest),
    ))
}

/** [panel] 의 상단바 끝에 [p] 대로 놓은 링 */
internal fun barSeat(panel: Panel, p: Prefs, fit: Fit): RingSeat {
    val end = p.mount == Mount.BAR_END
    return barSeat(end, fit, p.style, p.showSignal, panel.width, panel.bar, panel.corner(if (end) RoundedCorner.POSITION_TOP_RIGHT else RoundedCorner.POSITION_TOP_LEFT), panel.d)
}

/**
 * 지금 화면의 크기·카메라 구멍·둥근 모서리·상단바. [turned] 면 같은 화면을 옆으로 돌려 들었을 때의 것으로 바꿔 셈한다. 모두 px.
 * 돌린 쪽은 0도와 90도 가운데 지금과 다른 방향으로 본다. 그 반대로 들면 카메라는 맞은편 끝에 온다.
 */
internal class Panel(private val c: Context, turned: Boolean = false) {
    private val display = c.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    // 구멍 자리(CutoutLocator)와 같은 잣대: 지금 방향의 화면 전체
    private val now = DisplayMetrics().also { @Suppress("DEPRECATION") display.getRealMetrics(it) }
    /** 폰을 왼쪽으로 90도씩 몇 번 돌리나 */
    private val turns = if (!turned) 0 else if (display.rotation == Surface.ROTATION_0 || display.rotation == Surface.ROTATION_270) 1 else 3
    val width = (if (turned) now.heightPixels else now.widthPixels).toFloat()
    val height = (if (turned) now.widthPixels else now.heightPixels).toFloat()
    val d = c.resources.displayMetrics.density

    val hole by lazy {
        CutoutLocator.find(c)?.let { when (turns) { 0 -> it; 1 -> it.copy(cx = it.cy, cy = now.widthPixels - it.cx); else -> it.copy(cx = now.heightPixels - it.cy, cy = it.cx) } }
    }

    /** 상단바 높이. 카메라가 상단바보다 깊은 화면에서는 시스템이 그만큼 늘려 쓴다 */
    val bar: Float get() {
        val usual = c.resources.getIdentifier("status_bar_height", "dimen", "android").let { if (it > 0) c.resources.getDimension(it) else 28 * d }
        return max(usual, display.cutout?.run { when (turns) { 0 -> safeInsetTop; 1 -> safeInsetRight; else -> safeInsetLeft } }?.toFloat() ?: 0f)
    }

    /** 화면 모서리([RoundedCorner] 의 POSITION, 시계 방향 0~3)가 둥글게 깎인 반지름. 네모난 화면이면 0 */
    fun corner(at: Int) = display.getRoundedCorner((at + turns) % 4)?.radius?.toFloat() ?: 0f
}

/** 지금 화면의 상단바 높이(px) */
internal fun barHeight(c: Context) = Panel(c).bar

/**
 * [panel] 에 [p] 대로 놓은 링과, 그 둘레에서 글이 들 수 있는 자리. 화면 좌표(px).
 * 진짜 링(RingOverlay)과 설정의 미리보기(StageView)가 같은 셈을 쓴다.
 */
internal class RingSpace(val panel: Panel, p: Prefs, fit: Fit) {
    private val mount = p.mount
    private val d = panel.d
    /** 구멍을 못 찾으면 상단바 가운데. 저장된 값이 어떻든 링 가운데는 화면 안이다 */
    val seat = if (mount == Mount.CAMERA) {
        val hole = ((panel.hole?.diameter ?: (20 * d)) + fit.grow).coerceAtLeast(8f)
        val thick = fit.thick.toFloat().coerceAtLeast(1f)
        RingSeat(((panel.hole?.cx ?: (panel.width / 2)) + fit.dx).coerceIn(0f, panel.width), ((panel.hole?.cy ?: max(panel.bar / 2, hole / 2 + thick + 2 * d)) + fit.dy).coerceIn(0f, panel.height), hole, thick)
    } else barSeat(panel, p, fit)
    val cx = seat.cx
    val cy = seat.cy
    /** 링이 화면 맨 아래에 있으면(펼친 화면을 거꾸로 들었을 때) 아래 자리·아이콘·카드가 모두 위로 간다 */
    val up = mount == Mount.CAMERA && cy > panel.height * 0.75f
    /** 상단바에 놓았을 때 비켜 갈 카메라 */
    val lens = panel.hole?.takeIf { mount != Mount.CAMERA }?.run { RectF(cx - diameter / 2, cy - diameter / 2, cx + diameter / 2, cy + diameter / 2) }

    /** 양옆 글이 들어도 되는 곳: 둥근 모서리와 카메라 앞까지 */
    val sides: Span
    init {
        val k = SideView.clampSize(p.textSize) / 13f
        val left = panel.corner(if (up) RoundedCorner.POSITION_BOTTOM_LEFT else RoundedCorner.POSITION_TOP_LEFT)
        val right = panel.corner(if (up) RoundedCorner.POSITION_BOTTOM_RIGHT else RoundedCorner.POSITION_TOP_RIGHT)
        val away = 6 * d - if (up) panel.height - cy else cy        // 글이 놓인 줄이 모서리에 얼마나 붙었나
        var from = inset(left, left + away) + 8 * d                 // 바탕 여백 6 + 끝에서 2
        var to = panel.width - inset(right, right + away) - 8 * d
        if (lens != null && lens.top < cy + 10 * d * k && lens.bottom > cy - 10 * d * k) { if (lens.centerX() > cx) to = min(to, lens.left - 10 * d) else from = max(from, lens.right + 10 * d) }
        sides = Span(from, to)
    }
    /** 링 가운데에서 화면 위아래 끝까지. 2 는 자국 막기로 옮겨 가는 만큼 */
    val tight = min(cy, panel.height - cy) - 2
    /** 링 가운데에서 아래 글이 시작하는 데까지. 카메라가 상단바보다 아래로 나와 있으면 그 밑에서 시작한다 */
    fun under(look: RingLook) = max(look.outer, (lens?.bottom ?: 0f) - cy - 2 * d)
    /** 아래 글이 들어도 되는 곳. 화면의 [from] 과 [to] 사이이고, 상단바 끝에서는 글의 끝을 링의 끝에 맞춘다 */
    fun room(look: RingLook, from: Float, to: Float) = Span(if (mount == Mount.BAR_START) cx - look.outer + 6 * d else from + 8 * d, if (mount == Mount.BAR_END) cx + look.outer - 6 * d else to - 8 * d)
}

/** 반지름 [r] 인 둥근 모서리가, 모서리 중심에서 [away] 만큼 바깥 줄에서 화면 끝을 깎아 들어오는 폭 */
internal fun inset(r: Float, away: Float) = if (r <= 0 || away <= 0) 0f else r - sqrt(max(0f, r * r - away * away))

/** 왼쪽 끝과 오른쪽 끝 */
internal class Span(val from: Float, val to: Float) {
    fun move(by: Float) = Span(from + by, to + by)
}
