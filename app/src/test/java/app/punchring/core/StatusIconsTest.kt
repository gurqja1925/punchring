package app.punchring.core

import android.Manifest
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class StatusIconsTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private var value: String?
        get() = Settings.Secure.getString(app.contentResolver, "icon_blacklist")
        set(v) { Settings.Secure.putString(app.contentResolver, "icon_blacklist", v) }
    private fun hidden() = StatusIcons.list(app).filter { it.hidden }.map { it.slot }

    @Test fun merge() {
        assertEquals("모르는 이름과 순서는 그대로", "ims_volte,rotate,wifi", StatusIcons.merge("ims_volte, rotate", "wifi", true))
        assertEquals("ims_volte,rotate", StatusIcons.merge("ims_volte,wifi,rotate", "wifi", false))
        assertEquals("두 번 숨겨도 하나", "wifi", StatusIcons.merge("wifi", "wifi", true))
        assertEquals("값이 없으면 시스템이 숨기던 것도 적는다", "rotate,headset,nfc", StatusIcons.merge(null, "nfc", true))
        assertEquals("", StatusIcons.merge("", "nfc", false))
    }

    @Test fun hideAndRestore() {
        StatusIcons.setHidden(app, "wifi", true); StatusIcons.restore(app)
        assertFalse(StatusIcons.allowed(app)); assertNull("권한이 없으면 그대로", value)
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        for (before in listOf(null, "volte,nfc")) {
            value = before
            StatusIcons.setHidden(app, "wifi", true); StatusIcons.setHidden(app, "nfc", true); StatusIcons.setHidden(app, "wifi", false)
            assertEquals(listOf("nfc"), hidden())
            StatusIcons.restore(app)
            assertEquals(before, value)
            value = "zen"; StatusIcons.restore(app)
            assertEquals("되돌린 뒤에는 남의 값을 건드리지 않는다", "zen", value)
        }
        assertTrue(StatusIcons.list(app).size > 10)
    }
}
