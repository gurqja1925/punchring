package app.punchring.core

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Display
import android.view.Surface
import android.view.accessibility.AccessibilityEvent
import app.punchring.model.Blip
import app.punchring.model.Hub
import app.punchring.model.Prefs
import app.punchring.ui.RingOverlay

/** 앱의 중심. 붙어 있는 동안 링을 띄우고 상태를 모은다. 화면 내용은 읽지 않고 창 전환만 받는다. */
class RingService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private var overlay: RingOverlay? = null
    private var monitor: StatusMonitor? = null
    private var backdrop: Backdrop? = null
    private var front: String? = null            // 앞에 뜬 앱
    private var fresh = false                    // front 를 화면이 꺼진 뒤에 새로 들었나. 아니면 잠겼을 때 잠금 화면 뒤에 있는 앱이다
    private var top: String? = null              // front 의 맨 위 화면(액티비티)
    private var wasShut = false                  // 잠겼거나 꺼져 있었나
    private var recents = false                  // 최근 앱 화면이 앞에 뜬 앱을 가렸나
    private val kinds = HashMap<String, HideRules.Kind>()   // 앱마다 한 번만 묻는다. 앱을 업데이트하면 바뀔 수 있어 화면이 꺼질 때 비운다
    private val saved get() = getSharedPreferences("front", MODE_PRIVATE)
    private var shape: List<Any?> = emptyList()

    override fun onServiceConnected() {
        super.onServiceConnected()
        release()
        prefs = Prefs(this)
        Hub.serviceOn = true
        monitor = StatusMonitor(this)
        backdrop = Backdrop(this)
        overlay = RingOverlay(this).also { it.show() }
        LiveCenter.start(this)
        prefs.sp.registerOnSharedPreferenceChangeListener(this)
        registerReceiver(
            receiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
            },
            RECEIVER_NOT_EXPORTED,
        )
        // 이미 떠 있는 앱은 창 전환으로 오지 않는다. 새 창 전환이 올 때까지는 마지막에 본 앱이 앞에 있다고 본다
        front = saved.getString("pkg", null).takeIf { saved.getInt("boot", -1) == bootCount(this) }
        Hub.update { it.copy(home = front != null && front == homeApp()) }
        shape = screenShape()
        getSystemService(DisplayManager::class.java).registerDisplayListener(displays, handler)
        refresh()
    }

    override fun onUnbind(intent: Intent?): Boolean { release(); return super.onUnbind(intent) }
    override fun onDestroy() { release(); super.onDestroy() }
    override fun onInterrupt() {}

    private fun release() {
        val shown = overlay ?: return
        overlay = null
        Hub.serviceOn = false
        handler.removeCallbacks(chargeStart)
        handler.removeCallbacks(atHome)
        prefs.sp.unregisterOnSharedPreferenceChangeListener(this)
        runCatching { unregisterReceiver(receiver) }
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(displays)
        monitor?.stop()
        monitor = null
        backdrop?.stop()
        backdrop = null
        ScrollService.stop()
        LiveCenter.stop()
        shown.release()
    }

    /** 숨길지, 상태를 모을지 다시 정한다. */
    private fun refresh() {
        val shown = overlay ?: return
        val locked = checkLock()
        val seen = front.takeIf { fresh || !locked }
        val main = Prefs.screenOf(this) == "main"
        Hub.update { it.copy(frontApp = seen.orEmpty()) }
        // 화면이 꺼지면 감춘다. 늘 켜진 화면(AOD)에 멈춘 링이 남지 않게
        val hide = !getSystemService(PowerManager::class.java).isInteractive || prefs.hideUpsideDown && main && upsideDown() || HideRules.hide(
            enabled = prefs.enabled, front = seen,
            // 펼친 화면은 바로 들어도 가로가 더 길 수 있다(폴드8 안쪽)
            landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE && !main,
            hideFinance = prefs.hideFinance, hideLandscape = prefs.hideLandscape, hiddenApps = prefs.hiddenApps,
            kind = if (seen != null && (prefs.hideGames || prefs.hideVideos)) kindOf(seen) else HideRules.Kind.OTHER,
            hideGames = prefs.hideGames, hideVideos = prefs.hideVideos,
        )
        shown.setHidden(hide)
        if (hide) { monitor?.stop(); ScrollService.stop() } else monitor?.start()
        // 금융 앱은 숨기지 않기로 했어도 찍지 않는다
        if (!hide && prefs.matchBackdrop && !HideRules.isFinance(seen.orEmpty())) backdrop?.soon()
        else { backdrop?.stop(); if (!hide) Hub.update { it.copy(backdrop = 0) } }
    }

    /** 화면이 켜진 채 잠기기도 한다(앱 고정 풀기, 접기). 그때는 방송이 없어, 창이 바뀔 때마다 보고 내용을 가린다. */
    private fun checkLock(): Boolean {
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val shut = locked || !getSystemService(PowerManager::class.java).isInteractive
        if (shut != wasShut) {
            wasShut = shut
            if (shut) { LiveCenter.noticesGone(); overlay?.fold() }
            NoticeService.instance?.readRunning()
            if (shut) overlay?.fold()        // 방금 빠진 전화의 이름이 줄어드는 알약에 비치지 않게
        }
        return locked
    }

    private fun kindOf(pkg: String) = kinds.getOrPut(pkg) {
        runCatching { packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
            .let { HideRules.kind(pkg, it?.category ?: ApplicationInfo.CATEGORY_UNDEFINED, it?.flags ?: 0) }
    }

    /**
     * 짧게 누르기의 감아올리기. 도는 중이면 멈춘다. 홈·잠금 화면·최근 앱에서는 안 한다.
     * 대신 쓸어내리는 것이 일을 낼 수 있는 곳도 뺀다: 금융 앱과 게임(숨기기를 껐더라도), 전화가 오거나 통화하는 동안.
     */
    fun toStart() {
        val app = front
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val calling = getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL
        if (app == null || locked || recents || calling || app == homeApp() || HideRules.isFinance(app) || kindOf(app) == HideRules.Kind.GAME) ScrollService.stop()
        else ScrollService.toggle(app)
    }

    /** 여기서 난 예외로 앱이 죽으면 시스템이 서비스를 꺼서 링이 사라진다. */
    override fun onAccessibilityEvent(event: AccessibilityEvent) { runCatching { onWindow(event) }.onFailure { Log.w("PunchRing", "window", it) } }

    private fun onWindow(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        checkLock()
        val pkg = event.packageName?.toString() ?: return
        val window = event.className?.toString() ?: return
        if (event.contentChangeTypes and CLOSING != 0) return
        if (pkg == SYSTEM_UI) {
            // 알림창은 이름 없는 틀로 온다(소리 막대 같은 것은 제 이름으로 온다). 위에 잠깐 뜨는 알림도 이렇게 와서, 여기서 멈추기만 하고 열렸다고 적어 두지는 않는다
            if (window == "android.widget.FrameLayout") ScrollService.stop()
            return
        }
        // 최근 앱 화면은 지나가는 자리다. 앱을 고르거나 홈으로 나가면 그 창이 다시 온다
        if ("quickstep" in window) { recents = true; ScrollService.stop(); return }
        val same = pkg == front && fresh
        if (same) recents = false
        if (same && window == top) return        // 보던 화면이 다시 앞에 나왔다. 알림창이 닫혔을 때도 온다
        ScrollService.stop()                     // 대화 상자나 다른 화면이 떴다
        if (!isActivity(pkg, window)) return
        recents = false
        top = window
        if (same) return
        front = pkg
        fresh = true
        // 앱 사이를 쓸어 넘길 때 홈 앱을 스쳐 가므로 잠깐 머물러야 홈으로 친다
        handler.removeCallbacks(atHome)
        if (pkg == homeApp()) handler.postDelayed(atHome, HOME_WAIT_MS) else Hub.update { it.copy(home = false) }
        saved.edit().putString("pkg", pkg).putInt("boot", bootCount(this)).apply()
        refresh()
    }

    private val atHome = Runnable { Hub.update { it.copy(home = true) }; refresh() }

    private fun homeApp() = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo?.packageName

    /** 키보드·대화 상자·떠 있는 창은 액티비티가 아니다. 그런 창은 앞에 뜬 앱으로 치지 않는다. */
    private fun isActivity(pkg: String, window: String) = try {
        packageManager.getActivityInfo(ComponentName(pkg, window), 0)
        true
    } catch (_: PackageManager.NameNotFoundException) { false }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) { refresh(); LiveCenter.publish() }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    handler.removeCallbacks(chargeStart)
                    handler.postDelayed(chargeStart, CHARGE_WAIT_MS)
                }
                Intent.ACTION_POWER_DISCONNECTED -> { handler.removeCallbacks(chargeStart); LiveCenter.unplugged() }
                Intent.ACTION_SCREEN_OFF -> { fresh = false; recents = false; kinds.clear(); refresh(); LiveCenter.noticesGone(); NoticeService.instance?.readRunning() }   // 읽던 알림이 잠금 화면에 남지 않게
                else -> { refresh(); NoticeService.instance?.readRunning(); LiveCenter.publish() }
            }
        }
    }

    /** 꽂은 직후에는 전류가 0 에 가까워 잠깐 기다렸다가 와트와 함께 알린다. */
    private val chargeStart = Runnable {
        if (!getSystemService(PowerManager::class.java).isInteractive || !prefs.enabled) return@Runnable
        monitor?.measure()
        Hub.blip(Blip.ChargeStart(Hub.state.battery, Hub.state.chargeWatts))
        LiveCenter.chargeStarted()
    }

    // ── 회전·접기·펼치기 ──

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ScrollService.stop()
        overlay?.relayout()
        refresh()
    }

    private val displays = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
        override fun onDisplayChanged(id: Int) {
            // 화면 주사율이 바뀔 때마다 불리므로 모양이 달라졌을 때만 다시 놓는다
            val now = screenShape()
            if (id != Display.DEFAULT_DISPLAY || now == shape) return
            shape = now
            ScrollService.stop()
            overlay?.relayout()
            refresh()
        }
    }

    private fun upsideDown() = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.rotation == Surface.ROTATION_180

    private fun screenShape(): List<Any?> {
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return emptyList()
        return listOf(display.rotation, display.mode.physicalWidth, display.mode.physicalHeight, display.cutout)
    }

    private companion object {
        const val SYSTEM_UI = "com.android.systemui"
        const val CHARGE_WAIT_MS = 1_500L
        const val HOME_WAIT_MS = 500L
        /** 창 안의 한 구역이 닫히거나 제목만 바뀌었다는 표시. 새로 뜬 것이 아니다 */
        const val CLOSING = AccessibilityEvent.CONTENT_CHANGE_TYPE_PANE_DISAPPEARED or AccessibilityEvent.CONTENT_CHANGE_TYPE_PANE_TITLE
    }
}
