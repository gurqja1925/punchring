package app.punchring.core

import android.app.Activity
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.text.format.DateUtils
import app.punchring.R
import app.punchring.model.Hub
import app.punchring.model.Live
import app.punchring.model.Prefs

/** 폰을 켠 횟수. 저장해 둔 것이 이번에 켠 뒤의 것인지 가린다. */
fun bootCount(context: Context) = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

/** 타이머 하나. 서비스가 죽어도 이어지게 끝나는 때를 저장하고, 울리는 일은 정확한 알람에 맡긴다. 메인 스레드에서만. */
object TimerCenter {
    private const val MINUTE = 60_000L
    // 알림 번호. 1 은 0.1.2 부터 쓰던 것
    private const val DONE = 1
    private const val RUNNING = 2
    const val RING = 3
    // 알림 단추가 TimerReceiver 에 보내는 일. 이름이 없으면 다 됐다는 알람이다
    const val HOLD = "hold"
    const val MORE = "more"
    const val CANCEL = "cancel"
    const val SILENCE = "silence"

    private fun saved(context: Context) = context.applicationContext.getSharedPreferences("timer", Context.MODE_PRIVATE)

    /** 돌거나 멈추거나 울리는 타이머. 폰을 껐다 켜면 알람도 사라지므로 없는 것으로 친다. */
    fun current(context: Context): Live.Timer? {
        TimerRinger.ringing?.let { return it }
        val s = saved(context)
        if (s.getInt("boot", -1) != bootCount(context)) return null
        return Live.Timer(endsAt = s.getLong("endsAt", 0), totalMs = s.getLong("total", 0), pausedLeft = s.getLong("pausedLeft", -1).takeIf { it >= 0 })
            .takeIf { it.left(SystemClock.elapsedRealtime()) in 1..it.totalMs }
    }

    fun toggle(context: Context) = if (current(context) != null) cancel(context) else start(context, Prefs(context).timerMinutes)

    fun start(context: Context, minutes: Int) {
        TimerRinger.stop(context)
        context.getSystemService(NotificationManager::class.java).cancel(DONE)
        val total = minutes.coerceIn(1, 24 * 60) * MINUTE
        set(context, Live.Timer(endsAt = SystemClock.elapsedRealtime() + total, totalMs = total))
    }

    fun cancel(context: Context) { TimerRinger.stop(context); set(context, null) }

    /** 울릴 때만 듣는다. 묵은 알림의 단추가 그 뒤에 켠 타이머를 끄지 않게 */
    fun silence(context: Context) { if (TimerRinger.ringing != null) cancel(context) }

    /** 돌면 잠깐 멈추고, 멈춰 있으면 잇는다. */
    fun hold(context: Context) {
        val t = current(context)?.takeUnless { it.ringing } ?: return
        set(context, held(t, SystemClock.elapsedRealtime()))
    }

    /** 1분 늘린다. 울리는 중이면 1분 뒤에 다시 울린다. */
    fun extend(context: Context) {
        val t = current(context) ?: return
        if (t.ringing) start(context, 1) else set(context, extended(t))
    }

    fun held(t: Live.Timer, now: Long) = t.pausedLeft?.let { t.copy(endsAt = now + it, pausedLeft = null) } ?: t.copy(pausedLeft = t.left(now))
    fun extended(t: Live.Timer) = t.copy(endsAt = t.endsAt + MINUTE, totalMs = t.totalMs + MINUTE, pausedLeft = t.pausedLeft?.plus(MINUTE))

    /** 접근성 서비스가 (다시) 붙었을 때. 강제 종료로 알람과 알림이 지워졌어도 되살린다. 막 다 되어 알람이 오는 중일 수 있으니 끝난 것은 건드리지 않는다. */
    fun restore(context: Context) = current(context)?.takeUnless { it.ringing }.let { if (it != null) set(context, it) else publish(context) }

    /** 저장·알람·알림·화면을 한 번에 맞춘다. */
    private fun set(context: Context, t: Live.Timer?) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        if (t == null || t.pausedLeft != null) alarms.cancel(alarm(context))
        else alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, t.endsAt, alarm(context))
        saved(context).edit().clear().apply {
            if (t != null) putLong("endsAt", t.endsAt).putLong("total", t.totalMs).putLong("pausedLeft", t.pausedLeft ?: -1).putInt("boot", bootCount(context))
        }.apply()
        context.getSystemService(NotificationManager::class.java).run { if (t == null) cancel(RUNNING) else notify(RUNNING, notice(context, t)) }
        publish(context)
    }

    /** 바를 껐거나 바에서 밀어 치웠어도 Hub.state.timer 에는 있다. */
    fun publish(context: Context) {
        val t = current(context)
        Hub.update { it.copy(timer = t) }
        LiveCenter.timer(t)
    }

    private fun alarm(context: Context) = press(context, null)
    private fun press(context: Context, action: String?) = PendingIntent.getBroadcast(
        context, 0, Intent(context, TimerReceiver::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun finish(context: Context) {
        val prefs = Prefs(context)
        val ringing = (prefs.timerSound || prefs.timerFlash) && TimerRinger.start(context, saved(context).getLong("total", MINUTE))
        set(context, null)
        if (ringing) return
        // 알림 소리는 시스템이 소리 모드·방해 금지에 맞춘다. 진동은 알림 권한이 없어도 울리게 직접 낸다
        done(context, chime(context))
        if (prefs.timerVibrate && mayBuzz(context)) context.getSystemService(Vibrator::class.java).vibrate(
            VibrationEffect.createWaveform(longArrayOf(0, 500, 300, 500, 300, 500), -1),
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION),
        )
    }

    /** 무음이나 방해 금지가 아닌가 */
    fun mayBuzz(context: Context) = context.getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_SILENT &&
        context.getSystemService(NotificationManager::class.java).currentInterruptionFilter <= NotificationManager.INTERRUPTION_FILTER_ALL

    // ── 알림 ──

    /** 다 됐다고 한 번 소리 내는 채널 */
    private fun chime(context: Context) = channel(context, "timer", R.string.core_timer, NotificationManager.IMPORTANCE_HIGH)
    /** 도는 동안 조용히 있는 채널 */
    private fun quiet(context: Context) = channel(context, "timer_on", R.string.core_timer_running, NotificationManager.IMPORTANCE_LOW)

    private fun channel(context: Context, id: String, name: Int, importance: Int, silent: Boolean = false): String {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(id, context.getString(name), importance).apply { enableVibration(false); if (silent) setSound(null, null) },
        )
        return id
    }

    /** 돌거나 멈추거나 울리는 동안의 알림 */
    fun notice(context: Context, t: Live.Timer): Notification {
        val left = t.left(SystemClock.elapsedRealtime())
        val channel = when {
            !t.ringing -> quiet(context)
            // 알람 소리를 따로 내므로 알림은 화면에만 뜨게
            Prefs(context).timerSound -> channel(context, "timer_ring", R.string.core_timer_ringing, NotificationManager.IMPORTANCE_HIGH, silent = true)
            else -> chime(context)
        }
        val b = Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_timer).setOngoing(true).setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(if (t.ringing) Notification.CATEGORY_ALARM else Notification.CATEGORY_STOPWATCH)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentTitle(context.getString(if (t.ringing) R.string.core_timer_done else if (t.pausedLeft != null) R.string.core_timer_paused else R.string.core_timer))
        when {
            t.ringing -> b.setDeleteIntent(press(context, SILENCE))
            t.pausedLeft != null -> b.setContentText(DateUtils.formatElapsedTime(left / 1000))
            else -> b.setWhen(System.currentTimeMillis() + left).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
        }
        for ((action, label) in buttons(t)) b.addAction(Notification.Action.Builder(null, context.getString(label), press(context, action)).build())
        return b.build()
    }

    /** 알림 단추: 하는 일과 글자 */
    fun buttons(t: Live.Timer): List<Pair<String, Int>> =
        if (t.ringing) listOf(SILENCE to R.string.core_silence, MORE to R.string.core_more)
        else listOf(HOLD to if (t.pausedLeft == null) R.string.core_pause else R.string.core_resume, MORE to R.string.core_more, CANCEL to R.string.core_cancel)

    fun done(context: Context, channel: String = quiet(context)) = context.getSystemService(NotificationManager::class.java).notify(
        DONE, Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_timer)
            .setContentTitle(context.getString(R.string.core_timer_done)).setCategory(Notification.CATEGORY_ALARM).build(),
    )
}

class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = when (intent.action) {
        TimerCenter.HOLD -> TimerCenter.hold(context)
        TimerCenter.MORE -> TimerCenter.extend(context)
        TimerCenter.CANCEL -> TimerCenter.cancel(context)
        TimerCenter.SILENCE -> TimerCenter.silence(context)
        else -> TimerCenter.finish(context)
    }
}

/** 앱 아이콘을 길게 누르면 나오는 바로가기(res/xml/shortcuts.xml). 화면 없이 타이머만 켜고 끈다. */
class TimerShortcut : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val minutes = intent.getIntExtra("minutes", 0)
        if (minutes > 0) TimerCenter.start(this, minutes) else TimerCenter.toggle(this)
        finish()
    }
}

/** 빠른 설정 타일: 누르면 시작, 돌고 있으면 취소 */
class TimerTile : TileService() {
    override fun onStartListening() = render()
    override fun onClick() { TimerCenter.toggle(this); render() }

    private fun render() {
        val tile = qsTile ?: return
        val t = TimerCenter.current(this)
        tile.state = if (t != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = when {
            t == null -> getString(R.string.core_minutes, Prefs(this).timerMinutes)
            t.ringing -> getString(R.string.core_timer_done)
            t.pausedLeft != null -> getString(R.string.core_timer_paused)
            else -> getString(R.string.core_timer_on)
        }
        tile.updateTile()
    }
}
