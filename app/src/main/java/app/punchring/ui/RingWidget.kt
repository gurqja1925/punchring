package app.punchring.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.text.format.DateFormat
import android.util.SizeF
import android.widget.RemoteViews
import app.punchring.R
import app.punchring.model.Hub
import app.punchring.model.Prefs
import app.punchring.model.RingState
import app.punchring.model.RingStyle
import kotlin.math.max
import kotlin.math.min

/** 배터리 링 + 시간 위젯. 30분마다, 그리고 서비스가 켜져 있으면 배터리·신호가 바뀔 때마다 새로 그린다. */
class RingWidget : Widget() {
    override fun sizes(p: WidgetPrefs) = RUNGS.map { it.size }
    override val exact = false   // 0.1.2 에서 놓은 위젯이 달라 보이지 않게 정한 크기만 쓴다
    override fun drawer(context: Context, p: WidgetPrefs) = drawer(context, p, batteryNow(context))

    fun drawer(context: Context, p: WidgetPrefs, s: RingState): (SizeF) -> RemoteViews {
        val tones = Tones(context, p)
        val (ring, inner) = ring(context, s)
        val snug = min(1f, inner / 0.77f)   // 안쪽이 좁은 모양이면 글자도 그만큼 작게. 0.77 은 0.1.2 에서 가장 좁던 물결
        val net = net(context, p)
        val weight = if (p.weight < 0) weight(p) else p.weight
        val says = context.getString(if (s.charging) R.string.widget_battery_charging else R.string.widget_battery_level, s.battery)
        val dates = listOf("MMMMdEEEE", "MMMdE").map { DateFormat.getBestDateTimePattern(context.locale, it) }
        return { size ->
            val rung = RUNGS.first { it.size == size }
            val wide = size.width > size.height * 1.5f
            // 크게 해도 링(넓은 위젯은 오른쪽 자리) 밖으로 안 나가게. 처음 크기는 0.1.2 그대로다
            val hole = (min(size.width, size.height) - 16) * inner
            fun sized(base: Float, formats: List<String>, w: Float, h: Float) = fitText(context, formats, weight, w, h, 125).coerceAtLeast(base).coerceAtMost(base * p.size / 100)
            val signals = net != null && size.width >= 90 && size.height >= 90
            val tight = if (!signals) 1f else if (wide) 0.7f else 0.86f
            val side = (size.width - 30) * 8 / 13
            // 긴 날짜가 안 들면(영어) 짧은 날짜
            val want = 14f * p.size / 100
            val (date, room) = dates.map { it to fitText(context, listOf(it), 1, side, size.height * 0.2f, 125) }.let { all -> all.firstOrNull { it.second >= min(14f, want) } ?: all.last() }
            val day = if (wide) min(room, want) else 0f
            val time = sized(rung.time * tight * (if (wide) 1f else snug), listOf("H:mm"), if (wide) side else hole, if (wide) size.height - 24 - day * LINE - (if (signals) 16 else 0) else hole * 0.5f)
            val percent = (rung.battery * (if (wide) 1f else tight) * snug).let { min(it * p.size / 100, max(it, hole * 0.34f)) }
            RemoteViews(context.packageName, if (wide) R.layout.widget_wide else R.layout.widget_ring).frame(context, p, tones).apply {
                setImageViewBitmap(R.id.widget_ring, ring)
                setContentDescription(R.id.widget_ring, says)
                clock(R.id.widget_time, weighted("h:mm", weight), weighted("H:mm", weight), time, tones.ink)
                words(R.id.widget_battery, "${s.battery}%", percent, weight, if (wide) tones.ink else tones.soft)
                if (wide) { clock(R.id.widget_date, date, date, day, tones.soft); show(R.id.widget_date, size.height >= 90) }
                show(R.id.widget_battery, size.width >= 90)   // 한 칸짜리는 좁아서 시간만
                show(R.id.widget_net, signals)
                if (net != null) {
                    setImageViewBitmap(R.id.widget_net, net.first)
                    setContentDescription(R.id.widget_net, net.second)
                    tint(R.id.widget_net, "setImageTintList", tones.ink)
                }
            }
        }
    }

    override fun redraw(context: Context, ids: IntArray) {
        super.redraw(context, ids)
        Signals.listen(context.applicationContext)
    }

    /** 신호 세기를 보이는 위젯이 있을 때만 듣는다. 서비스가 켜져 있어야, 화면이 켜져 있을 때만 온다 */
    private object Signals : Hub.Listener, Runnable {
        private val handler = Handler(Looper.getMainLooper())
        private lateinit var context: Context
        private var seen: Any? = null
        private fun mine() = RingWidget().let { w -> w.ids(context).filter { id -> WidgetPrefs(context, id).run { wifi || cell } } }

        fun listen(c: Context) {
            context = c
            Hub.remove(this)
            if (mine().isNotEmpty()) Hub.add(this)
        }
        override fun onState(state: RingState) {
            val now = Triple(state.link, state.signal, state.airplane)
            if (now == seen) return
            if (seen != null) { handler.removeCallbacks(this); handler.postDelayed(this, 3000) }   // 오르내리다 잠잠해진 뒤 한 번
            seen = now
        }
        override fun run() = RingWidget().redraw(context, mine().toIntArray())
    }

    private class Rung(w: Float, h: Float, val time: Float, val battery: Float) { val size = SizeF(w, h) }

    companion object {
        private val RUNGS = listOf(
            Rung(40f, 40f, 12f, 10f), Rung(90f, 90f, 22f, 13f), Rung(140f, 140f, 34f, 17f), Rung(220f, 220f, 54f, 22f),
            Rung(150f, 50f, 24f, 13f), Rung(230f, 90f, 40f, 18f),
        )

        /** 배터리나 링 색이 바뀌었을 때 부른다. 그것을 보이는 시계 위젯도 같이 새로 그린다 */
        fun refresh(context: Context) {
            RingWidget().redraw(context)
            ClockWidget().refresh(context)
        }

        fun views(context: Context, s: RingState) = RemoteViews(RUNGS.map { it.size }.associateWith(RingWidget().drawer(context.phoneLanguage(), WidgetPrefs(context, 0), s)))

        /** 링 그림과, 그 폭에서 안쪽 구멍이 차지하는 비율 */
        private fun ring(context: Context, s: RingState): Pair<Bitmap, Float> {
            val p = Prefs(context)
            val size = 360
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            // 신호 막대는 작은 그림으로 따로 보인다. 눈·빛은 큰 그림에서 어수선해 기본 모양으로
            val style = if (p.style == RingStyle.SNOW || p.style == RingStyle.GLOW) RingStyle.SOLID else p.style
            val thick = 27f
            var look = RingLook(style, ringColor(s, p), 0f, thick, s.battery / 100f, bars = false, signal = 0)
            look = look.copy(hole = size - 2 * (thick + look.margin))
            RingPainter().draw(Canvas(b), size / 2f, size / 2f, look, 0.9f)
            return b to look.hole / size
        }

        /** 와이파이·신호 그림 한 장과 읽어 줄 말. 둘 다 껐으면 null */
        private fun net(context: Context, p: WidgetPrefs): Pair<Bitmap, String>? {
            val wifi = if (p.wifi) wifiLevel(context) else null
            val cell = if (p.cell) cellLevel(context) else null
            if (wifi == null && cell == null) return null
            return signs(wifi, cell) to listOfNotNull(
                wifi?.let { if (it < 0) context.getString(R.string.widget_wifi_off) else context.getString(R.string.widget_wifi_level, it) },
                cell?.let { context.getString(R.string.widget_cell_level, it) },
            ).joinToString()
        }

        /** 세기는 0..4, null 은 안 보이는 것 */
        fun signs(wifi: Int?, cell: Int?): Bitmap {
            val b = Bitmap.createBitmap(if (wifi != null && cell != null) 132 else 60, 48, Bitmap.Config.ALPHA_8)
            val c = Canvas(b)
            if (wifi != null) { fan(c, wifi); c.translate(72f, 0f) }
            if (cell != null) stairs(c, cell)
            return b
        }

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private fun lit(on: Boolean) { paint.alpha = if (on) 255 else 80 }

        /** 부채꼴 네 칸. 안 붙어 있으면(-1) 빗금 */
        private fun fan(c: Canvas, level: Int) {
            paint.style = Paint.Style.FILL
            lit(level > 0); c.drawCircle(30f, 41f, 5.5f, paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 7f; paint.strokeCap = Paint.Cap.ROUND
            for (i in 1..3) { val r = 3f + 11.5f * i; lit(level > i); c.drawArc(30 - r, 41 - r, 30 + r, 41 + r, 225f, 90f, false, paint) }
            lit(true)
            if (level < 0) c.drawLine(12f, 6f, 48f, 44f, paint)
        }

        private fun stairs(c: Canvas, level: Int) {
            paint.style = Paint.Style.FILL
            for (i in 0..3) { lit(i < level); c.drawRoundRect(4f + 14 * i, 34f - 9 * i, 14f + 14 * i, 46f, 3f, 3f, paint) }
        }

        // 서비스가 꺼져 있어도 맞게, Hub 말고 폰에 바로 묻는다
        private fun wifiLevel(context: Context): Int = runCatching {
            val net = context.getSystemService(ConnectivityManager::class.java)
            val wifi = context.getSystemService(WifiManager::class.java)
            // VPN 을 켜면 기본 네트워크에 세기가 안 실려서 와이파이를 따로 찾는다
            @Suppress("DEPRECATION")
            val caps = net.allNetworks.mapNotNull(net::getNetworkCapabilities)
                .firstOrNull { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) } ?: return -1
            if (caps.signalStrength == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) 0
            else wifi.calculateSignalLevel(caps.signalStrength) * 4 / wifi.maxSignalLevel.coerceAtLeast(1)
        }.getOrDefault(-1)

        private fun cellLevel(context: Context): Int = runCatching {
            context.getSystemService(TelephonyManager::class.java)
                .createForSubscriptionId(SubscriptionManager.getDefaultDataSubscriptionId()).signalStrength?.level?.coerceIn(0, 4) ?: 0
        }.getOrDefault(0)
    }
}
