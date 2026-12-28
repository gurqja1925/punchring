package app.punchring.core

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import app.punchring.model.Live
import app.punchring.model.Live.Ongoing.Kind
import app.punchring.model.LiveButton
import kotlin.math.abs

/** 다른 앱이 넣은 값이라 형이 다르거나 풀다가 실패할 수 있다. */
@Suppress("DEPRECATION")
private fun Notification.any(key: String): Any? = runCatching { extras.get(key) }.getOrNull()

/** 앞에서부터 처음으로 비지 않은 글 */
internal fun Notification.words(vararg keys: String) =
    keys.firstNotNullOfOrNull { key -> (any(key) as? CharSequence)?.toString()?.take(5_000)?.takeIf { it.isNotBlank() } }.orEmpty()

/** 떠 있는 동안 바에 계속 보일 알림(전화·길 안내·배달·내려받기)을 알아보고 옮긴다. 내용은 저장·로그하지 않는다. */
object OngoingRules {
    private const val RUNNING = Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE
    private const val CALL_STYLE = "android.app.Notification\$CallStyle"

    // 안드로이드 16 의 이름. compileSdk 35 에는 없다
    private const val PROMOTED = 0x00040000
    private const val PROGRESS_STYLE = "android.app.Notification\$ProgressStyle"
    private const val SHORT_TEXT = "android.shortCriticalText"
    private const val SAMSUNG = "android.ongoingActivityNoti."

    /** 길 안내 갈래를 안 쓸 수 있는 국내 지도·내비. 2026-12-28 플레이 스토어에서 확인한 이름 */
    private val MAPS = setOf(
        "net.daum.android.map", "com.locnall.KimGiSa", "com.nhn.android.nmap", "com.skt.tmap.ku",    // 카카오맵, 카카오내비, 네이버지도, 티맵
        "com.thinkware.inaviair", "kr.mappers.AtlanSmart", "kr.mappers.atlantruck",                  // 아이나비 에어, 아틀란, 아틀란 트럭
    )

    /** 부재중 전화는 갈래가 다르고 진행 중도 아니라 걸리지 않는다. */
    fun isCall(n: Notification) = n.any(Notification.EXTRA_TEMPLATE) == CALL_STYLE ||
        n.category == Notification.CATEGORY_CALL && (n.flags and RUNNING != 0 || n.fullScreenIntent != null)

    /** 걸려 오는 중인가. CallStyle 이 아니면 전체 화면을 띄우려는 것이고, 시간을 재고 있으면 이미 받은 것이다. */
    fun incoming(n: Notification) = when (n.any(Notification.EXTRA_CALL_TYPE)) {
        Notification.CallStyle.CALL_TYPE_INCOMING, Notification.CallStyle.CALL_TYPE_SCREENING -> true
        Notification.CallStyle.CALL_TYPE_ONGOING -> false
        else -> n.fullScreenIntent != null && !timed(n)
    }

    /** 전화와 화면 녹화를 뺀 알림의 갈래. 바에 계속 보일 것이 아니면 null. [system] 은 폰에 원래 든 앱(시계·녹음기도 실시간 알림을 쓴다) */
    fun kind(pkg: String, n: Notification, system: Boolean, importance: Int): Kind? {
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0 || n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return null
        val running = n.flags and RUNNING != 0
        val percent = percent(n)
        val live = n.flags and PROMOTED != 0 || n.any(Notification.EXTRA_TEMPLATE) == PROGRESS_STYLE || n.extras.keySet().any { it.startsWith(SAMSUNG) }
        return when {
            running && (n.category == Notification.CATEGORY_NAVIGATION || pkg in MAPS && guides(n, live || percent < 0, importance)) -> Kind.ROUTE
            n.category == Notification.CATEGORY_TRANSPORT -> null       // 세션을 안 붙인 음악
            live && (percent >= 0 || !system) && (running || percent in 0..99) -> Kind.TRACK
            running && percent in 0..99 && importance > NotificationManager.IMPORTANCE_MIN -> Kind.TASK
            else -> null
        }
    }

    /** 갈래를 안 적은 지도 앱의 알림이 길 안내인가. 진행 막대는 지도 내려받기이고 위치 공유도 아니다. "실행 중"만 알리는 서비스 알림은 못 가른다. */
    private fun guides(n: Notification, noBar: Boolean, importance: Int) =
        noBar && importance > NotificationManager.IMPORTANCE_MIN && n.category != Notification.CATEGORY_LOCATION_SHARING

    /** 진행 막대가 없거나 얼마나 됐는지 모르면 -1. ProgressStyle 도 칸 길이의 합을 EXTRA_PROGRESS_MAX 에 넣는다(AOSP 16 에서 확인). */
    private fun percent(n: Notification) =
        percent(n.any(Notification.EXTRA_PROGRESS), n.any(Notification.EXTRA_PROGRESS_MAX)).takeIf { it >= 0 && n.any(Notification.EXTRA_PROGRESS_INDETERMINATE) != true }
            ?: percent(n.any(SAMSUNG + "progress"), n.any(SAMSUNG + "progressMax"))

    private fun percent(now: Any?, max: Any?): Int {
        val all = (max as? Number)?.toDouble() ?: 0.0
        return if (all > 0) (((now as? Number)?.toDouble() ?: 0.0) * 100 / all).toInt().coerceIn(0, 100) else -1
    }

    /** [open] 은 내용을 보여도 되는지, [old] 는 지금 바에 있는 같은 알림 */
    fun call(context: Context, sbn: StatusBarNotification, appName: String, icon: Drawable?, open: Boolean, locked: Boolean, old: Live.Call?): Live.Call {
        val n = sbn.notification
        val incoming = incoming(n)
        val since = if (!incoming && timed(n)) (SystemClock.elapsedRealtime() - (System.currentTimeMillis() - n.`when`).coerceAtLeast(0)).coerceAtLeast(0) else 0
        return Live.Call(
            id = sbn.key, pkg = sbn.packageName, appName = appName, icon = icon,
            name = if (open) name(n) else "",
            photo = if (open) picture(context, old?.photo, (n.any(Notification.EXTRA_CALL_PERSON) as? Person)?.icon, n.getLargeIcon()) else null,
            incoming = incoming, video = n.any(Notification.EXTRA_CALL_IS_VIDEO) == true,
            startedAt = old?.startedAt?.takeIf { since > 0 && abs(it - since) < 1_000 } ?: since,     // 두 시계를 따로 읽어 몇 ms 씩 달라진다
            buttons = buttons(n, true, locked).map { it.first },
        )
    }

    fun ongoing(context: Context, sbn: StatusBarNotification, kind: Kind, appName: String, icon: Drawable?, open: Boolean, locked: Boolean, old: Live.Ongoing?): Live.Ongoing {
        val n = sbn.notification
        fun words(vararg keys: String) = if (open) n.words(*keys) else ""
        return Live.Ongoing(
            id = sbn.key, kind = kind, pkg = sbn.packageName, appName = appName, icon = icon,
            picture = if (open) picture(context, old?.picture, n.getLargeIcon(), n.any(SAMSUNG + "nowbarIcon"), n.any(SAMSUNG + "chipIcon")) else null,
            brief = words(SHORT_TEXT, SAMSUNG + "chipExpandedText", SAMSUNG + "primaryInfo", SAMSUNG + "nowbarPrimaryInfo"),
            title = words(Notification.EXTRA_TITLE, SAMSUNG + "secondaryInfo", SAMSUNG + "nowbarSecondaryInfo"),
            text = words(Notification.EXTRA_TEXT),
            arrival = words(Notification.EXTRA_SUB_TEXT),
            percent = if (open) percent(n) else -1,
            buttons = if (open) buttons(n, false, locked).map { it.first } else emptyList(),
        )
    }

    private fun timed(n: Notification) = n.any(Notification.EXTRA_SHOW_CHRONOMETER) == true && n.`when` > 0
    private fun name(n: Notification) = n.words(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT)

    /** 보이는 단추와 누르면 보낼 것. 늘 짝으로 다녀서 차례가 어긋나지 않는다. */
    private fun buttons(n: Notification, call: Boolean, locked: Boolean): List<Pair<LiveButton, PendingIntent>> {
        fun own(kind: LiveButton.Kind, key: String) = (n.any(key) as? PendingIntent)?.let { LiveButton(kind) to it }
        if (call) {
            val hangUp = own(LiveButton.Kind.HANG_UP, Notification.EXTRA_HANG_UP_INTENT)
            // 통화 중인 알림에 걸려 올 때의 "받기"가 남아 있을 수 있다(앱이 Builder 를 다시 쓰면)
            val own = if (!incoming(n)) listOfNotNull(hangUp)
            else listOfNotNull(own(LiveButton.Kind.ANSWER, Notification.EXTRA_ANSWER_INTENT), own(LiveButton.Kind.DECLINE, Notification.EXTRA_DECLINE_INTENT) ?: hangUp)
            if (own.isNotEmpty()) return own
        }
        return n.actions.orEmpty().filterNotNull()
            .filter { it.actionIntent != null && !it.title.isNullOrBlank() && it.remoteInputs.isNullOrEmpty() && !(locked && it.isAuthenticationRequired) }
            .take(3).map { LiveButton(LiveButton.Kind.APP, it.title.toString().take(100)) to it.actionIntent }
    }

    /** [item] 의 [button] 째 단추를 지금 알림에서 다시 찾는다. 그사이 다른 전화나 다른 단추로 바뀌었으면 null */
    fun find(item: Live, button: Int, n: Notification, locked: Boolean): PendingIntent? {
        val want = when (item) {
            is Live.Call -> item.buttons.takeIf { isCall(n) && incoming(n) == item.incoming && (item.name.isEmpty() || item.name == name(n)) }
            is Live.Ongoing -> item.buttons
            else -> null
        }?.getOrNull(button) ?: return null
        val now = buttons(n, item is Live.Call, locked)
        return (now.getOrNull(button)?.takeIf { it.first == want } ?: now.singleOrNull { it.first == want })?.second
    }

    /** 읽을 수 있는 첫 그림. 알림이 바뀔 때마다 같은 그림이 새로 오므로, 같으면 [old] 를 그대로 써서 다시 안 그리게 한다. */
    private fun picture(context: Context, old: Drawable?, vararg icons: Any?): Drawable? = runCatching {
        // shortcut: 주소로 온 그림은 남의 앱이 답할 때까지 메인 스레드가 멈추므로 안 읽는다. 사진이 안 나오는 앱이 있으면 뒤 스레드에서 읽는다
        val now = icons.firstNotNullOfOrNull { icon -> (icon as? Icon)?.takeIf { it.type != Icon.TYPE_URI && it.type != Icon.TYPE_URI_ADAPTIVE_BITMAP }?.loadDrawable(context) }
        val same = now != null && old != null &&
            (now.constantState.let { it != null && it === old.constantState } || (now as? BitmapDrawable)?.bitmap?.sameAs((old as? BitmapDrawable)?.bitmap) == true)
        if (same) old else now
    }.getOrNull()
}
