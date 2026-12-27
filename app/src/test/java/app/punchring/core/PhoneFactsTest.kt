package app.punchring.core

import android.app.ActivityManager
import android.content.Intent
import android.os.BatteryManager
import app.punchring.model.Hub
import app.punchring.model.Link
import app.punchring.model.RingState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class PhoneFactsTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val manager get() = shadowOf(app.getSystemService(BatteryManager::class.java))
    private fun read() = PhoneFacts.read(app).associate { it.label to it.value }
    private fun battery(status: Int, volts: Int, heat: Int) = app.sendStickyBroadcast(
        Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_LEVEL, 57).putExtra(BatteryManager.EXTRA_SCALE, 100)
            .putExtra(BatteryManager.EXTRA_STATUS, status).putExtra(BatteryManager.EXTRA_VOLTAGE, volts).putExtra(BatteryManager.EXTRA_TEMPERATURE, heat),
    )
    @After fun clear() { Hub.serviceOn = false; Hub.update { RingState() } }

    @Test fun leavesOutWhatItDoesNotKnow() {
        val facts = read()
        assertFalse(facts.keys.any { it in setOf("배터리", "배터리 전압", "배터리 온도", "충전 속도", "배터리 소모", "다 찰 때까지", "인터넷") })
        assertTrue(facts.values.none { it.isBlank() })
        battery(BatteryManager.BATTERY_STATUS_FULL, 0, 0)
        assertEquals(listOf("배터리"), read().keys.filter { "배터리" in it || "속도" in it })
    }

    @Test fun tellsPowerBothWays() {
        manager.setIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW, -500_000)
        battery(BatteryManager.BATTERY_STATUS_DISCHARGING, 4_000, 315)
        read().run { assertEquals("57%", get("배터리")); assertEquals("2.0W", get("배터리 소모")); assertEquals("4.00V", get("배터리 전압")); assertEquals("31.5°C", get("배터리 온도")); assertFalse("충전 속도" in this) }
        manager.setIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW, 3_000_000); manager.setChargeTimeRemaining(80 * 60_000L)
        battery(BatteryManager.BATTERY_STATUS_CHARGING, 4_000, 315)
        read().run { assertEquals("12W", get("충전 속도")); assertEquals("1시간 20분", get("다 찰 때까지")); assertFalse("배터리 소모" in this) }
    }

    @Test fun memoryUptimeAndLink() {
        shadowOf(app.getSystemService(ActivityManager::class.java)).setMemoryInfo(ActivityManager.MemoryInfo().apply { availMem = 4_200_000_000; totalMem = 11_800_000_000 })
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofHours(76))
        Hub.serviceOn = true; Hub.update { it.copy(link = Link.MOBILE, carrier = "SKT", netLabel = "5G", signal = 3, vpn = true) }
        read().run { assertEquals("4.2GB 비어 있음 / 12GB", get("램")!!.replace(" GB", "GB")); assertEquals("3일 4시간", get("켜진 지")); assertEquals("SKT 5G · 신호 3/4 · VPN", get("인터넷")) }
        Hub.update { it.copy(link = Link.WIFI, netLabel = "Wi-Fi", signal = 0, vpn = false) }; assertEquals("Wi-Fi", read()["인터넷"])
        Hub.update { it.copy(link = Link.NONE) }; assertEquals("끊김", read()["인터넷"])
    }
}
