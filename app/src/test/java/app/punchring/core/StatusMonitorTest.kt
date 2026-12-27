package app.punchring.core

import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import app.punchring.model.Blip.Mode
import app.punchring.model.RingState
import app.punchring.model.Ringer
import org.junit.Assert.assertEquals
import org.junit.Test

class StatusMonitorTest {
    @Test fun chargeWatts() {
        assertEquals("삼성은 mA", 8.8f, StatusMonitor.chargeWatts(2000, 4400, false), 0.01f)
        assertEquals("보통은 µA", 8.8f, StatusMonitor.chargeWatts(2_000_000, 4400, true), 0.01f)
        assertEquals("부호가 반대인 폰", 8.8f, StatusMonitor.chargeWatts(-2000, 4400, false), 0.01f)
        assertEquals("지원 안 함", 0f, StatusMonitor.chargeWatts(Int.MIN_VALUE, 4400, false), 0f)
        assertEquals("다 차 갈 때의 5mA 는 0W", 0f, StatusMonitor.chargeWatts(5000, 4400, true), 0f)
    }

    @Test fun mobileName() {
        assertEquals("LTE", StatusMonitor.mobileName(TelephonyManager.NETWORK_TYPE_LTE, TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA))
        assertEquals("5G", StatusMonitor.mobileName(TelephonyManager.NETWORK_TYPE_LTE, TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA))
        assertEquals("5G", StatusMonitor.mobileName(TelephonyManager.NETWORK_TYPE_NR, 0))
        assertEquals("모르면 빈 글", "", StatusMonitor.mobileName(TelephonyManager.NETWORK_TYPE_UNKNOWN, 0))
    }

    @Test fun modeBlips() {
        val s = RingState()
        fun blips(a: RingState, b: RingState) = StatusMonitor.modeBlips(a, b)
        assertEquals(emptyList<Mode>(), blips(s, s.copy(battery = 3, micInUse = true)))
        assertEquals(listOf(Mode(Mode.Kind.VIBRATE, true)), blips(s, s.copy(ringer = Ringer.VIBRATE)))
        assertEquals(listOf(Mode(Mode.Kind.SOUND, true)), blips(s.copy(ringer = Ringer.SILENT), s))
        val dnd = s.copy(dnd = true, ringer = Ringer.SILENT)
        assertEquals(listOf(Mode(Mode.Kind.DND, true)), blips(s, dnd))
        assertEquals(listOf(Mode(Mode.Kind.DND, false)), blips(dnd, s))
        assertEquals(emptyList<Mode>(), blips(s.copy(dnd = true), dnd))
        assertEquals(listOf(Mode(Mode.Kind.AIRPLANE, true), Mode(Mode.Kind.BLUETOOTH, false)), blips(s.copy(btAudio = true), s.copy(airplane = true)))
    }
}
