package app.punchring.core

import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import app.punchring.model.Live
import app.punchring.model.Prefs

/**
 * 다 된 타이머를 소리·진동·손전등으로 길어야 1분 울린다.
 * 화면이 꺼지고 접근성 서비스가 없어도 끝까지 울리고 제때 멎게 포그라운드 서비스로 둔다.
 */
class TimerRinger : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var camera: CameraManager
    private var tone: Ringtone? = null
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val t = ringing
        // 그새 꺼졌으면(t == null) 소리 없는 알림으로 약속만 지키고 멈춘다
        attempt { startForeground(TimerCenter.RING, TimerCenter.notice(this, t ?: Live.Timer(endsAt = 0, totalMs = 0))) }
        up = true
        if (t == null) { stopSelf(); return START_NOT_STICKY }
        val prefs = Prefs(this)
        attempt { awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "punchring:timer").apply { acquire(RING_MS + 5_000) } }
        if (prefs.timerSound) attempt {
            tone = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                isLooping = true
                play()
            }
        }
        if (prefs.timerVibrate && (prefs.timerSound || TimerCenter.mayBuzz(this))) attempt {
            getSystemService(Vibrator::class.java).vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 500, 300, 500, 900), 0), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
            )
        }
        if (prefs.timerFlash) attempt { flash() }
        handler.postDelayed({ stop(this); TimerCenter.done(this) }, RING_MS)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        ringing = null
        handler.removeCallbacksAndMessages(null)
        attempt { tone?.stop() }
        attempt { getSystemService(Vibrator::class.java).cancel() }
        if (light != null) attempt {
            camera.unregisterTorchCallback(torch)
            camera.unregisterAvailabilityCallback(cameras)
            blinkUntil = SystemClock.elapsedRealtime() + SETTLE_MS     // 마지막 켜짐·꺼짐은 조금 늦게 온다
            was?.let { camera.setTorchMode(light!!, it) }
        }
        attempt { awake?.release() }
        TimerCenter.publish(this)
        super.onDestroy()
    }

    // ── 손전등 깜빡임. 카메라를 쓰는 동안은 쉰다 ──

    private var light: String? = null
    private var was: Boolean? = null            // 울리기 전에 켜져 있었나. 끝나면 그대로 돌려놓는다
    private var lit = false
    private val busy = HashSet<String>()

    private fun flash() {
        camera = getSystemService(CameraManager::class.java)
        light = Quick.flashCamera(camera) ?: return
        blinkUntil = Long.MAX_VALUE
        camera.registerAvailabilityCallback(cameras, handler)
        camera.registerTorchCallback(torch, handler)      // 등록하면 지금 켜졌는지가 바로 온다
    }

    private val cameras = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(id: String) { busy += id }
        override fun onCameraAvailable(id: String) { busy -= id }
    }

    private val torch = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, on: Boolean) {
            if (id != light || was != null) return
            was = on; lit = on
            handler.post(blink)
        }
    }

    private val blink = object : Runnable {
        override fun run() {
            handler.postDelayed(this, BLINK_MS)
            if (busy.isNotEmpty()) return
            lit = !lit
            attempt { camera.setTorchMode(light!!, lit) }
        }
    }

    /** 접근성 서비스와 한 프로세스라, 소리나 카메라가 막힌 폰에서도 앱이 죽으면 안 된다. */
    private inline fun attempt(what: () -> Unit) { runCatching(what).onFailure { Log.w("PunchRing", "timer", it) } }

    companion object {
        private const val RING_MS = 60_000L
        private const val BLINK_MS = 500L
        private const val SETTLE_MS = 1_000L

        /** 울리는 동안의 타이머. 프로세스가 죽으면 소리도 멎으므로 저장하지 않는다. */
        var ringing: Live.Timer? = null
            private set
        /** startForeground 까지 마쳤나. 그 전에 stopService 를 부르면 시스템이 앱을 죽인다 */
        private var up = false
        private var blinkUntil = 0L
        /** 지금 바뀌는 손전등은 타이머가 깜빡이는 것인가 */
        val blinking get() = SystemClock.elapsedRealtime() < blinkUntil

        /** 못 띄우면 false. 그때는 부른 쪽이 알림으로 알린다. */
        fun start(context: Context, total: Long): Boolean {
            ringing = Live.Timer(endsAt = SystemClock.elapsedRealtime(), totalMs = total, ringing = true)
            up = false
            return runCatching { context.startForegroundService(Intent(context, TimerRinger::class.java)) }.onFailure { ringing = null }.isSuccess
        }

        /** 아직 뜨는 중이면 onStartCommand 가 [ringing] 이 빈 것을 보고 스스로 멈춘다. */
        fun stop(context: Context) {
            if (ringing == null) return
            ringing = null
            if (up) context.stopService(Intent(context, TimerRinger::class.java))
        }
    }
}
