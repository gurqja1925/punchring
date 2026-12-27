package app.punchring.core

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent

/** 목록이 움직였다는 알림에 실려 온 숫자(px). 앱이 안 알려 준 칸은 안드로이드의 처음 값 그대로다: index·dx·dy 는 -1, y·maxY 는 0 */
data class Spot(val index: Int, val y: Int, val maxY: Int, val dx: Int, val dy: Int)

/**
 * 보던 목록을 처음까지 감아올린다: 손가락으로 아래로 쓸어내리는 손짓을 대신 보낸다. 메인 스레드에서만.
 * 도는 동안에만 목록이 움직였다는 알림(TYPE_VIEW_SCROLLED)을 받아 자리 숫자로 멈출 때를 안다. 글자는 읽지 않는다.
 *
 * 당겨서 새로 고침은 손가락이 맨 앞을 지나 길게(대개 100dp 넘게) 끌어야 걸리고, 손을 뗀 뒤 미끄러져 닿는 것으로는 안 걸린다.
 * 그래서 먼저 살짝 끌어 움직이는지 보고, 맨 앞이 멀리 있을 때만 길게 쓴다.
 */
class ToStart(private val service: AccessibilityService) {
    /** 손짓 하나. NUDGE 는 움직이는지 떠보기, FLICK 은 짧고 빠르게 튕기기, SWEEP 은 화면 높이의 [SWEEP_PART] 만큼 길게 */
    enum class Move(val dp: Int, val ms: Long) { NUDGE(24, 120), FLICK(56, 24), SWEEP(0, 60) }

    private val handler = Handler(Looper.getMainLooper())
    private var doing: Move? = null
    private var hand: Any? = null                // 방금 보낸 손짓. 앞서 보낸 것의 늦은 답을 거른다
    private var at: Spot? = null                 // 방금 보낸 손짓으로 움직인 자리. 안 움직였으면 null
    private var moves = 0
    private var cutAt = -CUT_MS
    private val limit = Runnable { stop() }
    private val look = Runnable {
        val next = doing?.takeIf { moves < MOVES }?.let { next(it, at, FAR * reach(Move.SWEEP)) }
        if (next == null) stop() else go(next)
    }

    init { listen(false) }                       // 지난번에 되돌리지 못하고 죽었을 수 있다

    /** 시작한다. 도는 중이면 멈춘다 */
    fun toggle() {
        if (doing != null) return stop()
        // 화면에 손이 닿으면 시스템이 보내던 손짓을 끊는다. 그 손이 링을 눌러 멈추려던 것이면 다시 시작하지 않는다
        if (SystemClock.uptimeMillis() - cutAt < CUT_MS) return
        doing = Move.NUDGE
        listen(true)
        moves = 0
        // 알림창이 열려 있는지는 알 길이 없다(창 이벤트는 빠지거나 순서가 바뀐다). 늘 닫고, 다 닫힐 만큼 기다렸다가 시작한다
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        handler.postDelayed({ go(Move.NUDGE) }, SHADE_MS)
        handler.postDelayed(limit, LIMIT_MS)
    }

    fun stop() {
        if (doing == null) return
        doing = null; hand = null
        handler.removeCallbacksAndMessages(null)
        listen(false)
    }

    /** 앞에 있는 앱의 목록이 움직였다 */
    fun onScroll(spot: Spot) {
        if (doing == null || spot.dy == 0 && spot.dx != 0) return     // 옆으로 넘어가는 것은 상관없다
        at = spot
        // 미끄러지는 중이면 잦아들 때까지 기다린다
        if (handler.hasCallbacks(look) && next(Move.FLICK, spot, FAR * reach(Move.SWEEP)) != Move.SWEEP) { handler.removeCallbacks(look); handler.postDelayed(look, WAIT_MS) }
    }

    private fun screen() = service.resources.displayMetrics
    private fun reach(move: Move) = if (move == Move.SWEEP) screen().heightPixels * SWEEP_PART else move.dp * screen().density

    private fun go(move: Move) {
        doing = move; at = null; moves++
        // 가운데보다 조금 왼쪽: 나눠 놓은 두 앱의 경계를 피하고, 목록과 내용이 나란한 화면에서는 목록에 닿는다
        val x = screen().widthPixels * 0.35f
        val y = screen().heightPixels * 0.35f
        val line = Path().apply { moveTo(x, y); lineTo(x, y + reach(move)) }
        val result = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(done: GestureDescription?) { if (hand === this) handler.postDelayed(look, WAIT_MS) }
            override fun onCancelled(done: GestureDescription?) { if (hand === this) { cutAt = SystemClock.uptimeMillis(); stop() } }
        }
        hand = result
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(line, 0, move.ms)).build()
        if (!runCatching { service.dispatchGesture(gesture, result, handler) }.getOrDefault(false)) stop()
    }

    private fun listen(scrolls: Boolean) {
        runCatching {
            val info = service.serviceInfo
            val types = if (scrolls) AccessibilityEvent.TYPE_VIEW_SCROLLED else 0
            if (info.eventTypes != types) service.serviceInfo = info.apply { eventTypes = types }
        }
    }

    companion object {
        private const val SWEEP_PART = 0.35f
        private const val FAR = 10               // 남은 거리가 SWEEP 한 번의 몇 배를 넘어야 길게 쓰나. 칸 수로 어림한 거리를 주는 앱이 있어 넉넉히
        private const val FAR_ITEMS = 20
        private const val MOVES = 30
        private const val LIMIT_MS = 15_000L
        private const val SHADE_MS = 500L        // 알림창이 닫히는 움직임은 0.4초쯤이다. 덜 닫혔을 때 쓸어내리면 도로 열린다
        private const val WAIT_MS = 300L         // 움직였다는 알림은 0.1초쯤 모았다가 온다
        private const val CUT_MS = 700L

        /** [last] 를 하고 나서 [at] 에 있을 때 다음 손짓. 그만둘 때면 null. [far] 는 맨 앞이 멀다고 볼 거리(px) */
        fun next(last: Move, at: Spot?, far: Float): Move? = when {
            at == null -> null                                      // 안 움직였다: 벌써 맨 앞이거나 목록이 아니다
            at.dy > 1 -> null                                       // 거꾸로 간다: 사람이 넘기는 중이다
            at.index < 0 && at.maxY > 0 && at.y <= 0 -> null        // 맨 앞
            at.index > FAR_ITEMS || at.index < 0 && at.y > far -> Move.SWEEP
            at.index == 0 && last != Move.NUDGE -> Move.NUDGE       // 첫 칸이 길면 덜 왔을 수 있어 떠본다
            else -> Move.FLICK
        }
    }
}
