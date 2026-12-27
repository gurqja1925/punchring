package app.punchring.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.text.LineBreakConfig
import android.util.TypedValue
import android.view.View
import android.widget.TextView

fun Context.dp(v: Float): Int = Math.round(v * resources.displayMetrics.density)
fun Context.dp(v: Int): Int = dp(v.toFloat())
fun View.dp(v: Int): Int = context.dp(v)

val SEMIBOLD: Typeface = Typeface.create(Typeface.DEFAULT, 600, false)

fun Context.text(s: CharSequence, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
    text = s
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    setTextColor(color)
    if (bold) typeface = SEMIBOLD
    lineBreakWordStyle = LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE   // 낱말 중간에서 줄이 안 끊기게
}

/** 분:초. 한 시간이 넘으면 시:분:초 */
fun clock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
