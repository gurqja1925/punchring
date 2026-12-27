package app.punchring.core

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.util.Log
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * 컴퓨터 없이 Shizuku 앱으로 WRITE_SECURE_SETTINGS 를 한 번 받는 곳. 받고 나면 바로 끊고 다시 쓰지 않는다. 메인 스레드에서만.
 * https://github.com/RikkaApps/Shizuku-API 의 UserService 를 쓴다.
 */
object ShizukuGate {
    /** NONE 안 깔림, STOPPED 깔렸지만 안 켜짐, ASK 켜졌고 우리 앱을 허락하기 전, READY 허락받아 권한만 받으면 됨, DONE 권한이 이미 있음 */
    enum class State { NONE, STOPPED, ASK, READY, DONE }

    private const val ASK_MS = 60_000L           // 사람이 고르는 시간
    private const val GRANT_MS = 20_000L
    private val main = Handler(Looper.getMainLooper())
    private var job: Job? = null

    /** Shizuku 가 이어지거나 끊기면 부른다. 앱을 막 열었을 때는 조금 늦게 이어지므로 화면이 떠 있는 동안 넣어 두고, 사라질 때 null 로 비운다. */
    var onChange: (() -> Unit)? = null

    init {
        Shizuku.addBinderReceivedListener({ onChange?.invoke() }, main)
        Shizuku.addBinderDeadListener({ onChange?.invoke() }, main)
    }

    fun state(context: Context): State = when {
        StatusIcons.allowed(context) -> State.DONE
        !Shizuku.pingBinder() || Shizuku.isPreV11() -> if (installed(context)) State.STOPPED else State.NONE
        // 묻는 사이에 꺼질 수 있다
        runCatching { Shizuku.checkSelfPermission() }.getOrNull() == PackageManager.PERMISSION_GRANTED -> State.READY
        else -> State.ASK
    }

    private fun installed(context: Context) = runCatching { context.packageManager.getPackageInfo(ShizukuProvider.MANAGER_APPLICATION_ID, 0) }.isSuccess

    /** ASK 면 허락을 묻고 이어서, READY 면 바로 권한을 받는다. [done] 은 메인 스레드에서 한 번: 권한이 생겼으면 true. 화면이 닫힌 뒤에 올 수도 있다 */
    fun request(activity: Activity, done: (Boolean) -> Unit) {
        val now = job ?: Job(activity.applicationContext).also { job = it; main.post(it::start) }
        now.waiting += done
    }

    /** 한 번의 부탁. 거절·끊김·시간 초과를 포함해 어떻게 끝나든 [end] 로 간다. */
    private class Job(private val context: Context) : ServiceConnection, Shizuku.OnRequestPermissionResultListener, Shizuku.OnBinderDeadListener {
        val waiting = ArrayList<(Boolean) -> Unit>()
        private val service = Shizuku.UserServiceArgs(ComponentName(context, GrantService::class.java)).processNameSuffix("grant").daemon(false)
        private val late = Runnable { end() }

        fun start() = attempt {
            Shizuku.addBinderDeadListener(this, main)
            Shizuku.addRequestPermissionResultListener(this, main)
            when (state(context)) {
                State.READY -> bind()
                // 전에 "다시 묻지 않기"로 거절했으면 물어도 창이 안 뜬다
                State.ASK -> if (Shizuku.shouldShowRequestPermissionRationale()) end() else { main.postDelayed(late, ASK_MS); Shizuku.requestPermission(0) }
                else -> end()
            }
        }

        private fun bind() {
            main.removeCallbacks(late)
            main.postDelayed(late, GRANT_MS)
            Shizuku.bindUserService(service, this)
        }

        override fun onRequestPermissionResult(code: Int, result: Int) { if (job === this) attempt { if (result == PackageManager.PERMISSION_GRANTED) bind() else end() } }

        override fun onServiceConnected(name: ComponentName?, binder: IBinder) {
            if (job !== this) return
            thread(name = "grant") {             // 권한을 줄 때까지 1초쯤 걸린다
                runCatching { GrantService.call(binder) }.onFailure { Log.w("PunchRing", "grant", it) }
                main.post(late)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) = end()
        override fun onBinderDead() = end()

        private inline fun attempt(what: () -> Unit) { runCatching(what).onFailure { Log.w("PunchRing", "shizuku", it); end() } }

        private fun end() {
            if (job !== this) return
            job = null
            main.removeCallbacks(late)
            Shizuku.removeBinderDeadListener(this)
            Shizuku.removeRequestPermissionResultListener(this)
            runCatching { Shizuku.unbindUserService(service, this, true) }      // GrantService 를 끝낸다. 안 떠 있으면 아무 일도 없다
            val ok = StatusIcons.allowed(context)
            waiting.forEach { it(ok) }
        }
    }
}

/**
 * Shizuku 가 adb 와 같은 신분의 다른 프로세스에서 이름으로 찾아 만든다(그래서 매니페스트에 없다). 하는 일은 [COMMAND] 한 줄뿐이고 밖에서 받는 값은 없다.
 * 지금은 R8 을 안 쓴다. 켜게 되면 이 클래스와 빈 생성자를 지키는 규칙이 있어야 한다.
 */
class GrantService : Binder() {
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean = when (code) {
        GRANT -> {
            val process = ProcessBuilder(COMMAND).redirectErrorStream(true).start()
            if (!process.waitFor(10, TimeUnit.SECONDS)) process.destroy()
            true
        }
        DESTROY -> exitProcess(0)
        else -> super.onTransact(code, data, reply, flags)
    }

    companion object {
        val COMMAND = listOf("/system/bin/pm", "grant", "app.punchring", "android.permission.WRITE_SECURE_SETTINGS")
        private const val GRANT = FIRST_CALL_TRANSACTION
        private const val DESTROY = 16777115     // Shizuku 가 끝내라고 보내는 번호

        /** 끝날 때까지 기다린다. 됐는지는 부른 쪽이 권한을 다시 보고 안다. */
        fun call(service: IBinder) {
            val data = Parcel.obtain(); val reply = Parcel.obtain()
            try { service.transact(GRANT, data, reply, 0) } finally { data.recycle(); reply.recycle() }
        }
    }
}
