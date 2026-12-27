package app.punchring.core

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Looper
import android.os.SystemClock
import android.os.Vibrator
import android.provider.Settings
import app.punchring.R
import app.punchring.model.Blip
import app.punchring.model.Hub
import app.punchring.model.Live
import app.punchring.model.Prefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowCameraCharacteristics
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class TimerTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms
    private val notes get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    private fun press(action: String?) = TimerReceiver().onReceive(app, Intent(action))
    private fun left() = TimerCenter.current(app)?.left(SystemClock.elapsedRealtime())
    private fun words(n: Notification) = n.actions.orEmpty().map { it.title.toString() }

    @After fun quiet() { TimerCenter.cancel(app) }

    @Test fun math() {
        val t = Live.Timer(endsAt = 100_000, totalMs = 90_000)
        val held = TimerCenter.held(t, 40_000)
        assertEquals(60_000L, held.left(999_999))
        val on = TimerCenter.held(held, 500_000)
        assertEquals("멈춰 있던 만큼 뒤로 밀린다", 560_000L, on.endsAt); assertNull(on.pausedLeft)
        assertEquals(Live.Timer(endsAt = 160_000, totalMs = 150_000), TimerCenter.extended(t))
        assertEquals(120_000L, TimerCenter.extended(held).left(0))
        assertEquals(listOf(R.string.core_pause, R.string.core_more, R.string.core_cancel), TimerCenter.buttons(t).map { it.second })
        assertEquals(listOf(R.string.core_resume, R.string.core_more, R.string.core_cancel), TimerCenter.buttons(held).map { it.second })
        assertEquals(listOf(R.string.core_silence, R.string.core_more), TimerCenter.buttons(t.copy(ringing = true)).map { it.second })
    }

    /** 바가 없어도(서비스가 안 붙어도) 상태에는 있고, 알림 단추가 듣는다 */
    @Test fun buttonsOnNotification() {
        TimerCenter.start(app, 3); idle(60_000)
        assertEquals(120_000L, left()); assertEquals(1, alarms.size)
        assertEquals(listOf("잠깐 멈춤", "1분 더", "끄기"), words(notes.allNotifications.single()))
        press(TimerCenter.HOLD); idle(600_000)
        assertEquals("멈추면 그대로", 120_000L, left()); assertEquals(0, alarms.size); assertEquals(120_000L, Hub.state.timer!!.pausedLeft)
        assertEquals("이어서", words(notes.allNotifications.single()).first())
        assertEquals("02:00", notes.allNotifications.single().extras.getString(Notification.EXTRA_TEXT))
        press(TimerCenter.MORE); press(TimerCenter.HOLD)
        assertEquals(180_000L, left()); assertEquals(SystemClock.elapsedRealtime() + 180_000, alarms.single().triggerAtTime)
        press(TimerCenter.SILENCE)
        assertNotNull("울리지 않을 때 온 '그만 울리기'는 타이머를 끄지 않는다", left())
        press(TimerCenter.CANCEL)
        assertNull(left()); assertNull(Hub.state.timer); assertEquals(0, alarms.size); assertEquals(0, notes.size())
        press(TimerCenter.HOLD); press(TimerCenter.MORE)
        assertNull(left())
    }

    @Test fun pausedTimerFromBeforeRebootIsDropped() {
        TimerCenter.start(app, 3); press(TimerCenter.HOLD)
        assertNotNull(left())
        Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, 7)
        assertNull(left())
    }

    /** 처음 설정은 0.1.2 와 같다: 알림 한 번, 짧은 진동 세 번, 이어 울리지 않음 */
    @Test fun plainFinish() {
        TimerCenter.start(app, 1); press(null)
        assertNull(TimerCenter.current(app)); assertNull(Hub.state.timer); assertNull(shadowOf(app).nextStartedService)
        assertEquals("timer", notes.allNotifications.single().channelId)
        assertTrue(shadowOf(app.getSystemService(Vibrator::class.java)).isVibrating)
        Prefs(app).timerVibrate = false
        shadowOf(app.getSystemService(Vibrator::class.java)).let { app.getSystemService(Vibrator::class.java).cancel(); press(null); assertFalse(it.isVibrating) }
    }

    private fun ring(): org.robolectric.android.controller.ServiceController<TimerRinger> {
        TimerCenter.start(app, 1); press(null)
        assertEquals(TimerRinger::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        return Robolectric.buildService(TimerRinger::class.java).create().startCommand(0, 1)
    }

    @Test fun ringsUntilSilenced() {
        Prefs(app).timerSound = true
        val service = ring()
        assertTrue(Hub.state.timer!!.ringing); assertEquals(60_000L, Hub.state.timer!!.totalMs)
        val n = shadowOf(service.get()).lastForegroundNotification
        assertEquals("timer_ring", n.channelId); assertEquals(listOf("그만 울리기", "1분 더"), words(n))
        assertNull("알람 소리와 겹치지 않게 채널은 조용하다", app.getSystemService(NotificationManager::class.java).getNotificationChannel("timer_ring").sound)
        idle(5_000)
        assertTrue(shadowOf(app.getSystemService(Vibrator::class.java)).isVibrating)
        press(TimerCenter.SILENCE)
        assertNull(Hub.state.timer)
        assertEquals(TimerRinger::class.java.name, shadowOf(app).nextStoppedService.component!!.className)
        service.destroy(); idle(120_000)
        assertFalse(shadowOf(app.getSystemService(Vibrator::class.java)).isVibrating)
        assertEquals("끈 뒤에는 남기지 않는다", 0, notes.allNotifications.count { it.channelId == "timer_on" })
    }

    /** startForegroundService 뒤 startForeground 전에 stopService 가 가면 시스템이 앱을 죽인다 */
    @Test fun silencedBeforeTheServiceIsUp() {
        Prefs(app).timerSound = true
        ring().destroy()                                  // 전에 한 번 울렸어도
        TimerCenter.start(app, 1); press(null)
        assertNotNull(shadowOf(app).nextStartedService)
        press(TimerCenter.SILENCE)
        assertNull(Hub.state.timer); assertNull("아직 멈추지 않는다", shadowOf(app).nextStoppedService)
        val service = Robolectric.buildService(TimerRinger::class.java).create().startCommand(0, 1)
        assertEquals("약속만 지키고", "timer_on", shadowOf(service.get()).lastForegroundNotification.channelId)
        assertTrue("스스로 멈춘다", shadowOf(service.get()).isStoppedBySelf)
        assertFalse(shadowOf(app.getSystemService(Vibrator::class.java)).isVibrating)
        service.destroy(); assertNull(Hub.state.timer)
    }

    @Test fun stopsAfterOneMinuteAndSnoozes() {
        Prefs(app).timerSound = true
        var service = ring()
        idle(59_000); assertTrue(Hub.state.timer!!.ringing)
        idle(1_100); service.destroy()
        assertNull(Hub.state.timer)
        assertEquals("못 들은 사람에게 남긴다", "시간이 다 됐어요", notes.allNotifications.last { it.channelId == "timer_on" }.extras.getString(Notification.EXTRA_TITLE))
        service = ring()
        press(TimerCenter.MORE); service.destroy()
        assertEquals("울릴 때 1분 더", 60_000L, left()); assertEquals(left(), Hub.state.timer!!.left(SystemClock.elapsedRealtime()))
    }

    /** 깜빡이는 동안 손전등 표시가 안 나오고, 카메라를 쓰면 쉬고, 끝나면 처음대로 */
    @Test fun flash() {
        val camera = app.getSystemService(CameraManager::class.java)
        shadowOf(camera).addCamera("0", ShadowCameraCharacteristics.newCameraCharacteristics().also { shadowOf(it).set(CameraCharacteristics.FLASH_INFO_AVAILABLE, true) })
        val blips = ArrayList<Blip>()
        val listener = object : Hub.Listener { override fun onBlip(blip: Blip) { blips += blip } }
        Hub.add(listener)
        val monitor = StatusMonitor(app).apply { start() }; idle(2_000)
        Prefs(app).timerFlash = true
        val service = ring()
        assertEquals("알람 소리를 껐으면 알림 소리 한 번", "timer", shadowOf(service.get()).lastForegroundNotification.channelId)
        camera.setTorchMode("0", false)                  // 시험에는 등록할 때 오는 처음 값이 없다
        val seen = (1..8).map { idle(500); shadowOf(camera).getTorchMode("0") }
        assertEquals(setOf(true, false), seen.toSet())
        org.robolectric.util.ReflectionHelpers.getField<HashSet<String>>(service.get(), "busy") += "1"
        assertEquals("카메라를 쓰는 동안", 1, (1..4).map { idle(500); shadowOf(camera).getTorchMode("0") }.toSet().size)
        TimerCenter.silence(app); service.destroy()
        assertFalse(shadowOf(camera).getTorchMode("0"))
        idle(1_500)
        assertEquals(emptyList<Blip>(), blips); assertFalse(Hub.state.torch)
        camera.setTorchMode("0", true)
        assertEquals("그 뒤로는 다시 알린다", listOf<Blip>(Blip.Mode(Blip.Mode.Kind.TORCH, true)), blips)
        monitor.stop(); Hub.remove(listener); Hub.update { it.copy(torch = false) }
    }

    /** 죽었던 앱이 알람 때문에 깨어나면 서비스가 알람보다 먼저 붙기도 한다 */
    @Test fun serviceAttachedJustBeforeTheAlarm() {
        Prefs(app).timerSound = true
        TimerCenter.start(app, 2); idle(120_500); TimerCenter.restore(app); press(null)
        assertEquals(120_000L, Hub.state.timer!!.totalMs); assertTrue(Hub.state.timer!!.ringing)
    }

    /** 강제 종료하면 알람과 알림이 지워진다 */
    @Test fun restoreSetsAlarmAgain() {
        TimerCenter.start(app, 3); val at = alarms.single().triggerAtTime
        alarms.clear(); app.getSystemService(NotificationManager::class.java).cancelAll()
        TimerCenter.restore(app)
        assertEquals(at, alarms.single().triggerAtTime); assertEquals(1, notes.size())
    }

    @Test fun shortcuts() {
        fun open(minutes: Int?) = Robolectric.buildActivity(TimerShortcut::class.java, Intent().apply { if (minutes != null) putExtra("minutes", minutes) }).create().get().also { assertTrue(it.isFinishing) }
        open(10); assertEquals(600_000L, left())
        open(null); assertNull(left())
        Prefs(app).timerMinutes = 7; open(null); assertEquals(420_000L, left())
    }
}
