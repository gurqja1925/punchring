package app.punchring.core

import app.punchring.model.Live
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveQueueTest {
    private val q = LiveQueue()
    private fun ids(now: Long) = q.items(now).map { it.id }
    private fun notice(id: String) = Live.Notice(id, "p", "앱", null, "제목", "내용", 0)
    private fun song(title: String, playing: Boolean) = Live.Music(LiveQueue.MUSIC, "p", title, "", null, playing, 0, 0, 0)

    @Test fun orderAndExpiry() {
        q.put(Live.LowBattery(percent = 15), 6_000)
        q.put(Live.Charging(watts = 1f, minutesToFull = 3), 6_000)
        q.music(song("a", true), 0)
        q.put(Live.Timer(endsAt = 9_000, totalMs = 9_000), 9_000)
        q.put(notice("n1"), 5_000)
        q.put(notice("n2"), 5_500)
        assertEquals(listOf("n2", "n1", "timer", "music", "charging", "low"), ids(0))
        assertEquals(5_000L, q.nextExpiry())
        assertEquals(listOf("n2", "timer", "music", "charging", "low"), ids(5_000))
        assertEquals(listOf("timer", "music"), ids(6_000))
        assertEquals(listOf("music"), ids(9_000))
        assertNull("재생 중인 음악은 만료가 없다", q.nextExpiry())
    }

    @Test fun sameNoticeAgainMovesUpAndRestarts() {
        q.put(notice("n1"), 5_000); q.put(notice("n2"), 5_000); q.put(notice("n1"), 7_000)
        assertEquals(listOf("n1", "n2"), ids(0))
        assertEquals(listOf("n1"), ids(6_000))
    }

    @Test fun pausedMusicLeavesAfter30Seconds() {
        q.music(song("a", false), 0)
        assertEquals("처음부터 멈춰 있던 음악", emptyList<String>(), ids(0))
        q.music(song("a", true), 0)
        q.music(song("a", false), 1_000)
        q.music(song("a", false), 20_000)          // 멈춘 채 정보만 다시 와도 시간은 늘지 않는다
        assertEquals(listOf("music"), ids(30_999))
        assertEquals(emptyList<String>(), ids(31_000))
        q.music(song("a", true), 40_000)
        assertEquals(listOf("music"), ids(40_000))
        q.music(null, 41_000)
        assertEquals(emptyList<String>(), ids(41_000))
    }

    @Test fun closedSongStaysClosedUntilNextSong() {
        q.music(song("a", true), 0)
        q.dismiss(song("a", true))
        q.music(song("a", true), 1)
        assertEquals(emptyList<String>(), ids(1))
        q.music(song("b", true), 2)
        assertEquals(listOf("music"), ids(2))
        q.music(song("a", true), 3)
        assertEquals(listOf("music"), ids(3))
    }

    @Test fun ringingTimerComesFirst() {
        q.put(Live.Timer(endsAt = 0, totalMs = 9_000, ringing = true), Long.MAX_VALUE)
        q.put(notice("n1"), 5_000)
        q.put(Live.Recording(startedAt = 0), Long.MAX_VALUE)
        assertEquals(listOf("timer", "n1", "recording"), ids(0))
    }

    private fun call(id: String, incoming: Boolean) = Live.Call(id, "p", "앱", null, "엄마", null, incoming, false, 0, emptyList())
    private fun job(id: String, kind: Live.Ongoing.Kind, percent: Int = 0) = Live.Ongoing(id, kind, "p", "앱", null, null, "", "", "", "", percent, emptyList())

    @Test fun wholeOrder() {
        val right = listOf(
            call("걸려 옴", true), Live.Timer(endsAt = 0, totalMs = 1, ringing = true), notice("새 알림"), call("통화", false), job("길", Live.Ongoing.Kind.ROUTE),
            Live.Timer(id = "도는 타이머", endsAt = 9, totalMs = 9), job("배달", Live.Ongoing.Kind.TRACK), Live.Recording(startedAt = 0), song("a", true),
            job("내려받기", Live.Ongoing.Kind.TASK), Live.Charging(watts = 1f, minutesToFull = 3), Live.LowBattery(percent = 15),
        )
        right.shuffled(java.util.Random(4)).forEach { q.put(it, 9) }
        assertEquals(right, q.items(0))
    }

    @Test fun updatesKeepTheirPlace() {
        q.keep(job("a", Live.Ongoing.Kind.TASK)); q.keep(job("b", Live.Ongoing.Kind.TASK)); q.keep(job("a", Live.Ongoing.Kind.TASK, 50))
        assertEquals("새로 시작한 것이 앞, 값이 바뀌어도 자리는 그대로", listOf("b", "a"), ids(0))
        assertEquals(50, (q.items(0)[1] as Live.Ongoing).percent)
        assertNull(q.nextExpiry())
    }
}
