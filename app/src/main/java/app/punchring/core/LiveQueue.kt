package app.punchring.core

import app.punchring.model.Live

/** 바에 띄울 거리의 순서와 만료. 안드로이드 없이 시험한다. 시각은 모두 elapsedRealtime(ms). */
class LiveQueue {
    private class Slot(val item: Live, val until: Long)

    private val slots = LinkedHashMap<String, Slot>()
    private var closedTrack: String? = null      // 사용자가 닫은 곡. 다른 곡이 나올 때까지 다시 띄우지 않는다

    fun put(item: Live, until: Long) { slots.remove(item.id); slots[item.id] = Slot(item, until) }
    /** 있던 자리에서 값만 바꾼다. 자주 바뀌는 둘이 번갈아 앞에 나서지 않게 */
    fun keep(item: Live) { slots[item.id] = Slot(item, Long.MAX_VALUE) }
    fun remove(id: String) { slots.remove(id) }
    fun removeAll(gone: (Live) -> Boolean) { slots.values.removeAll { gone(it.item) } }

    /** 재생 중이면 계속, 멈추면 30초. 처음부터 멈춰 있던 음악은 띄우지 않는다. */
    fun music(item: Live.Music?, now: Long) {
        val old = slots[MUSIC]
        if (item == null) { slots.remove(MUSIC); return }
        if (item.title == closedTrack) return
        closedTrack = null
        when {
            item.playing -> slots[MUSIC] = Slot(item, Long.MAX_VALUE)
            old != null -> slots[MUSIC] = Slot(item, if ((old.item as Live.Music).playing) now + PAUSED_MS else old.until)
        }
    }

    fun dismiss(item: Live) {
        if (item is Live.Music) closedTrack = item.title
        slots.remove(item.id)
    }

    fun items(now: Long): List<Live> {
        slots.values.removeAll { it.until <= now }
        return slots.values.map { it.item }.reversed().sortedBy(::rank)   // 같은 종류는 새것이 먼저
    }

    /** 다음으로 무언가 빠지는 때. 없으면 null */
    fun nextExpiry(): Long? = slots.values.minOfOrNull { it.until }?.takeIf { it != Long.MAX_VALUE }

    private fun rank(item: Live) = when (item) {
        is Live.Call -> if (item.incoming) 0 else 3
        is Live.Timer -> if (item.ringing) 1 else 5       // 울리는 것은 바로 끌 수 있게 앞에
        is Live.Notice -> 2
        is Live.Ongoing -> when (item.kind) { Live.Ongoing.Kind.ROUTE -> 4; Live.Ongoing.Kind.TRACK -> 6; Live.Ongoing.Kind.TASK -> 9 }
        is Live.Recording -> 7
        is Live.Music -> 8
        is Live.Charging -> 10
        is Live.LowBattery -> 11
    }

    companion object {
        const val MUSIC = "music"
        const val NOTICE_MS = 5_000L
        const val PAUSED_MS = 30_000L
        const val POWER_MS = 6_000L
    }
}
