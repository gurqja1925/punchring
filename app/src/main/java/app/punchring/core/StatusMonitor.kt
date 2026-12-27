package app.punchring.core

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.hardware.camera2.CameraManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TrafficStats
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.telephony.SignalStrength
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import app.punchring.R
import app.punchring.model.Blip
import app.punchring.model.Blip.Mode.Kind
import app.punchring.model.Hub
import app.punchring.model.Link
import app.punchring.model.Mount
import app.punchring.model.Prefs
import app.punchring.model.RingState
import app.punchring.model.Ringer
import app.punchring.model.SideItem
import kotlin.math.abs
import kotlin.math.roundToInt

/** 배터리 최적화에서 빠졌나. 빠져야 오래 켜 두어도 시스템이 서비스를 재우지 않는다. */
fun batteryUnlimited(context: Context) = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

/** 폰 상태를 Hub.state 에 채운다. 링이 보이는 동안만 start 상태로 둔다. 모두 메인 스레드. */
class StatusMonitor(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val net = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.getSystemService(WifiManager::class.java)
    private val camera = context.getSystemService(CameraManager::class.java)

    private var running = false
    private var quietUntil = 0L          // 막 켰을 때 들어오는 처음 값으로는 blip 을 내지 않는다

    /** 이미 모으는 중이면 그사이 달라졌을 권한과 설정만 다시 본다. */
    fun start() {
        if (running) { if (canReadPhone() != phoneAllowed) registerPhone(); poll(); return }
        running = true
        quietUntil = SystemClock.elapsedRealtime() + QUIET_MS
        readModes()
        context.registerReceiver(receiver, IntentFilter().apply { ACTIONS.forEach(::addAction) }, Context.RECEIVER_NOT_EXPORTED)
        autoAdj = readAutoAdj()
        context.contentResolver.registerContentObserver(Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), false, brightness)
        if (net.activeNetwork == null) { link = Link.NONE; vpn = false; publishNet() }   // 끊긴 채 켜지면 콜백이 안 온다
        attempt { net.registerDefaultNetworkCallback(defaultNet, handler) }
        attempt { net.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifiNet, handler) }
        registerPhone()
        audio.registerAudioDeviceCallback(devices, handler)
        audio.registerAudioRecordingCallback(recording, handler)
        recording.onRecordingConfigChanged(audio.activeRecordingConfigurations)
        torches.clear(); busyCameras.clear()      // 등록하면 카메라마다 지금 상태가 바로 온다
        attempt { camera.registerTorchCallback(torch, handler) }
        attempt { camera.registerAvailabilityCallback(cameras, handler) }
        lastBytesAt = 0
        poll()
    }

    fun stop() {
        if (!running) return
        running = false
        handler.removeCallbacks(tick)
        attempt { context.unregisterReceiver(receiver) }
        context.contentResolver.unregisterContentObserver(brightness)
        attempt { net.unregisterNetworkCallback(defaultNet) }
        attempt { net.unregisterNetworkCallback(wifiNet) }
        unregisterPhone()
        audio.unregisterAudioDeviceCallback(devices)
        audio.unregisterAudioRecordingCallback(recording)
        attempt { camera.unregisterTorchCallback(torch) }
        attempt { camera.unregisterAvailabilityCallback(cameras) }
    }

    /** 등록이 막힌 폰(통신 기능 없음, 제조사 제한)에서도 나머지는 돌게 한다. */
    private inline fun attempt(what: () -> Unit) { runCatching(what) }

    private fun quiet() = SystemClock.elapsedRealtime() < quietUntil

    private fun change(edit: (RingState) -> RingState) {
        val old = Hub.state
        Hub.update(edit)
        if (!quiet()) modeBlips(old, Hub.state).forEach(Hub::blip)
    }

    // ── 방송으로 오는 것: 배터리, 모드, 소리 크기 ──

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = when (i.action) {
            Intent.ACTION_BATTERY_CHANGED -> onBattery(i)
            VOLUME_CHANGED -> onVolume(i)
            else -> readModes()
        }
    }

    private fun readModes() = change {
        it.copy(
            powerSave = power.isPowerSaveMode,
            ringer = when (audio.ringerMode) {
                AudioManager.RINGER_MODE_SILENT -> Ringer.SILENT
                AudioManager.RINGER_MODE_VIBRATE -> Ringer.VIBRATE
                else -> Ringer.NORMAL
            },
            dnd = notifications.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL,
            airplane = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0,
            dataSaver = net.restrictBackgroundStatus != ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED,
            nextAlarmAt = alarms.nextAlarmClock?.triggerTime ?: 0,
        )
    }

    private var batteryRead = false
    private var flowing = false          // 실제로 충전 중(꽂혀만 있고 보호 기능으로 멈춘 때는 아님)
    private var millivolts = 0
    private var microAmps = false        // 한 번 알아내면 그대로 간다

    private fun onBattery(i: Intent) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 0)
        if (level < 0 || scale <= 0) return
        val percent = level * 100 / scale
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        flowing = plugged && i.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_CHARGING
        millivolts = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val left = if (flowing) battery.computeChargeTimeRemaining() else -1
        val before = Hub.state.battery
        change {
            it.copy(
                battery = percent, charging = plugged, tempC = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f,
                chargeWatts = watts(), minutesToFull = if (left < 0) -1 else (left / 60_000).toInt(),
            )
        }
        if (batteryRead && before > LOW && percent <= LOW && !plugged) LiveCenter.lowBattery(percent)
        batteryRead = true
        if (flowing) poll()
    }

    private fun watts(): Float {
        if (!flowing) return 0f
        val raw = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        microAmps = microAmps || isMicro(raw)
        return chargeWatts(raw, millivolts, microAmps)
    }

    private fun onVolume(i: Intent) {
        if (quiet()) return
        val stream = i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1)
        val now = i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", -1)
        val before = i.getIntExtra("android.media.EXTRA_PREV_VOLUME_STREAM_VALUE", -1)
        if (stream !in STREAMS || now < 0 || now == before) return
        // 벨소리가 0 이 되거나 0 에서 돌아오면 진동·무음 전환이라 모드 아이콘이 대신 나온다
        if (stream == AudioManager.STREAM_RING && (now == 0 || before == 0)) return
        val min = audio.getStreamMinVolume(stream)
        val range = (audio.getStreamMaxVolume(stream) - min).coerceAtLeast(1)
        Hub.blip(Blip.Gauge(Blip.Gauge.Kind.VOLUME, ((now - min) * 100 / range).coerceIn(0, 100)))
    }

    // ── 밝기 ──

    private var autoAdj = 0f

    private val brightness = object : ContentObserver(handler) {
        override fun onChange(self: Boolean) {
            val adj = readAutoAdj()
            val moved = adj != autoAdj
            autoAdj = adj
            val auto = readSystem(Settings.System.SCREEN_BRIGHTNESS_MODE) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
            // 자동 밝기는 주변 빛만 바뀌어도 값이 움직인다. 사용자가 막대를 옮겼을 때만 보여 준다
            if (quiet() || auto && !moved) return
            Hub.blip(Blip.Gauge(Blip.Gauge.Kind.BRIGHTNESS, (readSystem(Settings.System.SCREEN_BRIGHTNESS) * 100 / 255).coerceIn(0, 100)))
        }
    }

    private fun readSystem(key: String) = Settings.System.getInt(context.contentResolver, key, 0)
    private fun readAutoAdj() =
        runCatching { Settings.System.getFloat(context.contentResolver, "screen_auto_brightness_adj", 0f) }.getOrDefault(0f)

    // ── 네트워크 ──

    private var link = Link.NONE
    private var vpn = false
    private var wifiLevel = 0
    private var mobileLevel = 0
    private var mobileLabel = ""          // 모르면 빈 글

    private fun publishNet() = change {
        it.copy(
            link = link, vpn = vpn,
            netLabel = when (link) { Link.WIFI -> "Wi-Fi"; Link.MOBILE -> mobileLabel.ifEmpty { context.getString(R.string.core_mobile) }; Link.NONE -> "" },
            signal = if (link == Link.WIFI) wifiLevel else mobileLevel,
            carrier = phone?.run { networkOperatorName.orEmpty().ifBlank { simOperatorName } }.orEmpty(),
        )
    }

    private val defaultNet = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            link = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Link.WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Link.MOBILE
                else -> Link.NONE
            }
            publishNet()
        }
        override fun onLost(network: Network) { link = Link.NONE; vpn = false; publishNet() }
    }

    /** VPN 을 켜면 기본 네트워크에 세기가 안 실려서 와이파이를 따로 듣는다. */
    private val wifiNet = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            val dbm = caps.signalStrength
            wifiLevel = if (dbm == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) 0
                else wifi.calculateSignalLevel(dbm) * 4 / wifi.maxSignalLevel.coerceAtLeast(1)
            publishNet()
        }
    }

    private open inner class SignalCallback : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
        override fun onSignalStrengthsChanged(s: SignalStrength) { mobileLevel = s.level.coerceIn(0, 4); publishNet() }
    }
    private inner class LabelCallback : SignalCallback(), TelephonyCallback.DisplayInfoListener {
        override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) {
            mobileLabel = mobileName(info.networkType, info.overrideNetworkType)
            publishNet()
        }
    }

    private var phone: TelephonyManager? = null
    private var phoneCallback: TelephonyCallback? = null
    private var phoneAllowed = false

    private fun canReadPhone() = context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    private fun registerPhone() {
        unregisterPhone()
        phoneAllowed = canReadPhone()
        attempt {
            val tm = context.getSystemService(TelephonyManager::class.java)
                .createForSubscriptionId(SubscriptionManager.getDefaultDataSubscriptionId())
            val callback = if (phoneAllowed) LabelCallback() else SignalCallback()
            tm.registerTelephonyCallback(context.mainExecutor, callback)
            phone = tm; phoneCallback = callback
            publishNet()
        }
    }

    private fun unregisterPhone() {
        attempt { phoneCallback?.let { phone?.unregisterTelephonyCallback(it) } }
        phoneCallback = null
    }

    // ── 소리 기기, 마이크, 카메라, 손전등 ──

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = read()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = read()
        private fun read() = change { s ->
            s.copy(btAudio = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in BT_TYPES })
        }
    }

    private val recording = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) =
            change { s -> s.copy(micInUse = configs.any { !it.isClientSilenced && it.clientAudioSource != HOTWORD }) }
    }

    private val torches = HashSet<String>()
    private val busyCameras = HashSet<String>()

    private fun publishCamera() = change { it.copy(torch = torches.isNotEmpty(), cameraInUse = busyCameras.isNotEmpty()) }

    private val torch = object : CameraManager.TorchCallback() {
        // 타이머가 깜빡이는 것은 켜짐·꺼짐으로 치지 않는다
        override fun onTorchModeChanged(id: String, on: Boolean) { if (TimerRinger.blinking) return; if (on) torches += id else torches -= id; publishCamera() }
        override fun onTorchModeUnavailable(id: String) { torches -= id; publishCamera() }
    }

    private val cameras = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(id: String) { busyCameras += id; publishCamera() }
        override fun onCameraAvailable(id: String) { busyCameras -= id; publishCamera() }
    }

    // ── 알려 주는 콜백이 없는 것: 충전 전류, 초당 데이터 ──

    private var lastBytes = 0L
    private var lastBytesAt = 0L

    private val tick = object : Runnable {
        override fun run() {
            measure()
            if (Hub.state.charging) LiveCenter.publish()
            if (flowing || showsSpeed()) handler.postDelayed(this, TICK_MS)
        }
    }

    /** 멈춰 있으면 한 번 재고, 계속 잴 것이 있을 때만 이어진다. */
    private fun poll() { if (!handler.hasCallbacks(tick)) tick.run() }

    /** 지금 보이는 자리(홈이나 앱, 가로나 세로)의 옆·아래 글자에 속도가 있나. 링이 상단바 끝에 있으면 그쪽 자리는 안 그린다(SideView.show) */
    private fun showsSpeed() = Prefs(context, Hub.state.home, Prefs.tallNow(context)).run {
        SideItem.DATA_SPEED in belowItems || mount != Mount.BAR_START && SideItem.DATA_SPEED in leftItems || mount != Mount.BAR_END && SideItem.DATA_SPEED in rightItems
    }

    fun measure() {
        val watts = watts()
        val speed = speed()
        change { it.copy(chargeWatts = watts, bytesPerSec = speed) }
    }

    /** 양옆에 네트워크 속도를 골랐을 때만 잰다. 아니면 0 으로 두어 링을 괜히 다시 그리지 않는다. */
    private fun speed(): Long {
        if (!showsSpeed()) { lastBytesAt = 0; return 0 }
        val bytes = TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes()
        val now = SystemClock.elapsedRealtime()
        val speed = if (lastBytesAt == 0L || now <= lastBytesAt) 0 else (bytes - lastBytes).coerceAtLeast(0) * 1000 / (now - lastBytesAt)
        lastBytes = bytes; lastBytesAt = now
        return speed
    }

    companion object {
        private const val LOW = 15
        private const val TICK_MS = 2_000L
        private const val QUIET_MS = 1_000L
        private const val MAX_MILLIAMPS = 20_000
        private const val HOTWORD = 1999          // MediaRecorder.AudioSource.HOTWORD(숨은 상수): "하이 빅스비" 대기
        private const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        private val STREAMS = setOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_VOICE_CALL, AudioManager.STREAM_ALARM)
        private val BT_TYPES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HEARING_AID,
        )
        private val ACTIONS = listOf(
            Intent.ACTION_BATTERY_CHANGED, VOLUME_CHANGED, AudioManager.RINGER_MODE_CHANGED_ACTION,
            NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED, Intent.ACTION_AIRPLANE_MODE_CHANGED,
            PowerManager.ACTION_POWER_SAVE_MODE_CHANGED, ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED,
            AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED,
        )

        /** 전류는 µA 로 준다고 되어 있지만 삼성은 mA 로 준다. 값이 너무 크면 삼성이어도 µA 다. */
        fun isMicro(current: Int) = !Build.MANUFACTURER.equals("samsung", true) || current != Int.MIN_VALUE && abs(current) > MAX_MILLIAMPS

        /** 부호는 폰마다 달라 안 본다. 소수 한 자리까지. */
        fun chargeWatts(current: Int, millivolts: Int, microAmps: Boolean): Float {
            if (current == Int.MIN_VALUE) return 0f
            val milliamps = abs(current) / if (microAmps) 1000f else 1f
            return (milliamps * millivolts / 100_000).roundToInt() / 10f
        }

        /** 모르면 빈 글 */
        fun mobileName(type: Int, override: Int) = when {
            type == TelephonyManager.NETWORK_TYPE_NR || override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA ||
                override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED -> "5G"
            type == TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
            type in THREE_G -> "3G"
            else -> ""
        }
        private val THREE_G = setOf(
            TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSPAP,
            TelephonyManager.NETWORK_TYPE_HSDPA, TelephonyManager.NETWORK_TYPE_HSUPA,
        )

        /** 방해 금지가 켜지면 폰이 소리 모드도 무음이라고 알려 온다. 그때 무음 아이콘까지 겹치지 않게 한다. */
        fun modeBlips(old: RingState, new: RingState): List<Blip.Mode> = buildList {
            if (new.dnd != old.dnd) add(Blip.Mode(Kind.DND, new.dnd))
            else if (new.ringer != old.ringer && !new.dnd) add(
                when (new.ringer) {
                    Ringer.VIBRATE -> Blip.Mode(Kind.VIBRATE, true)
                    Ringer.SILENT -> Blip.Mode(Kind.SILENT, true)
                    Ringer.NORMAL -> Blip.Mode(Kind.SOUND, true)
                }
            )
            if (new.airplane != old.airplane) add(Blip.Mode(Kind.AIRPLANE, new.airplane))
            if (new.torch != old.torch) add(Blip.Mode(Kind.TORCH, new.torch))
            if (new.powerSave != old.powerSave) add(Blip.Mode(Kind.POWER_SAVE, new.powerSave))
            if (new.btAudio != old.btAudio) add(Blip.Mode(Kind.BLUETOOTH, new.btAudio))
        }
    }
}
