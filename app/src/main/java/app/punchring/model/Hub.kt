package app.punchring.model

/** core → ui 통로. 모두 메인 스레드에서만 부른다. */
object Hub {
    interface Listener {
        fun onState(state: RingState) {}
        fun onLive(items: List<Live>) {}
        fun onBlip(blip: Blip) {}
    }

    var state = RingState()
        private set
    var live: List<Live> = emptyList()
        private set
    var actions: LiveActions? = null
    var serviceOn = false                 // 접근성 서비스가 붙어 있는지(설정 화면 안내용)

    private val listeners = LinkedHashSet<Listener>()

    fun add(l: Listener) { listeners += l; l.onState(state); l.onLive(live) }
    fun remove(l: Listener) { listeners -= l }

    fun update(change: (RingState) -> RingState) {
        val next = change(state)
        if (next == state) return
        state = next
        listeners.toList().forEach { it.onState(next) }
    }

    fun setLive(items: List<Live>) {
        if (items == live) return
        live = items
        listeners.toList().forEach { it.onLive(items) }
    }

    fun blip(b: Blip) = listeners.toList().forEach { it.onBlip(b) }
}
