package app.punchring.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.widget.FrameLayout
import app.punchring.R
import app.punchring.model.Fit
import app.punchring.model.Prefs
import app.punchring.model.RingState

/** 설정 화면의 링 미리보기. 진짜 링과 같은 뷰를 키워서 보여 준다. */
class StageView(context: Context) : FrameLayout(context) {
    private val ring = RingView(context)
    private val side = SideView(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var hole = 0f
    private var body = 0f

    init {
        background = GradientDrawable().apply {
            setColor(context.getColor(R.color.stage)); cornerRadius = dp(22).toFloat(); setStroke(dp(1), context.getColor(R.color.stage_line))
        }
        clipToOutline = true
        addView(side); addView(ring)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        ring.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        side.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun show(s: RingState, p: Prefs, fit: Fit, hole: Float) {
        this.hole = hole
        ring.lively = !s.powerSave
        val look = ringLook(s, p, (hole + fit.grow).coerceAtLeast(8f), fit.thick.toFloat())
        ring.look = look
        body = look.beside
        side.texts(sideLabel(context, p.left, s, p), sideLabel(context, p.right, s, p), p.textColor, p.textSize, p.textWeight)
        contentDescription = context.getString(R.string.ring_say_preview, context.getString(p.style.label), s.battery)
        place()
        invalidate()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); place() }

    private fun place() {
        if (width == 0) return
        val x = width / 2f
        val y = height / 2f
        ring.center(x, y)
        side.place(x, y, body)
        // 링이 크거나 옆 글자가 길면 덜 키워서 칸을 넘지 않게
        val zoom = minOf(2f, height * 0.44f / (ring.look?.outer ?: 1f), (x - dp(8)) / side.reach())
        for (v in listOf(ring, side)) { v.pivotX = x; v.pivotY = y; v.scaleX = zoom; v.scaleY = zoom }
    }

    override fun dispatchDraw(c: Canvas) {
        // 카메라 렌즈
        val r = hole / 2 * ring.scaleX
        paint.color = 0xFF000000.toInt()
        c.drawCircle(width / 2f, height / 2f, r, paint)
        paint.color = 0xFF2C3440.toInt()
        c.drawCircle(width / 2f - r * 0.3f, height / 2f - r * 0.3f, r * 0.17f, paint)
        super.dispatchDraw(c)
    }
}
