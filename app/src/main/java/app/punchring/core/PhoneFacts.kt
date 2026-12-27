package app.punchring.core

import android.app.ActivityManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.os.storage.StorageManager
import android.text.format.Formatter
import app.punchring.R
import app.punchring.model.Hub
import app.punchring.model.Link
import app.punchring.ui.minutes
import app.punchring.ui.watts

/** 폰 상태 카드의 한 줄. 둘 다 context 의 언어로 된, 그대로 보여 줄 글 */
data class Fact(val label: String, val value: String)

/** 폰 상태 카드에 쓸 것. 부를 때마다 새로 읽는다. 모르는 것은 뺀다. */
object PhoneFacts {
    fun read(context: Context): List<Fact> = buildList {
        /** 하나를 못 읽어도 나머지는 나오게 한다 */
        fun add(label: Int, value: () -> String?) { runCatching(value).getOrNull()?.let { add(Fact(context.getString(label), it)) } }
        fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)

        val manager = context.getSystemService(BatteryManager::class.java)
        val now = runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        fun battery(key: String) = now?.getIntExtra(key, 0) ?: 0
        val status = battery(BatteryManager.EXTRA_STATUS)
        val filling = status == BatteryManager.BATTERY_STATUS_CHARGING
        val volts = battery(BatteryManager.EXTRA_VOLTAGE)
        add(R.string.core_fact_battery) { battery(BatteryManager.EXTRA_SCALE).takeIf { it > 0 }?.let { "${battery(BatteryManager.EXTRA_LEVEL) * 100 / it}%" } }
        if (filling) add(R.string.core_fact_full_in) { (manager.computeChargeTimeRemaining() / 60_000).toInt().takeIf { it > 0 }?.let { minutes(context, it) } }
        if (filling || status == BatteryManager.BATTERY_STATUS_DISCHARGING) add(if (filling) R.string.core_fact_power_in else R.string.core_fact_power_out) {
            val current = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            StatusMonitor.chargeWatts(current, volts, StatusMonitor.isMicro(current)).takeIf { it > 0 }?.let(::watts)
        }
        add(R.string.core_fact_volts) { volts.takeIf { it > 0 }?.let { "%.2fV".format(it / 1000f) } }
        add(R.string.core_fact_heat) { battery(BatteryManager.EXTRA_TEMPERATURE).takeIf { it != 0 }?.let { "%.1f°C".format(it / 10f) } }
        add(R.string.core_fact_storage) {
            val disk = StatFs(Environment.getDataDirectory().path)
            // 앱이 쓸 수 있는 칸(StatFs)만 세면 전체가 256GB 가 아니라 230GB 로 나온다
            val all = runCatching { context.getSystemService(StorageStatsManager::class.java).getTotalBytes(StorageManager.UUID_DEFAULT) }.getOrDefault(disk.totalBytes)
            if (all > 0) "${size(disk.availableBytes)} / ${size(all)}" else null     // 이름이 이미 "빈 용량"이다
        }
        add(R.string.core_fact_ram) { ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.run { if (totalMem > 0) context.getString(R.string.core_fact_left, size(availMem), size(totalMem)) else null } }
        // 연결은 상태를 모으는 동안에만 맞다
        if (Hub.serviceOn) add(R.string.core_fact_link) { link(context) }
        add(R.string.core_fact_up) {
            val m = (SystemClock.elapsedRealtime() / 60_000).toInt()
            if (m < DAY) minutes(context, m) else context.getString(R.string.core_fact_days, m / DAY, m % DAY / 60)
        }
    }

    private fun link(context: Context) = Hub.state.run {
        when {
            link == Link.NONE -> context.getString(if (airplane) R.string.core_icon_airplane else R.string.side_say_offline)
            else -> listOfNotNull(
                "$carrier $netLabel".takeIf { link == Link.MOBILE }?.trim() ?: netLabel,
                if (signal > 0) context.getString(R.string.core_fact_signal, signal) else null, "VPN".takeIf { vpn },
            ).joinToString(" · ")
        }
    }

    private const val DAY = 24 * 60
}
