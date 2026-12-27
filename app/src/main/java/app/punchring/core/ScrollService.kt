package app.punchring.core

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * 감아올리기만 하는 접근성 서비스. 손짓을 보낼 수 있는 서비스가 붙어 있으면 폰의 모든 터치가 입력 필터를 거치므로
 * [RingService] 와 나눠, 짧게 누르기로 "맨 위로"를 고른 사람만 켠다. 평소에는 아무 이벤트도 받지 않는다.
 * 언제 시작하고 멈출지는 앞에 뜬 앱을 아는 [RingService] 가 정한다. 둘 중 하나가 없어도 다른 하나는 그대로 돈다.
 */
class ScrollService : AccessibilityService() {
    private var toStart: ToStart? = null
    private var app = ""                         // 감아올리는 앱

    override fun onServiceConnected() {
        super.onServiceConnected()
        toStart?.stop()
        toStart = ToStart(this)
        now = this
    }

    override fun onUnbind(intent: Intent?): Boolean { release(); return super.onUnbind(intent) }
    override fun onDestroy() { release(); super.onDestroy() }
    override fun onInterrupt() { toStart?.stop() }

    private fun release() {
        toStart?.stop()
        toStart = null
        if (now === this) now = null
    }

    /** 감아올리는 동안에만 온다. 자리 숫자만 본다. 여기서 난 예외로 앱이 죽으면 링까지 사라진다. */
    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        runCatching {
            if (e.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED && e.packageName?.toString() == app)
                toStart?.onScroll(Spot(e.fromIndex, e.scrollY, e.maxScrollY, e.scrollDeltaX, e.scrollDeltaY))
        }
    }

    companion object {
        private var now: ScrollService? = null
        /** 붙어 있나 */
        val on get() = now != null

        /** [app] 의 목록을 감아올린다. 도는 중이면 멈춘다. 꺼져 있으면 아무 일도 안 한다 */
        fun toggle(app: String) { now?.let { it.app = app; it.toStart?.toggle() } }
        fun stop() { now?.toStart?.stop() }
    }
}
