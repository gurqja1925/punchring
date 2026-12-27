package app.punchring.core

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import app.punchring.model.Hub
import app.punchring.model.LongPress
import app.punchring.model.Prefs
import app.punchring.model.Tap

/** 링을 누르거나 길게 눌렀을 때 하는 일 */
object Quick {
    fun run(context: Context, what: LongPress) {
        when (what) {
            LongPress.NONE, LongPress.NOTICES, LongPress.REDRAW -> {}   // 뒤의 둘은 RingOverlay 가 한다
            LongPress.TIMER -> TimerCenter.toggle(context)
            LongPress.TORCH -> torch(context)
            LongPress.APP -> openApp(context, Prefs(context).longPressApp)
        }
    }

    /** 짧게 누르기. TO_START 만 여기서 하고 나머지는 아무 일도 안 한다. 앞에 뜬 앱을 아는 [RingService] 를 받고, [ScrollService] 가 꺼져 있으면 아무 일도 안 한다. */
    fun run(service: AccessibilityService, what: Tap) { if (what == Tap.TO_START) (service as? RingService)?.toStart() }

    /** 카메라를 다른 앱이 쓰는 중이면 켤 수 없다. 그때는 아무 일도 하지 않는다. */
    private fun torch(context: Context) {
        runCatching {
            val camera = context.getSystemService(CameraManager::class.java)
            flashCamera(camera)?.let { camera.setTorchMode(it, !Hub.state.torch) }
        }
    }

    fun flashCamera(camera: CameraManager) =
        camera.cameraIdList.firstOrNull { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }

    fun openApp(context: Context, pkg: String) {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
