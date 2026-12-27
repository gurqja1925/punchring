package app.punchring.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.text.format.DateFormat
import app.punchring.R
import app.punchring.model.Inside
import app.punchring.model.Link
import app.punchring.model.Mount
import app.punchring.model.Prefs
import app.punchring.model.Ringer
import app.punchring.model.RingState
import app.punchring.model.SideItem
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import kotlin.math.abs

/** 링 옆 한쪽: 아이콘들과 그 뒤의 짧은 글. [link] 는 세기까지 그리는 연결 아이콘 */
data class SideLabel(val text: String = "", val icons: List<Int> = emptyList(), val link: Link = Link.NONE, val level: Int = 0) {
    val isEmpty get() = text.isEmpty() && icons.isEmpty() && link == Link.NONE
}

/** 왼쪽·오른쪽·아래에 실제로 그리는 것. 상단바 끝에서는 화면 안쪽 자리만 쓰고, 시각이 링 바로 옆이다. 배터리 숫자가 링 안에 있으면 옆에는 또 쓰지 않는다 */
fun sideRows(p: Prefs): List<List<SideItem>> {
    val once = if (p.inside == Inside.BATTERY) setOf(SideItem.CLOCK, SideItem.BATTERY) else setOf(SideItem.CLOCK)
    fun inward(items: List<SideItem>) = listOf(SideItem.CLOCK) + (items - once)
    return when (p.mount) {
        Mount.CAMERA -> listOf(p.leftItems, p.rightItems, p.belowItems)
        Mount.BAR_START -> listOf(emptyList(), inward(p.rightItems), p.belowItems)
        Mount.BAR_END -> listOf(inward(p.leftItems), emptyList(), p.belowItems)
    }
}

/** 링 옆에 쓸 것. 보여 줄 것이 없으면 빈 것 */
fun sideLabel(c: Context, item: SideItem, s: RingState, p: Prefs, now: Long = System.currentTimeMillis()): SideLabel = when (item) {
    SideItem.NOTICE_COUNT -> if (s.noticeCount > 0) SideLabel(if (s.noticeCount > 99) "99+" else "${s.noticeCount}", listOf(R.drawable.ic_notice)) else SideLabel()
    // 시각과 헷갈리지 않게 타이머 그림을 앞에 둔다
    SideItem.TIMER_LEFT -> s.timer?.let { SideLabel(clock(it.left(SystemClock.elapsedRealtime()) + if (it.ringing) 0 else 999), listOf(if (it.pausedLeft != null) R.drawable.ic_pause else R.drawable.ic_timer)) } ?: SideLabel()
    SideItem.CONNECTION_ICON -> when {
        s.link != Link.NONE -> SideLabel(link = s.link, level = s.signal)
        s.airplane -> SideLabel(icons = listOf(R.drawable.ic_airplane))
        else -> SideLabel(icons = listOf(R.drawable.ic_ring_offline))
    }
    SideItem.STATUS_ICONS -> SideLabel(icons = listOfNotNull(
        R.drawable.ic_airplane.takeIf { s.airplane },
        R.drawable.ic_dnd.takeIf { s.dnd },
        when (s.ringer) { Ringer.NORMAL -> null; Ringer.VIBRATE -> R.drawable.ic_vibrate; Ringer.SILENT -> R.drawable.ic_silent },
        R.drawable.ic_ring_alarm.takeIf { s.nextAlarmAt - now in 1..DAY_MS },
        R.drawable.ic_bluetooth.takeIf { s.btAudio },
        R.drawable.ic_ring_vpn.takeIf { s.vpn },
        R.drawable.ic_torch.takeIf { s.torch },
        R.drawable.ic_power_save.takeIf { s.powerSave },
        R.drawable.ic_ring_data_saver.takeIf { s.dataSaver },
    ))
    else -> SideLabel(sideText(c, item, s, p, now))
}

/** 상단바에 놓은 링의 가운데. 카메라 둘레의 링이거나 비워 두면 없다 */
fun insideLabel(c: Context, s: RingState, p: Prefs): SideLabel? = if (p.mount == Mount.CAMERA) null else when (p.inside) {
    Inside.NONE -> null
    Inside.BATTERY -> SideLabel("${s.battery}")
    Inside.LINK -> sideLabel(c, SideItem.CONNECTION_ICON, s, p)
}

private fun sideText(c: Context, item: SideItem, s: RingState, p: Prefs, now: Long): String = when (item) {
    SideItem.EMPTY, SideItem.NOTICE_COUNT, SideItem.TIMER_LEFT, SideItem.CONNECTION_ICON, SideItem.STATUS_ICONS -> ""
    SideItem.CLOCK -> hourMinute(c, now)
    SideItem.DATE -> format(c, "M/d", now)
    SideItem.WEEKDAY -> format(c, "EEEE", now)
    SideItem.FULL_DATE -> format(c, c.getString(R.string.side_full_date_pattern), now)
    SideItem.BATTERY -> "${s.battery}%"
    SideItem.CONNECTION -> if (s.airplane && s.netLabel.isEmpty()) c.getString(R.string.side_say_airplane) else s.netLabel.ifEmpty { c.getString(R.string.side_say_offline) }
    SideItem.CARRIER -> s.carrier
    SideItem.VPN -> if (s.vpn) "VPN" else ""
    SideItem.SOUND -> c.getString(if (s.dnd) R.string.side_say_dnd else when (s.ringer) { Ringer.NORMAL -> R.string.side_say_normal; Ringer.VIBRATE -> R.string.side_say_vibrate; Ringer.SILENT -> R.string.side_say_silent })
    SideItem.ALARM -> if (s.nextAlarmAt > now) hourMinute(c, s.nextAlarmAt) else ""
    // 이름이 길면 뒤가 잘리므로 숫자를 앞에 둔다
    SideItem.DAYS_LEFT -> if (p.dayDate == 0) "" else "${daysLeft(c, p.dayDate - Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay().toInt())} ${p.dayName}".trim()
    SideItem.MY_TEXT -> p.myText.replace(Regex("\\s+"), " ").trim()
    SideItem.HEAT -> if (s.tempC > 0) "%.0f°".format(s.tempC) else ""
    SideItem.DATA_SPEED -> speed(s.bytesPerSec)
    SideItem.MEMORY -> {
        val m = ActivityManager.MemoryInfo().also { c.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        if (m.totalMem > 0) c.getString(R.string.side_say_memory, (m.totalMem - m.availMem) * 100 / m.totalMem) else ""
    }
    SideItem.FREE_SPACE -> StatFs(Environment.getDataDirectory().path).let { "${it.availableBytes / 1_000_000_000}GB" }
    SideItem.CHARGE_SPEED -> if (s.charging && s.chargeWatts > 0) watts(s.chargeWatts) else ""
    SideItem.FULL_IN -> if (s.charging && s.minutesToFull > 0) minutes(c, s.minutesToFull) else ""
}

private fun daysLeft(c: Context, days: Int) = if (days == 0) c.getString(R.string.side_days_today) else c.getString(if (days > 0) R.string.side_days_before else R.string.side_days_after, abs(days))

fun watts(w: Float) = if (w < 10) "%.1fW".format(w) else "%.0fW".format(w)
fun minutes(c: Context, m: Int): String = if (m < 60) c.getString(R.string.minutes_m, m) else if (m % 60 == 0) c.getString(R.string.minutes_h, m / 60) else c.getString(R.string.minutes_hm, m / 60, m % 60)

fun speed(b: Long) = when {
    b < 1000 -> "0K/s"
    b < 1_000_000 -> "${b / 1000}K/s"
    else -> "%.1fM/s".format(b / 1_000_000f)
}

private const val DAY_MS = 86_400_000L
private fun hourMinute(c: Context, t: Long) = format(c, if (DateFormat.is24HourFormat(c)) "H:mm" else "h:mm", t)
private fun format(c: Context, pattern: String, t: Long) = SimpleDateFormat(pattern, c.resources.configuration.locales[0]).format(Date(t))
