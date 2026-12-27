package app.punchring.core

import android.Manifest
import android.app.Activity
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import app.punchring.core.ShizukuGate.State
import moe.shizuku.server.IShizukuApplication
import moe.shizuku.server.IShizukuService
import moe.shizuku.server.IShizukuServiceConnection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class ShizukuGateTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val activity = Robolectric.buildActivity(Activity::class.java).get()
    private val answers = ArrayList<Boolean>()
    private fun idle(ms: Long = 1) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    private fun settle() = repeat(20) { Thread.sleep(10); idle() }        // 권한을 주는 스레드를 기다린다
    private fun ask() { ShizukuGate.request(activity) { answers += it }; idle() }
    private fun install() = shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "moe.shizuku.privileged.api" })

    /** Shizuku 앱 흉내. 시험이 답을 고른다 */
    private inner class Server(var allowed: Boolean = false) {
        var client: IShizukuApplication? = null
        var asked = 0; var bound: IShizukuServiceConnection? = null; var removed = 0; var never = false
        val binder = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code != 18) return super.onTransact(code, data, reply, flags)          // attachApplication
                data.enforceInterface("moe.shizuku.server.IShizukuService")
                client = IShizukuApplication.Stub.asInterface(data.readStrongBinder())
                client!!.bindApplication(Bundle().apply { putInt(ShizukuApiConstants.BIND_APPLICATION_SERVER_VERSION, 13); putInt(ShizukuApiConstants.BIND_APPLICATION_SERVER_PATCH_VERSION, 5); putBoolean(ShizukuApiConstants.BIND_APPLICATION_PERMISSION_GRANTED, allowed) })
                reply!!.writeNoException(); return true
            }
        }.apply {
            attachInterface(Proxy.newProxyInstance(javaClass.classLoader, arrayOf(IShizukuService::class.java)) { _, m, args ->
                when (m.name) {
                    "asBinder" -> this
                    "checkSelfPermission" -> allowed
                    "shouldShowRequestPermissionRationale" -> never
                    "requestPermission" -> { asked++; null }
                    "addUserService" -> { bound = args[0] as IShizukuServiceConnection; 0 }
                    "removeUserService" -> { removed++; 0 }
                    else -> error(m.name)
                }
            } as IShizukuService, "moe.shizuku.server.IShizukuService")
        }
        fun start() = apply { Shizuku.onBinderReceived(binder, app.packageName); idle() }
        fun answer(ok: Boolean) { allowed = ok; client!!.dispatchRequestPermissionResult(0, Bundle().apply { putBoolean(ShizukuApiConstants.REQUEST_PERMISSION_REPLY_ALLOWED, ok) }); idle() }
        /** 권한을 주는 서비스가 떴다 */
        fun connect(grants: Boolean): Unit = bound!!.connected(object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean { if (grants) shadowOf(app).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS); return true }
        }).also { settle() }
    }
    private fun die() { Shizuku.onBinderReceived(null, null); idle() }

    @After fun reset() { die(); idle(70_000); ShizukuGate.onChange = null; ReflectionHelpers.setStaticField(Shizuku::class.java, "permissionGranted", false); ReflectionHelpers.setStaticField(Shizuku::class.java, "shouldShowRequestPermissionRationale", false) }

    @Test fun states() {
        assertEquals(State.NONE, ShizukuGate.state(app)); ask(); assertEquals(listOf(false), answers)
        install(); assertEquals(State.STOPPED, ShizukuGate.state(app)); ask(); assertEquals(listOf(false, false), answers)
        var changes = 0; ShizukuGate.onChange = { changes++ }
        val server = Server().start(); assertEquals(State.ASK, ShizukuGate.state(app)); assertEquals("이어지면 알린다", 1, changes)
        server.allowed = true; assertEquals(State.READY, ShizukuGate.state(app))
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS); assertEquals(State.DONE, ShizukuGate.state(app))
        ask(); assertEquals(listOf(false, false, true), answers); assertEquals(0, server.asked)
        die(); assertEquals(2, changes)
    }

    @Test fun asksThenGrantsThenLetsGo() {
        install(); val server = Server().start()
        ask(); ask(); assertEquals("두 번 눌러도 한 번만 묻는다", 1, server.asked)
        server.answer(true); assertEquals(emptyList<Boolean>(), answers)
        server.connect(grants = true)
        assertEquals(listOf(true, true), answers); assertEquals("서비스를 끝낸다", 1, server.removed)
        server.bound!!.died(); idle(70_000); die(); assertEquals("서비스가 죽었다고 뒤늦게 알려 와도 한 번만", 2, answers.size)
    }

    @Test fun everyWayItFailsAnswersOnce() {
        install(); val server = Server().start()
        fun fails(why: String, what: () -> Unit) { answers.clear(); server.bound = null; ask(); what(); idle(70_000); assertEquals(why, listOf(false), answers) }
        fails("거절") { server.answer(false) }
        fails("답이 없다") { idle(60_100) }
        fails("묻는 사이에 꺼졌다") { die(); server.start() }
        server.never = true; val asked = server.asked
        fails("다시 묻지 않기") {}; assertEquals(asked, server.asked)
        server.never = false; server.allowed = true
        fails("서비스가 안 뜬다") { idle(20_100) }
        fails("명령이 안 먹혔다") { server.connect(grants = false) }
        fails("도중에 꺼졌다") { die(); server.start() }
        assertFalse(StatusIcons.allowed(app))
    }

    /** 돌리는 명령은 이 한 줄이고, 그 권한은 매니페스트에 있어야 줄 수 있다. 라이브러리가 인터넷 권한을 끌고 오지 않는지도 본다 */
    @Test fun commandAndManifest() {
        assertEquals(listOf("/system/bin/pm", "grant", app.packageName, Manifest.permission.WRITE_SECURE_SETTINGS), GrantService.COMMAND)
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList()
        assertTrue(Manifest.permission.WRITE_SECURE_SETTINGS in asked); assertFalse(Manifest.permission.INTERNET in asked)
        assertTrue("Shizuku 가 이름으로 찾아 빈 생성자로 만든다", Class.forName(GrantService::class.java.name).getConstructor().newInstance() is IBinder)
    }
}
