package app.punchring.core

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.LruCache
import app.punchring.model.Hub
import app.punchring.model.Knob
import app.punchring.model.Live
import app.punchring.model.Prefs

/** 알림과 음악을 LiveCenter 로 넘긴다. 내용은 메모리에만 두고 저장·로그하지 않는다. */
class NoticeService : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private val known = HashMap<String, Boolean>()           // 이미 떠 있는 알림 → 쌓인 알림으로 세는가. "처음만 알림"의 갱신도 거른다
    private val closed = HashSet<String>()                   // 바에서 밀어 치운 전화·길 안내·진행 중인 일. 알림이 없어질 때까지 다시 안 띄운다
    private var recording: Pair<String, Live.Recording>? = null   // 화면 녹화 알림의 key
    private var players = emptyList<Player>()
    private val media get() = getSystemService(MediaSessionManager::class.java)
    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { watch(it.orEmpty()) }

    override fun onListenerConnected() {
        instance = this
        known.clear()
        closed.clear()
        runCatching { activeNotifications.forEach(::note) }
        count()
        readRunning()
        val me = ComponentName(this, NoticeService::class.java)
        // 붙자마자 허락이 거둬지면 SecurityException 이 난다
        runCatching {
            media.removeOnActiveSessionsChangedListener(sessionsChanged)
            media.addOnActiveSessionsChangedListener(sessionsChanged, me, handler)
            watch(media.getActiveSessions(me))
        }
    }

    override fun onListenerDisconnected() = release()
    override fun onDestroy() { release(); super.onDestroy() }

    private fun release() {
        if (instance !== this) return
        instance = null
        runCatching { media.removeOnActiveSessionsChangedListener(sessionsChanged) }
        watch(emptyList())
        LiveCenter.noticesGone()
        LiveCenter.running(emptyList())
        known.clear()
        count()
        recording = null
        LiveCenter.recording(null)
    }

    /** 접근성 서비스가 붙었을 때 지금 것을 다시 알린다. */
    fun refresh() { refreshMusic(); LiveCenter.recording(recording?.second); readRunning() }

    // ── 알림 ──

    /** 다른 앱이 이상한 값을 넣은 알림 하나로 앱(과 링)이 죽지 않게 한다. 내용이 섞일 수 있어 로그도 안 남긴다. */
    override fun onNotificationPosted(sbn: StatusBarNotification, ranking: RankingMap) { runCatching { posted(sbn, ranking) } }

    private fun posted(sbn: StatusBarNotification, ranking: RankingMap) {
        val again = note(sbn)
        count()
        if (!Hub.serviceOn) return
        val prefs = Prefs(this)
        val rank = Ranking()
        if (!ranking.getRanking(sbn.key, rank)) return
        val locked = locked()
        val item = runCatching { running(sbn, rank, locked) }.getOrNull()
        LiveCenter.running(sbn.key, item.takeIf { sbn.key !in closed })
        if (item != null && LiveCenter.shows(item, prefs)) return
        if (!prefs.bar || !prefs.barNotice || sbn.packageName == packageName || sbn.packageName in prefs.mutedApps) return
        if (!wanted(sbn.notification, again, rank.importance, rank.matchesInterruptionFilter())) return
        read(sbn, rank, locked)?.let(LiveCenter::notice)
    }

    /** 화면이 꺼지고 몇 초 뒤에야 잠기는 폰이 있어, 꺼져 있으면 잠긴 것으로 친다. */
    private fun locked() = !getSystemService(PowerManager::class.java).isInteractive || getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** 내용을 보여도 되나. 잠금 화면에 아예 안 나오게 한 알림이면 null */
    private fun open(n: Notification, rank: Ranking, locked: Boolean): Boolean? {
        val visibility = if (locked) onLock(n.visibility, rank.lockscreenVisibilityOverride) else n.visibility
        return if (locked && visibility == Notification.VISIBILITY_SECRET) null else !isPrivate(visibility, locked)
    }

    /** 가릴 것을 가려서 옮긴다. */
    private fun read(sbn: StatusBarNotification, rank: Ranking, locked: Boolean): Live.Notice? {
        val open = open(sbn.notification, rank, locked) ?: return null
        val app = app(sbn.packageName)
        return Live.Notice(
            id = sbn.key, pkg = sbn.packageName,
            appName = app?.name ?: sbn.packageName,
            icon = app?.icon,
            title = if (open) sbn.notification.words(Notification.EXTRA_TITLE) else "",
            text = if (open) sbn.notification.words(Notification.EXTRA_TEXT) else "",
            postedAt = sbn.postTime,
        )
    }

    /** 떠 있는 동안 계속 보일 전화·길 안내·진행 중인 일로 옮긴다. 그런 알림이 아니거나 지금 보이면 안 되면 null */
    private fun running(sbn: StatusBarNotification, rank: Ranking, locked: Boolean): Live? {
        val n = sbn.notification
        val pkg = sbn.packageName
        if (pkg == packageName || isRecording(pkg, n)) return null
        val call = OngoingRules.isCall(n)
        if (call && OngoingRules.incoming(n) && !rank.matchesInterruptionFilter()) return null
        // 삼성 녹음기·헬스는 지울 수 있게 깔려 FLAG_SYSTEM 이 없는 폰이 있다
        val system = pkg.startsWith("com.sec.") || pkg.startsWith("com.samsung.") || runCatching { packageManager.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0 }.getOrDefault(false)
        val kind = if (call) null else OngoingRules.kind(pkg, n, system, rank.importance) ?: return null
        val open = open(n, rank, locked) ?: return null
        val app = app(pkg)
        val old = Hub.live.firstOrNull { it.id == sbn.key }
        return if (kind == null) OngoingRules.call(this, sbn, app?.name ?: pkg, app?.icon, open, locked, old as? Live.Call)
        else OngoingRules.ongoing(this, sbn, kind, app?.name ?: pkg, app?.icon, open, locked, old as? Live.Ongoing)
    }

    /** 떠 있는 알림에서 전부 다시 읽는다. 풀린 동안 읽은 내용이 잠금 화면에 남지 않게 잠기거나 풀릴 때도 부른다. 못 읽으면 다 치운다. */
    fun readRunning() {
        if (!Hub.serviceOn) return
        val locked = locked()
        LiveCenter.running(runCatching {
            val ranks = currentRanking
            val rank = Ranking()
            activeNotifications.filter { it.key !in closed }.sortedBy { it.postTime }
                .mapNotNull { runCatching { if (ranks.getRanking(it.key, rank)) running(it, rank, locked) else null }.getOrNull() }
        }.getOrDefault(emptyList()))
    }

    fun close(key: String) { closed += key }

    /** 알림마다 다른 앱의 자원을 새로 열지 않게 둔다. [from] 은 깔린 자리라 앱을 업데이트하면 바뀐다. */
    private class App(val from: String?, val name: String, val icon: Drawable?)
    private val apps = LruCache<String, App>(16)

    private fun app(pkg: String): App? {
        val info = runCatching { packageManager.getApplicationInfo(pkg, 0) }.getOrNull() ?: return null
        return apps[pkg]?.takeIf { it.from == info.sourceDir }
            ?: App(info.sourceDir, packageManager.getApplicationLabel(info).toString(), packageManager.getApplicationIcon(info)).also { apps.put(pkg, it) }
    }

    /** 언어·화면 배율·테마가 바뀌면 이름과 그림도 바뀐다. */
    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); apps.evictAll() }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        known -= sbn.key
        closed -= sbn.key
        count()
        if (recording?.first == sbn.key) { recording = null; LiveCenter.recording(null) }
        LiveCenter.noticeGone(sbn.key)      // 전화·진행 중인 일도 id 가 같아 함께 빠진다
    }

    /** 떠 있는 알림으로 적고, 전부터 떠 있었는지 돌려준다. */
    private fun note(sbn: StatusBarNotification): Boolean {
        val on = isRecording(sbn.packageName, sbn.notification)
        if (on && recording == null) {
            val ago = (System.currentTimeMillis() - sbn.postTime).coerceAtLeast(0)
            recording = sbn.key to Live.Recording(startedAt = SystemClock.elapsedRealtime() - ago)
            LiveCenter.recording(recording?.second)
        } else if (!on && recording?.first == sbn.key) { recording = null; LiveCenter.recording(null) }   // 같은 알림이 "저장했습니다"로 바뀜
        return known.put(sbn.key, stacked(sbn)) != null
    }

    private fun count() = Hub.update { it.copy(noticeCount = known.values.count { counted -> counted }) }
    private fun stacked(sbn: StatusBarNotification) = sbn.packageName != packageName && stacks(sbn.notification)

    /** 알림창에 쌓인 알림, 새것부터 */
    fun notices(): List<Live.Notice> = runCatching {
        val ranks = currentRanking
        val rank = Ranking()
        val locked = locked()
        activeNotifications.filter(::stacked).sortedByDescending { it.postTime }.mapNotNull { if (ranks.getRanking(it.key, rank)) read(it, rank, locked) else null }
    }.getOrDefault(emptyList())

    private fun active(key: String) = runCatching { getActiveNotifications(arrayOf(key)) }.getOrNull()?.firstOrNull()

    fun openNotice(key: String): Boolean {
        val sbn = active(key) ?: return false
        if (!launch(sbn.notification.run { contentIntent ?: fullScreenIntent })) return false
        if (sbn.notification.flags and Notification.FLAG_AUTO_CANCEL != 0) remove(key)
        return true
    }

    /** 알림창에서 지운다. 진행 중이거나 못 지우게 해 둔 알림은 둔다. 묶음에 하나 남은 것이면 빈 제목이 남지 않게 묶음 제목도 지운다. */
    fun clear(key: String) {
        val all = runCatching { activeNotifications }.getOrNull() ?: return
        val sbn = all.firstOrNull { it.key == key }?.takeIf { it.isClearable } ?: return
        remove(key)
        all.filter { it.groupKey == sbn.groupKey && it.key != key }.singleOrNull()
            ?.takeIf { it.isClearable && it.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 }?.let { remove(it.key) }
    }

    fun press(item: Live, button: Int) { runCatching { launch(active(item.id)?.let { OngoingRules.find(item, button, it.notification, locked()) }) } }

    /** 알림 접근이 막 거둬졌으면 SecurityException 이 난다 */
    private fun remove(key: String) { runCatching { cancelNotification(key) } }

    private fun launch(intent: PendingIntent?): Boolean {
        val options = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= 34)
            options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        return intent != null && runCatching { intent.send(this, 0, null, null, null, null, options.toBundle()) }.isSuccess
    }

    // ── 음악 ──

    /** 정보를 들고 있어서 재생 상태만 바뀔 때 그림을 다시 받지 않는다. */
    private inner class Player(val controller: MediaController) : MediaController.Callback() {
        var meta: MediaMetadata? = controller.metadata
        var state: PlaybackState? = controller.playbackState
        val playing get() = state?.state == PlaybackState.STATE_PLAYING || state?.state == PlaybackState.STATE_BUFFERING

        /** 섞기·반복은 기본 API 에 없어, 앱이 따로 내놓은 단추에서 이름으로 찾는다. */
        fun action(what: Regex) = state?.customActions?.firstOrNull { what.containsMatchIn(it.action) || what.containsMatchIn(it.name) }

        override fun onMetadataChanged(m: MediaMetadata?) { meta = m; refreshMusic() }
        override fun onPlaybackStateChanged(s: PlaybackState?) { state = s; refreshMusic() }
    }

    private fun watch(now: List<MediaController>) {
        val old = players
        players = now.map { c -> old.firstOrNull { it.controller.sessionToken == c.sessionToken } ?: Player(c).also { c.registerCallback(it, handler) } }
        (old - players.toSet()).forEach { it.controller.unregisterCallback(it) }
        refreshMusic()
    }

    /** 재생 중인 것이 먼저, 없으면 가장 최근 것 */
    private fun player() = players.firstOrNull { it.playing } ?: players.firstOrNull()

    fun refreshMusic() = LiveCenter.music(player()?.let(::music))

    private fun music(p: Player): Live.Music? {
        val meta = p.meta ?: return null
        val title = meta.first(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        if (title.isBlank()) return null
        return Live.Music(
            id = LiveQueue.MUSIC, pkg = p.controller.packageName, title = title,
            artist = meta.first(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            art = ART.firstNotNullOfOrNull { meta.getBitmap(it) }, playing = p.playing,
            positionMs = p.state?.position?.coerceAtLeast(0) ?: 0,
            durationMs = meta.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0),
            updatedAt = p.state?.lastPositionUpdateTime?.takeIf { it > 0 } ?: SystemClock.elapsedRealtime(),
            shuffle = knob(p.action(SHUFFLE)), repeat = knob(p.action(REPEAT)),
        )
    }

    private fun MediaMetadata.first(vararg keys: String) =
        keys.firstNotNullOfOrNull { k -> getText(k)?.toString()?.takeIf { it.isNotBlank() } }.orEmpty()

    fun player(command: MediaController.TransportControls.(playing: Boolean) -> Unit) {
        player()?.let { it.controller.transportControls.command(it.playing) }
    }

    fun press(what: Regex) { player()?.let { p -> p.action(what)?.let { p.controller.transportControls.sendCustomAction(it, it.extras) } } }

    fun openPlayer() = launch(player()?.controller?.sessionActivity)

    companion object {
        var instance: NoticeService? = null
            private set

        private val ART = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        private const val SKIP_FLAGS = Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_GROUP_SUMMARY

        /** 바에 띄울 새 알림인가. 내려받기처럼 진행 막대가 있는 것도 뺀다. */
        fun wanted(n: Notification, again: Boolean, importance: Int, passesDnd: Boolean) =
            passesDnd && importance >= NotificationManager.IMPORTANCE_DEFAULT && stacks(n) &&
                !(again && n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0) && n.extras.getInt(Notification.EXTRA_PROGRESS_MAX) == 0

        /** 쌓인 알림으로 세는가. 진행 중인 것, 묶음 제목, 음악은 아니다. */
        fun stacks(n: Notification) = n.flags and SKIP_FLAGS == 0 && !n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)

        /** 폰에 들어 있는 녹화 앱. 따로 까는 녹화 앱은 안 찍을 때도 알림을 띄워 두어 뺀다. */
        private val RECORDERS = setOf(
            "com.samsung.android.app.smartcapture", "com.samsung.android.app.screenrecorder", "com.miui.screenrecorder",
            "com.oplus.screenrecorder", "com.coloros.screenrecorder", "com.oneplus.screenrecord",
        )
        fun isRecording(pkg: String, n: Notification) = n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0 &&
            (pkg in RECORDERS || pkg == "com.android.systemui" && "screen_record" in n.channelId.orEmpty())

        val SHUFFLE = Regex("shuffle|셔플|섞", RegexOption.IGNORE_CASE)
        val REPEAT = Regex("repeat|반복", RegexOption.IGNORE_CASE)
        private val TURNS_ON = Regex("turn.*on$|enable|켜기", RegexOption.IGNORE_CASE)
        private val TURNS_OFF = Regex("turn.*off$|disable|끄기", RegexOption.IGNORE_CASE)
        private val ONE = Regex("(?<![a-z])one(?![a-z])", RegexOption.IGNORE_CASE)

        /** 단추 이름이 "켜기"면 지금은 꺼진 것이다. "한 곡 반복 켜기"는 전체 반복 중일 수 있고, 켜고 끄는 말이 없으면 알 수 없다. */
        fun knob(button: PlaybackState.CustomAction?): Knob {
            for (name in listOf(button?.action ?: return Knob.NONE, "${button.name}")) when {
                TURNS_OFF.containsMatchIn(name) -> return Knob.ON
                TURNS_ON.containsMatchIn(name) && !ONE.containsMatchIn(name) -> return Knob.OFF
            }
            return Knob.UNKNOWN
        }

        /** 잠금 화면에서의 공개 범위. 앱과 사용자(채널·잠금 화면 설정) 중 더 가리는 쪽이다. 값은 SECRET < PRIVATE < PUBLIC. */
        fun onLock(visibility: Int, override: Int) = if (override == Ranking.VISIBILITY_NO_OVERRIDE) visibility else minOf(visibility, override)

        /** 앱이 따로 정하지 않은 알림은 모두 PRIVATE 이다. 그래서 PRIVATE 은 잠겼을 때만, SECRET 은 늘 가린다. */
        fun isPrivate(visibility: Int, locked: Boolean) =
            visibility == Notification.VISIBILITY_SECRET || locked && visibility != Notification.VISIBILITY_PUBLIC
    }
}
