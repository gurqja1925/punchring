package app.punchring.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.punchring.model.Hub
import app.punchring.model.Live
import app.punchring.model.LiveActions
import app.punchring.model.Prefs

/** 여러 거리를 한 목록으로 모아 Hub.live 에 넣는다. 접근성 서비스가 붙어 있는 동안만 산다. 메인 스레드에서만. */
object LiveCenter : LiveActions {
    private val handler = Handler(Looper.getMainLooper())
    private val queue = LiveQueue()
    private val republish = Runnable { publish() }
    private var app: Context? = null

    private fun now() = SystemClock.elapsedRealtime()

    fun start(context: Context) {
        app = context.applicationContext
        Hub.actions = this
        TimerCenter.restore(context)
        NoticeService.instance?.refresh()
        publish()
    }

    fun stop() {
        app = null
        handler.removeCallbacks(republish)
        queue.removeAll { true }
        Hub.actions = null
        Hub.setLive(emptyList())
    }

    /** 스위치·만료·충전 값을 지금 기준으로 다시 맞춘다. 화면이 켜질 때와 설정이 바뀔 때도 부른다. */
    fun publish() {
        val p = Prefs(app ?: return)
        handler.removeCallbacks(republish)
        val shown = queue.items(now()).filter {
            p.bar && when (it) {
                is Live.Notice -> p.barNotice
                is Live.Music -> p.barMusic
                is Live.Charging, is Live.LowBattery -> p.barCharging
                is Live.Timer -> true
                is Live.Recording -> p.barRecording
            }
        }.map { if (it is Live.Charging) it.copy(watts = Hub.state.chargeWatts, minutesToFull = Hub.state.minutesToFull) else it }
        Hub.setLive(shown)
        queue.nextExpiry()?.let { handler.postDelayed(republish, it - now() + 1) }
    }

    private fun edit(change: LiveQueue.() -> Unit) { if (app != null) { queue.change(); publish() } }

    fun notice(n: Live.Notice) = edit { put(n, now() + LiveQueue.NOTICE_MS) }
    fun noticeGone(key: String) = edit { remove(key) }
    fun noticesGone() = edit { removeAll { it is Live.Notice } }
    fun music(m: Live.Music?) = edit { music(m, now()) }
    /** 도는 것은 끝난 뒤에도 잠깐 둔다. 울리기로 이어질 때 바가 접혔다 다시 열리지 않게 */
    fun timer(t: Live.Timer?) = edit { if (t == null) remove("timer") else put(t, if (t.ringing || t.pausedLeft != null) Long.MAX_VALUE else t.endsAt + 1_000) }
    fun recording(r: Live.Recording?) = edit { if (r == null) remove("recording") else put(r, Long.MAX_VALUE) }
    fun chargeStarted() = edit { put(Live.Charging(watts = 0f, minutesToFull = -1), now() + LiveQueue.POWER_MS) }
    fun lowBattery(percent: Int) = edit { put(Live.LowBattery(percent = percent), now() + LiveQueue.POWER_MS) }
    fun unplugged() = edit { remove("charging") }

    override fun togglePlay() { NoticeService.instance?.player { if (it) pause() else play() } }
    override fun next() { NoticeService.instance?.player { skipToNext() } }
    override fun previous() { NoticeService.instance?.player { skipToPrevious() } }

    override fun open(item: Live) {
        val context = app ?: return
        when (item) {
            is Live.Notice -> if (NoticeService.instance?.openNotice(item.id) != true) Quick.openApp(context, item.pkg)
            is Live.Music -> if (NoticeService.instance?.openPlayer() != true) Quick.openApp(context, item.pkg)
            is Live.Timer, is Live.Recording, is Live.Charging, is Live.LowBattery -> return
        }
        if (item is Live.Notice) edit { dismiss(item) }      // 눌러 연 알림을 지울지는 그 알림이 정한다(openNotice)
    }

    /** 밀어 치웠다. 타이머는 계속 돌다 울리고, 울리는 것을 치우면 멎는다. 알림은 [Prefs.swipeClears] 를 켰을 때만 알림창에서도 지운다. */
    override fun dismiss(item: Live) {
        if (item is Live.Timer && item.ringing) return silenceTimer()
        edit { dismiss(item) }
        if (item is Live.Notice && app?.let { Prefs(it).swipeClears } == true) NoticeService.instance?.clear(item.id)
    }
    override fun cancelTimer() { app?.let(TimerCenter::cancel) }
    override fun toggleTimer() { app?.let(TimerCenter::hold) }
    override fun extendTimer() { app?.let(TimerCenter::extend) }
    override fun silenceTimer() { app?.let(TimerCenter::silence) }
    override fun toggleShuffle() { NoticeService.instance?.press(NoticeService.SHUFFLE) }
    override fun cycleRepeat() { NoticeService.instance?.press(NoticeService.REPEAT) }
    override fun notices(): List<Live.Notice> = NoticeService.instance?.notices().orEmpty()
}
