package app.punchring.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import app.punchring.R

/** 상단바 아이콘 숨기기. 시스템 설정 `icon_blacklist`(쉼표로 이은 이름들)만 고친다. */
object StatusIcons {
    /** [slot] 은 시스템이 부르는 이름, [label] 은 문자열 리소스 id */
    data class Icon(val slot: String, val label: Int, val hidden: Boolean)

    private const val KEY = "icon_blacklist"
    private val SLOTS = listOf(
        "clock" to R.string.core_icon_clock, "battery" to R.string.core_icon_battery, "wifi" to R.string.core_icon_wifi, "mobile" to R.string.core_icon_mobile,
        "airplane" to R.string.core_icon_airplane, "bluetooth" to R.string.core_icon_bluetooth, "volume" to R.string.core_icon_vibrate, "mute" to R.string.core_icon_mute,
        "zen" to R.string.core_icon_dnd, "alarm_clock" to R.string.core_icon_alarm, "vpn" to R.string.core_icon_vpn, "hotspot" to R.string.core_icon_hotspot,
        "location" to R.string.core_icon_location, "nfc" to R.string.core_icon_nfc, "cast" to R.string.core_icon_cast, "data_saver" to R.string.core_icon_data_saver,
    )
    /** 아무 값도 없을 때 시스템이 스스로 숨기는 것. 값을 쓰면 이 기본이 풀리므로 같이 적는다. */
    private val SYSTEM_DEFAULT = listOf("rotate", "headset")

    /** 손대기 전 값. 설정 파일에 섞이지 않게 따로 둔다 */
    private fun before(context: Context) = context.getSharedPreferences("status_icons", Context.MODE_PRIVATE)
    private fun now(context: Context): String? = Settings.Secure.getString(context.contentResolver, KEY)

    /** 컴퓨터에서 adb 로 권한을 주거나 [ShizukuGate] 로 받은 뒤에만 참이다 */
    fun allowed(context: Context) = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun list(context: Context): List<Icon> = split(now(context)).let { hidden -> SLOTS.map { (slot, label) -> Icon(slot, label, slot in hidden) } }

    fun setHidden(context: Context, slot: String, hidden: Boolean) {
        if (!allowed(context)) return
        val now = now(context)
        // 원래 값을 못 적었으면 고치지 않는다
        if (!before(context).contains("kept") && !before(context).edit().putBoolean("kept", true).putString("value", now).commit()) return
        Settings.Secure.putString(context.contentResolver, KEY, merge(now, slot, hidden))
    }

    /** 이 앱이 손대기 전 값으로 */
    fun restore(context: Context) {
        if (!allowed(context) || !before(context).contains("kept")) return
        if (Settings.Secure.putString(context.contentResolver, KEY, before(context).getString("value", null))) before(context).edit().clear().apply()
    }

    /** 다른 이름과 순서는 그대로 두고 [slot] 하나만 넣거나 뺀다. */
    fun merge(now: String?, slot: String, hidden: Boolean) = ((split(now) - slot) + if (hidden) listOf(slot) else emptyList()).joinToString(",")

    private fun split(value: String?) = value?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: SYSTEM_DEFAULT
}
