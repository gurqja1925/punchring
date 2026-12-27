package app.punchring.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.widget.FrameLayout
import app.punchring.R
import app.punchring.model.Mount
import app.punchring.model.Prefs
import app.punchring.model.RingState

/** 설정 화면의 링 미리보기. 진짜 링과 같은 뷰를 키워서 보여 준다. */
class StageView(context: Context) : FrameLayout(context) {
    private val ring = RingView(context)
    private val side = SideView(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var at: RingSpace? = null       // 폰에서 링이 놓이는 자리
    private var lens = 0f                   // 카메라 지름. 상단바에 놓았으면 0
    private var mount = Mount.CAMERA

    init {
        background = GradientDrawable().apply {
            setColor(context.getColor(R.color.stage)); cornerRadius = dp(22).toFloat(); setStroke(dp(1), context.getColor(R.color.stage_line))
        }
        clipToOutline = true
        clipChildren = false                // 글이 많아 줄여 보일 때 뷰 밖으로 나간 데도 그린다
        addView(side); addView(ring)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        ring.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        side.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** [p] 대로 놓은 링. 폰에서 자리가 없어 안 나올 글은 여기서도 뺀다. [turned] 면 폰을 돌려 들었을 때의 모습이다 */
    fun show(s: RingState, p: Prefs, turned: Boolean = false) {
        val panel = Panel(context, turned)
        val space = RingSpace(panel, p, p.fit(Prefs.screenOf(context)))
        at = space
        mount = p.mount
        lens = if (mount == Mount.CAMERA) panel.hole?.diameter ?: dp(20).toFloat() else 0f
        ring.lively = !s.powerSave
        ring.look = ringLook(s, p, space.seat.hole, space.seat.thick)
        ring.inside(insideLabel(context, s, p), p.textColor)
        side.show(s, p, panel.bar)
        contentDescription = context.getString(R.string.ring_say_preview, context.getString(p.style.label), s.battery)
        place()
        invalidate()
    }

    /** 링이 화면 끝에 가까워 왼쪽([left])이나 오른쪽에 글이 하나도 못 들어가나 */
    fun crowded(left: Boolean) = mount == Mount.CAMERA && side.crowded(left)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); place() }

    private fun place() {
        val look = ring.look ?: return
        val at = at ?: return
        val under = at.under(look)
        fun put(x: Float, y: Float) { val by = x - at.cx; side.place(x, y, look.beside, at.sides.move(by), at.room(look, 0f, at.panel.width).move(by), under, at.up, at.tight) }
        put(0f, 0f)
        if (width == 0) return
        val l = maxOf(look.outer, -side.spread().from)
        val r = maxOf(look.outer, side.spread().to)
        val low = maxOf(look.outer, side.depth())
        // 링이 크거나 글이 길면 덜 키워서 칸을 넘지 않게
        val edge = dp(14)
        val zoom = minOf(2f, height * 0.88f / (look.outer + low), if (mount == Mount.CAMERA) (width / 2f - dp(8)) / (maxOf(l, r) + dp(2)) else (width - edge * 2) / (l + r))
        val x = when (mount) { Mount.CAMERA -> width / 2f; Mount.BAR_START -> edge + l * zoom; Mount.BAR_END -> width - edge - r * zoom }
        val y = height / 2f - (low - look.outer) / 2 * zoom * if (at.up) -1 else 1
        ring.center(x, y)
        put(x, y)
        for (v in listOf(ring, side)) { v.pivotX = x; v.pivotY = y; v.scaleX = zoom; v.scaleY = zoom }
    }

    override fun dispatchDraw(c: Canvas) {
        // 카메라 렌즈
        val r = lens / 2 * ring.scaleX
        if (r > 0) {
            paint.color = 0xFF000000.toInt()
            c.drawCircle(ring.pivotX, ring.pivotY, r, paint)
            paint.color = 0xFF2C3440.toInt()
            c.drawCircle(ring.pivotX - r * 0.3f, ring.pivotY - r * 0.3f, r * 0.17f, paint)
        }
        super.dispatchDraw(c)
    }
}
