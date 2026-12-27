package app.punchring.ui

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.Choreographer
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import app.punchring.R
import app.punchring.core.CutoutLocator
import app.punchring.core.Quick
import app.punchring.model.Blip
import app.punchring.model.Hub
import app.punchring.model.Live
import app.punchring.model.LongPress
import app.punchring.model.Prefs
import app.punchring.model.RingState
import app.punchring.model.SideItem
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * 링과 바 창을 띄우고 치운다. RingService 가 만들고 부른다.
 * 창은 셋: 양옆 글·아이콘(못 누름) < 바 < 링. 먼저 붙인 것이 아래에 깔린다.
 */
class RingOverlay(private val service: AccessibilityService) {
    private class Pane(val view: View, val params: LayoutParams)

    private var panes: List<Pane> = emptyList()
    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs
    private lateinit var ring: RingView
    private lateinit var side: SideView
    private lateinit var bar: BarView
    private var hidden = false
    private var awake = true
    private var hole = 0f
    private var thick = 0f
    private var scale: Any? = null      // 창을 만들 때의 화면 배율·글자 크기·언어
    private var home = false            // 지금 그린 것이 홈 화면용인지
    private var swapping = false        // 홈↔앱으로 모습을 갈아입는 중. 끝날 때까지 링의 투명도는 sync 가 안 건드린다
    private val pull = PullDown { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) }

    /** 창을 붙이고 Hub·설정을 듣기 시작한다 */
    fun show() {
        if (panes.isNotEmpty()) return
        // 접근성 창은 서비스에서 직접 얻은 WindowManager 로만 붙는다
        wm = service.getSystemService(WindowManager::class.java)
        home = Hub.state.home
        prefs = Prefs(service, home)
        awake = service.getSystemService(PowerManager::class.java).isInteractive
        scale = scaleNow()
        val themed = ContextThemeWrapper(service, R.style.App)
        ring = RingView(themed).apply {
            setOnClickListener {
                if (Hub.state.timer?.ringing == true) Hub.actions?.silenceTimer()
                else if (SystemClock.uptimeMillis() - bar.outsideAt > 400) { if (bar.expanded) bar.collapse() else bar.expand() }
            }
            setOnLongClickListener { longPress() }
            setOnTouchListener(pull)
        }
        side = SideView(themed).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO; onDropEnd = ::sync }
        bar = BarView(themed, ::onBarWindow) { longPress() }.apply { setOnTouchListener { v, e -> !expanded && pull.onTouch(v, e) } }

        panes = listOf(
            Pane(side, params("side").apply { flags = flags or LayoutParams.FLAG_NOT_TOUCHABLE }),
            Pane(bar, params("bar").apply { flags = flags or LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH }),
            Pane(ring, params("ring")),
        )
        panes.forEach { it.view.visibility = View.GONE }
        relayout()
        prefs.sp.registerOnSharedPreferenceChangeListener(onPrefs)
        service.registerReceiver(clock, IntentFilter().apply {
            for (a in listOf(Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, Intent.ACTION_TIME_TICK, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) addAction(a)
        }, Context.RECEIVER_NOT_EXPORTED)
        Hub.add(hub)
    }

    /** 은행 앱·가로 화면 등에서 숨기기(창은 그대로 두고 안 보이고 안 눌리게) */
    fun setHidden(hidden: Boolean) {
        if (this.hidden == hidden) return
        this.hidden = hidden
        if (panes.isEmpty()) return
        settle.run()      // 갈아입던 중이면 바로 끝낸다
        sideTexts(); sync()
    }

    /** 회전·접기·펼치기 뒤 위치 다시 잡기 */
    fun relayout() {
        if (panes.isEmpty()) return
        // 뷰는 만들 때의 배율로 크기를 정해 둔다. 배율이 바뀌면(접기·펼치기, 화면·글자 크기 설정) 새로 만든다.
        if (scale != scaleNow()) { release(); show(); return }
        val display = service.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return
        // 구멍 자리(CutoutLocator)와 같은 잣대: 지금 방향의 화면 전체
        val screen = DisplayMetrics().also { @Suppress("DEPRECATION") display.getRealMetrics(it) }
        val fit = prefs.fit(Prefs.screenOf(service))
        val d = service.resources.displayMetrics.density
        val found = CutoutLocator.find(service)
        // 구멍을 못 찾으면 상단바 가운데
        val bar0 = service.resources.getIdentifier("status_bar_height", "dimen", "android").let { if (it > 0) service.resources.getDimension(it) else 28 * d }
        val cx = (found?.cx ?: (screen.widthPixels / 2f)) + fit.dx
        hole = ((found?.diameter ?: (20 * d)) + fit.grow).coerceAtLeast(8f)
        thick = fit.thick.toFloat().coerceAtLeast(1f)
        val cy = (found?.cy ?: maxOf(bar0 / 2, hole / 2 + thick + 2 * d)) + fit.dy
        restyle()

        val r = ring.look!!.outer + if (prefs.antiBurn) 1 else 0   // 그림이 1px 옮겨 가도 안 잘리게
        panes[2].params.apply {
            x = floor(cx - r).toInt(); y = floor(cy - r).toInt()
            width = ceil(r * 2).toInt() + 1; height = width
            ring.center(cx - x, cy - y)
        }
        val body = hole / 2 + thick
        panes[0].params.apply {
            val half = ring.look!!.beside + SideView.sideDp(SideView.clampSize(prefs.textSize).toFloat()) * d
            x = floor(cx - half).toInt().coerceAtLeast(0); y = floor(cy - body - 4 * d).toInt()
            width = ceil(cx + half).toInt().coerceAtMost(screen.widthPixels) - x
            height = ceil(body * 2 + (4 + SideView.DROP_DP) * d).toInt()
            side.place(cx - x, cy - y, ring.look!!.beside)
        }
        val nav = service.resources.getIdentifier("navigation_bar_height", "dimen", "android").let { if (it > 0) service.resources.getDimension(it) else 24 * d }
        bar.dress(prefs.barShape, prefs.cardPlace, prefs.barWave, prefs.textColor)
        bar.place(cx, cy, body, screen.widthPixels, screen.heightPixels, nav)
        sideTexts()
        panes.forEach(::apply)
        sync()
    }

    private fun scaleNow() = service.resources.configuration.let { Triple(it.densityDpi, it.fontScale, it.locales) }

    /** 창 떼고 듣기 끝 */
    fun release() {
        if (panes.isEmpty()) return
        Hub.remove(hub)
        swapping = false
        ring.removeCallbacks(settle)
        side.removeCallbacks(everySecond)
        prefs.sp.unregisterOnSharedPreferenceChangeListener(onPrefs)
        guard("receiver") { service.unregisterReceiver(clock) }
        panes.forEach { p -> if (p.view.isAttachedToWindow || p.view.parent != null) guard("remove") { wm.removeViewImmediate(p.view) } }
        panes = emptyList()
    }

    private val hub = object : Hub.Listener {
        private var last: RingState? = null
        override fun onState(state: RingState) {
            if (state.home != home) {
                val was = figure()
                home = state.home; prefs = Prefs(service, home)
                if (figure() != was) swap()      // 색만 다르면 링이 알아서 번진다
            }
            if (!swapping) { restyle(); sideTexts() }
            if (last?.noticeCount != state.noticeCount) bar.refreshShelf { Hub.actions?.notices().orEmpty() }
            sync()
            if (last?.battery != state.battery || last?.charging != state.charging) RingWidget.refresh(service)
            last = state
        }
        override fun onLive(items: List<Live>) { bar.show(items); sync() }
        override fun onBlip(blip: Blip) { if (!hidden && awake) blip(blip) }
    }

    /** 설정 파일을 불러오면 바뀜 알림이 키마다 온다. 다음 장을 그리기 직전에 한 번만 다시 놓는다 */
    private val onPrefs = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> Choreographer.getInstance().run { removeFrameCallback(again); postFrameCallback(again) } }
    private val again = Choreographer.FrameCallback { relayout() }

    /** 홈과 앱에서 따로 쓰는 것 가운데 색 말고 모습을 바꾸는 것 */
    private fun figure() = prefs.run { listOf(style, showSignal, left, right, textColor, textSize, textWeight, fit(Prefs.screenOf(service))) }

    /** 홈과 앱의 모습이 다르면 잠깐 흐려졌다가 새 자리·모양으로 나타난다. 창을 미끄러뜨리지 않는다 */
    private fun swap() {
        if (hidden || !awake || !ValueAnimator.areAnimatorsEnabled() || !ring.isShown) return relayout()
        swapping = true
        for (v in listOf(ring, side)) v.animate().alpha(0f).duration = 110
        ring.removeCallbacks(settle)
        ring.postDelayed(settle, 120)
    }

    private val settle = Runnable {
        if (!swapping || panes.isEmpty()) return@Runnable
        swapping = false
        ring.animate().cancel(); side.animate().cancel()
        relayout()
        if (ring.isShown) for (v in listOf(ring, side)) { val to = v.alpha; v.alpha = 0f; v.animate().alpha(to).duration = 180 }
    }

    private val clock = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) awake = false
            if (i.action == Intent.ACTION_SCREEN_ON) awake = true
            if (panes.isEmpty()) return
            sideTexts()
            sync()
        }
    }

    private fun restyle() {
        val s = Hub.state
        ring.look = ringLook(s, prefs, hole, thick)
        ring.lively = awake && !hidden && !s.powerSave
        ring.timer = s.timer?.takeIf { it.ringing || prefs.timerRing }
        ring.contentDescription = if (s.timer?.ringing == true) service.getString(R.string.ring_say_ringing) else service.getString(if (s.charging) R.string.ring_say_charging else R.string.ring_say, s.battery)
    }

    private val everySecond = Runnable { if (panes.isNotEmpty()) { sideTexts(); sync() } }

    private fun sideTexts() {
        val s = Hub.state
        side.texts(sideLabel(service, prefs.left, s, prefs), sideLabel(service, prefs.right, s, prefs), prefs.textColor, prefs.textSize, prefs.textWeight)
        side.removeCallbacks(everySecond)
        val t = s.timer ?: return
        if (!hidden && awake && !t.ringing && t.pausedLeft == null && (prefs.left == SideItem.TIMER_LEFT || prefs.right == SideItem.TIMER_LEFT))
            side.postDelayed(everySecond, t.left(SystemClock.elapsedRealtime()) % 1000 + 5)
    }

    private fun blip(b: Blip) {
        when (b) {
            is Blip.Gauge -> {
                if (!prefs.gauge) return
                ring.gauge(b.percent)
                side.drop(if (b.kind == Blip.Gauge.Kind.VOLUME) R.drawable.ic_volume else R.drawable.ic_brightness)
            }
            is Blip.Mode -> if (prefs.modeBlip) side.drop(modeIcon(b.kind), !b.on)
            is Blip.ChargeStart -> {
                ring.chargeStart()
                // 바가 와트를 보여 주면 두 번 쓰지 않는다
                if (!(prefs.bar && prefs.barCharging)) side.drop(R.drawable.ic_bolt, label = if (b.watts > 0) watts(b.watts) else "${b.percent}%")
            }
        }
        sync()
    }

    private fun modeIcon(k: Blip.Mode.Kind) = when (k) {
        Blip.Mode.Kind.DND -> R.drawable.ic_dnd
        Blip.Mode.Kind.VIBRATE -> R.drawable.ic_vibrate
        Blip.Mode.Kind.SILENT -> R.drawable.ic_silent
        Blip.Mode.Kind.SOUND -> R.drawable.ic_sound
        Blip.Mode.Kind.AIRPLANE -> R.drawable.ic_airplane
        Blip.Mode.Kind.TORCH -> R.drawable.ic_torch
        Blip.Mode.Kind.POWER_SAVE -> R.drawable.ic_power_save
        Blip.Mode.Kind.BLUETOOTH -> R.drawable.ic_bluetooth
    }

    private fun longPress(): Boolean {
        if (prefs.longPress == LongPress.NONE) return false
        pull.stop()
        ring.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        when (prefs.longPress) {
            // 잠긴 화면에서는 알림 내용을 우리가 펼치지 않고 시스템 알림창에 맡긴다
            LongPress.NOTICES -> if (service.getSystemService(KeyguardManager::class.java).isKeyguardLocked) service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
                else bar.openShelf(Hub.actions?.notices().orEmpty())
            LongPress.REDRAW -> ring.post { redraw() }   // 누르던 창을 떼는 일이라 이 손짓이 끝난 다음에
            else -> Quick.run(service, prefs.longPress)
        }
        return true
    }

    /** 다른 앱 창 밑에 깔렸거나 자리가 틀어졌을 때 쓰라고: 창을 모두 새로 붙인다 */
    private fun redraw() {
        if (panes.isEmpty()) return
        release(); show()
        ring.let { it.post { it.chargeStart() } }   // 새 창은 다음 장에야 붙는다. 그때 차오르는 움직임으로 다시 그렸다고 알린다
    }

    /** 세 창을 보일지, 링을 누를 수 있을지 맞춘다 */
    private fun sync() {
        val on = !hidden && awake
        if (!on) { bar.collapse(now = true); side.clearDrop() }
        ring.lively = on && !Hub.state.powerSave
        val dim = if (prefs.dimNight && Calendar.getInstance().get(Calendar.HOUR_OF_DAY).let { it >= 22 || it < 7 }) 0.45f else 1f
        if (!swapping && ring.alpha != dim) { ring.animate().cancel(); side.animate().cancel(); ring.alpha = dim; side.alpha = dim }
        val (x, y) = if (prefs.antiBurn) drift(System.currentTimeMillis() / DRIFT_MS, 1) else STAY
        ring.drift(x, y); bar.drift(x, y)
        val (sx, sy) = if (prefs.antiBurn) drift(System.currentTimeMillis() / DRIFT_MS, 2) else STAY
        side.drift(sx, sy)
        bar.lively = ring.lively
        side.showTexts = !bar.showing
        side.visibility = vis(on && (side.dropping || (side.hasText && !bar.showing)))
        bar.visibility = vis(on && bar.showing)
        ring.visibility = vis(on)
        // 눌러도 할 일이 없으면 아래 앱이 눌리게 비켜 준다
        val p = panes[2]
        val idle = !bar.showing && prefs.longPress == LongPress.NONE && Hub.state.timer?.ringing != true
        val flags = if (idle) p.params.flags or LayoutParams.FLAG_NOT_TOUCHABLE else p.params.flags and LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        if (flags != p.params.flags) { p.params.flags = flags; apply(p) }
    }

    private fun vis(on: Boolean) = if (on) View.VISIBLE else View.GONE

    private fun onBarWindow(r: Rect) {
        val p = panes.getOrNull(1) ?: return
        if (p.params.x == r.left && p.params.y == r.top && p.params.width == r.width() && p.params.height == r.height()) return
        p.params.apply { x = r.left; y = r.top; width = r.width().coerceAtLeast(1); height = r.height().coerceAtLeast(1) }
        apply(p)
        sync()
    }

    /** 아직 안 붙었으면 붙이고, 붙었으면 자리를 바꾼다. 실패해도 서비스는 살린다(다음 relayout 에서 다시 붙인다). */
    private fun apply(p: Pane) = guard("window ${p.params.title}") {
        if (p.view.parent == null) wm.addView(p.view, p.params) else wm.updateViewLayout(p.view, p.params)
    }

    private inline fun guard(what: String, block: () -> Unit) {
        try { block() } catch (e: RuntimeException) { Log.w("PunchRing", what, e) }
    }

    private fun params(name: String) = LayoutParams(
        1, 1, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        title = "punchring-$name"
        gravity = Gravity.TOP or Gravity.LEFT
        // 카메라 구멍·상단바 자리에도 그대로, 화면 좌표로 놓는다
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        windowAnimations = 0
        // 안 끄면 알약이 카드로 커질 때 시스템이 창을 미끄러뜨려 내용이 어긋난다
        if (Build.VERSION.SDK_INT >= 34) setCanPlayMoveAnimation(false)
    }
}

private const val DRIFT_MS = 120_000L
private val STAY = 0f to 0f

/** 화면 자국 막기: 가운데에서 [r] px 떨어진 네모 둘레를 한 번에 1px 씩 돈다. 한 걸음에 2분이라 눈에 안 띈다 */
internal fun drift(step: Long, r: Int): Pair<Float, Float> {
    val side = 2 * r
    val at = (step % (side * 4)).toInt()
    val k = at % side - r
    return when (at / side) { 0 -> k to -r; 1 -> r to k; 2 -> -k to r; else -> -r to -k }.let { (x, y) -> x.toFloat() to y.toFloat() }
}

/**
 * 아래로 쓸기. 링·알약에서 시작한 쓸기를 시스템이 넘겨받지 않는 폰에서만 대신 알림창을 연다.
 * 쓸기로 정해지기 전까지는 뷰가 누르기·길게 누르기를 그대로 처리한다.
 */
private class PullDown(private val onPull: () -> Unit) : View.OnTouchListener {
    private var downX = 0f
    private var downY = 0f
    private var watching = false
    private var pulled = false

    /** 길게 누르기로 끝난 손짓은 더 쓸어도 알림창을 열지 않는다 */
    fun stop() { watching = false }

    override fun onTouch(v: View, e: MotionEvent): Boolean {
        val dy = e.rawY - downY
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; watching = true; pulled = false }
            MotionEvent.ACTION_MOVE -> if (watching && dy > ViewConfiguration.get(v.context).scaledTouchSlop && dy > abs(e.rawX - downX)) {
                watching = false; pulled = true
                v.cancelLongPress(); v.isPressed = false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                watching = false
                // 보통은 끄는 도중 시스템이 터치를 상단바로 넘겨받아 직접 연다(여기는 CANCEL). 도중에 우리도 열면 둘이 부딪혀 닫힌다
                // 제자리로 되돌아와 떼면 그만둔 것이다
                if (pulled && e.actionMasked == MotionEvent.ACTION_UP && dy > ViewConfiguration.get(v.context).scaledTouchSlop) onPull()
                return pulled.also { pulled = false }
            }
        }
        return pulled
    }
}
