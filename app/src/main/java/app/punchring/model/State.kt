package app.punchring.model

import android.graphics.Bitmap
import android.graphics.drawable.Drawable

enum class Link { NONE, WIFI, MOBILE }
enum class Ringer { NORMAL, VIBRATE, SILENT }
/** 음악 앱의 섞기·반복. NONE 은 앱이 안 받는 것(단추를 안 보인다), UNKNOWN 은 받지만 지금 켜졌는지 모르는 것 */
enum class Knob { NONE, UNKNOWN, OFF, ON }

/** 폰 상태 한 장. core 가 채우고 ui 가 그린다. */
data class RingState(
    val battery: Int = 100,
    val charging: Boolean = false,
    val tempC: Float = 0f,
    val chargeWatts: Float = 0f,
    val minutesToFull: Int = -1,          // 모르면 -1
    val powerSave: Boolean = false,
    val link: Link = Link.NONE,
    val netLabel: String = "",            // "Wi-Fi", "5G", "LTE" …
    val signal: Int = 0,                  // 0..4
    val bytesPerSec: Long = 0,
    val ringer: Ringer = Ringer.NORMAL,
    val dnd: Boolean = false,
    val airplane: Boolean = false,
    val vpn: Boolean = false,
    val dataSaver: Boolean = false,
    val btAudio: Boolean = false,
    val torch: Boolean = false,
    val cameraInUse: Boolean = false,
    val micInUse: Boolean = false,
    val nextAlarmAt: Long = 0,            // 없으면 0
    val home: Boolean = false,            // 홈 화면이 앞에 있나. 모르면 false
    val frontApp: String = "",            // 앞에 뜬 앱의 패키지 이름. 모르거나 잠겼으면 ""
    val backdrop: Int = 0,                // 상단바 뒤 배경 색 그대로(불투명). matchBackdrop 이 꺼졌거나 못 쟀으면 0. 링 색은 against() 로 고른다
    val noticeCount: Int = 0,             // 알림창에 쌓인 알림 수
    val carrier: String = "",             // 통신사 이름
    val timer: Live.Timer? = null,        // 돌거나 멈추거나 울리는 타이머. 바를 껐거나 밀어 치워도 여기에는 있다
)

/** 링 옆 바에 펼칠 거리. 앞에 있는 것이 먼저 보인다. */
sealed interface Live {
    val id: String

    data class Music(
        override val id: String, val pkg: String, val title: String, val artist: String,
        val art: Bitmap?, val playing: Boolean, val positionMs: Long, val durationMs: Long,
        val updatedAt: Long,              // positionMs 를 잰 SystemClock.elapsedRealtime()
        val shuffle: Knob = Knob.NONE, val repeat: Knob = Knob.NONE,
    ) : Live

    data class Notice(
        override val id: String, val pkg: String, val appName: String, val icon: Drawable?,
        val title: String, val text: String, val postedAt: Long,
    ) : Live

    /** 시각은 elapsedRealtime 기준. 멈춰 두면 [pausedLeft] 에 남은 시간(ms)이 들고 endsAt 은 뜻이 없다. [ringing] 은 다 되어 울리는 중 */
    data class Timer(
        override val id: String = "timer", val endsAt: Long, val totalMs: Long, val pausedLeft: Long? = null, val ringing: Boolean = false,
    ) : Live {
        fun left(now: Long) = if (ringing) 0 else pausedLeft ?: (endsAt - now).coerceAtLeast(0)
    }
    data class Recording(override val id: String = "recording", val startedAt: Long) : Live   // 화면 녹화 중. elapsedRealtime
    data class Charging(override val id: String = "charging", val watts: Float, val minutesToFull: Int) : Live
    data class LowBattery(override val id: String = "low", val percent: Int) : Live

    /** 걸려 온 전화([incoming])나 하고 있는 통화. 잠금 화면에서 가려야 하면 name 은 "", photo 는 null. startedAt 은 elapsedRealtime, 모르면 0 */
    data class Call(
        override val id: String, val pkg: String, val appName: String, val icon: Drawable?, val name: String, val photo: Drawable?,
        val incoming: Boolean, val video: Boolean, val startedAt: Long, val buttons: List<LiveButton>,
    ) : Live

    /** 다른 앱이 하고 있는 일. 글은 모르거나 가려야 하면 "", percent 는 모르면 -1 */
    data class Ongoing(
        override val id: String, val kind: Kind, val pkg: String, val appName: String, val icon: Drawable?,
        val picture: Drawable?,           // 그 앱이 붙인 그림(꺾는 방향, 가게). 없으면 null
        val brief: String,                // 알약에 들어갈 짧은 글(남은 거리, 남은 분)
        val title: String, val text: String,
        val arrival: String,              // 도착 시각처럼 곁들이는 글
        val percent: Int, val buttons: List<LiveButton>,
    ) : Live {
        /** 길 안내 / 배달·택시처럼 단계가 있는 일 / 내려받기·올리기 */
        enum class Kind { ROUTE, TRACK, TASK }
    }
}

/** 카드의 단추. APP 은 그 앱이 알림에 단 단추라 [label] 을 그대로 쓰고, 나머지는 ui 가 이름을 짓는다. 누르면 LiveActions.press */
data class LiveButton(val kind: Kind, val label: String = "") { enum class Kind { ANSWER, DECLINE, HANG_UP, APP } }

/** 잠깐 보여 주는 일. 링이 게이지나 아이콘으로 바뀌었다 돌아온다. */
sealed interface Blip {
    data class Gauge(val kind: Kind, val percent: Int) : Blip { enum class Kind { VOLUME, BRIGHTNESS } }
    data class Mode(val kind: Kind, val on: Boolean) : Blip {
        enum class Kind { DND, VIBRATE, SILENT, SOUND, AIRPLANE, TORCH, POWER_SAVE, BLUETOOTH }
    }
    data class ChargeStart(val percent: Int, val watts: Float) : Blip
}

/** 바에서 누른 일. core 가 구현해 Hub.actions 에 넣는다. */
interface LiveActions {
    fun togglePlay()
    fun next()
    fun previous()
    fun open(item: Live)
    fun dismiss(item: Live)               // 바에서만 치운다. 타이머는 계속 돈다
    fun cancelTimer()
    fun toggleTimer()                     // 돌면 잠깐 멈추고, 멈춰 있으면 잇는다
    fun extendTimer()                     // 1분 늘린다
    fun silenceTimer()                    // 울리는 것을 멈춘다
    fun toggleShuffle()
    fun cycleRepeat()
    fun press(item: Live, button: Int)    // Call·Ongoing 의 buttons 가운데 몇째
    fun notices(): List<Live.Notice>      // 알림창에 쌓인 알림, 새것부터. 누르면 open()
}
