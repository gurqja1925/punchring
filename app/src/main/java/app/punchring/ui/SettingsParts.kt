package app.punchring.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.text.LineBreakConfig
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import app.punchring.R

/** 설정 화면들이 나눠 쓰는 부품 */
abstract class SettingsParts : Activity() {
    /** 저장된 값을 화면에 다시 맞추는 일들. 설정이 바뀔 때마다 모두 부른다. */
    protected val binders = ArrayList<() -> Unit>()

    protected val ink get() = getColor(R.color.ink)
    protected val ink2 get() = getColor(R.color.ink2)

    // ── 틀 ───────────────────────────────────────────────

    protected fun column(id: Int, build: LinearLayout.() -> Unit) = ScrollView(this).apply {
        this.id = id
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(list)
        list.build()
    }

    protected fun box(top: Int = 0, bottom: Int = 0, side: Int = 16, width: Int = MATCH_PARENT, height: Int = WRAP_CONTENT) =
        LinearLayout.LayoutParams(width, height).apply { setMargins(dp(side), dp(top), dp(side), dp(bottom)) }

    /** 뒤로 단추와 화면 이름 */
    protected fun LinearLayout.titleBar(name: String) = addView(LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(60)
        addView(iconButton(R.drawable.ic_back, getString(R.string.set_back), null) { finish() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        addView(text(name, 20f, ink, true).apply { isAccessibilityHeading = true }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(4); marginEnd = dp(16) })
    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { marginStart = dp(6) })

    /** 줄 맨 위와 화면 이름 바로 아래에서는 덜 띄운다 */
    protected fun LinearLayout.heading(s: Int) = addView(
        text(getString(s), 18f, ink, true).apply { isAccessibilityHeading = true },
        box(top = when (childCount) { 0 -> 18; 1 -> 8; else -> 26 }, bottom = 10, side = 20),
    )

    protected fun LinearLayout.group(top: Int = 0, build: LinearLayout.() -> Unit) = LinearLayout(context).also {
        it.orientation = LinearLayout.VERTICAL
        it.background = round(getColor(R.color.surface), 22)
        it.clipToOutline = true
        it.build()
        addView(it, box(top = top))
    }

    protected fun LinearLayout.note(s: CharSequence, top: Int = 14, bottom: Int = 14): TextView =
        text(s, 14f, ink2).apply { setLineSpacing(0f, 1.15f) }.also { addView(it, box(top = top, bottom = bottom, side = 16)) }

    // ── 줄 ───────────────────────────────────────────────

    private fun twoLines(title: CharSequence, sub: CharSequence?) = SpannableStringBuilder(title).apply {
        if (sub != null) {
            val at = length
            append("\n").append(sub)
            setSpan(AbsoluteSizeSpan(sp(14)), at, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(ink2), at, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(TypefaceSpan(Typeface.DEFAULT), at, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun sp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v.toFloat(), resources.displayMetrics).toInt()

    /** 줄 전체가 스위치라 어디를 눌러도 되고 TalkBack 도 한 번에 읽는다 */
    protected fun Switch.styled(title: CharSequence, sub: CharSequence?) = apply {
        text = twoLines(title, sub)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(ink)
        setLineSpacing(0f, 1.12f)
        lineBreakWordStyle = LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE
        thumbDrawable = context.getDrawable(R.drawable.switch_thumb)
        trackDrawable = context.getDrawable(R.drawable.switch_track)
        thumbTintList = null; trackTintList = null
        switchMinWidth = dp(52)
        switchPadding = dp(16)
        showText = false
        minHeight = dp(56)
        gravity = Gravity.CENTER_VERTICAL
    }

    protected fun LinearLayout.toggle(title: CharSequence, sub: CharSequence?, get: () -> Boolean, set: (Boolean) -> Unit): View = Switch(context).styled(title, sub).also { s ->
        s.setPadding(dp(16), dp(10), dp(16), dp(10))
        s.background = ripple(null, 0)
        s.setOnClickListener { set(s.isChecked) }
        binders += { s.isChecked = get() }
        addView(s, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    protected fun LinearLayout.link(title: CharSequence, sub: CharSequence?, value: () -> String = { "" }, go: () -> Unit): View = LinearLayout(context).also { row ->
        row.gravity = Gravity.CENTER_VERTICAL
        row.minimumHeight = dp(56)
        row.setPadding(dp(16), dp(10), dp(12), dp(10))
        row.background = ripple(null, 0)
        row.addView(text(twoLines(title, sub), 16f, ink).apply { setLineSpacing(0f, 1.12f) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val v = text("", 15f, ink2).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(150); gravity = Gravity.END }
        row.addView(v, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) })
        row.addView(ImageView(context).apply { setImageDrawable(icon(R.drawable.ic_chevron, ink2, 20)) }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginStart = dp(6) })
        row.accessibilityClassName("android.widget.Button")
        row.setOnClickListener { go() }
        binders += { v.text = value() }
        addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** 누르면 고르는 창이 뜨는 줄. [clear] 가 있으면 창 아래에 비우기 단추를 둔다 */
    protected fun <E> LinearLayout.choose(title: Int, items: List<E>, label: (E) -> Int, get: () -> E, clear: E? = null, set: (E) -> Unit) =
        link(getString(title), null, { getString(label(get())) }) {
            AlertDialog.Builder(context).setTitle(title)
                .setSingleChoiceItems(items.map { getString(label(it)) }.toTypedArray(), items.indexOf(get())) { d, i -> set(items[i]); d.dismiss() }
                .apply { if (clear != null) setNeutralButton(R.string.set_clear) { _, _ -> set(clear) } }
                .setNegativeButton(R.string.set_close, null).show()
        }

    /** [max] 개까지 고르는 창. 고른 차례를 번호로 보여 주고, 누를 때마다 바로 적용한다. 다 차면 [note] 자리에 까닭이 나온다 */
    protected fun <E> several(title: Int, note: Int, items: List<E>, label: (E) -> Int, max: Int, get: () -> List<E>, set: (List<E>) -> Unit) {
        val rows = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(i: Int) = items[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun areAllItemsEnabled() = false
            override fun isEnabled(i: Int) = items[i] in get() || get().size < max
            override fun getView(i: Int, old: View?, parent: ViewGroup): View {
                val row = old as? LinearLayout ?: LinearLayout(parent.context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(56)
                    setPadding(dp(24), dp(6), dp(24), dp(6))
                    accessibilityClassName("android.widget.CheckBox")
                    addView(text("", 16f, ink), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(badge(), LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginStart = dp(12) })
                }
                val at = get().indexOf(items[i])
                (row.getChildAt(0) as TextView).apply { setText(label(items[i])); typeface = if (at >= 0) SEMIBOLD else Typeface.DEFAULT }
                (row.getChildAt(1) as TextView).apply { text = "${at + 1}"; visibility = if (at >= 0) View.VISIBLE else View.INVISIBLE }
                row.stateDescription = if (at >= 0) getString(R.string.set_nth, at + 1) else getString(R.string.pick_off)
                row.alpha = if (isEnabled(i)) 1f else 0.45f
                return row
            }
        }
        val why = text("", 14f, ink2).apply { setLineSpacing(0f, 1.15f); setPadding(dp(24), dp(6), dp(24), dp(10)); accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        fun tell() { val full = get().size >= max; why.text = if (full) getString(R.string.set_full, max) else getString(note); why.setTextColor(if (full) ink else ink2); why.typeface = if (full) SEMIBOLD else Typeface.DEFAULT }
        tell()
        val list = ListView(this).apply {
            divider = null
            adapter = rows
            setOnItemClickListener { _, _, i, _ -> val now = get(); val e = items[i]; set(if (e in now) now - e else now + e); tell(); rows.notifyDataSetChanged() }
        }
        val all = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(why); addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)) }
        AlertDialog.Builder(this).setTitle(title).setView(all)
            .setNeutralButton(R.string.set_clear) { _, _ -> set(emptyList()) }
            .setNegativeButton(R.string.set_close, null).show()
    }

    /** 번호를 넣는 동그라미. 글자를 키워도 동그라미 안에 들게 dp 로 쓴다 */
    protected fun badge() = text("", 14f, getColor(R.color.on_fill), true).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        background = round(getColor(R.color.fill), 13)
    }

    /** 펼쳐 놓고 하나를 고르는 줄들 */
    protected fun <E> LinearLayout.options(items: List<E>, label: (E) -> Int, sub: (E) -> Int?, get: () -> E, set: (E) -> Unit) = items.forEach { e ->
        val name = text(twoLines(getString(label(e)), sub(e)?.let(::getString)), 16f, ink).apply { setLineSpacing(0f, 1.12f) }
        val mark = ImageView(context).apply { setImageDrawable(icon(R.drawable.ic_check, ink, 24)) }
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = ripple(null, 0)
            addView(name, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(mark, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(12) })
            accessibilityClassName("android.widget.RadioButton")
            setOnClickListener { set(e) }
        }
        binders += {
            val on = get() == e
            row.isSelected = on
            name.typeface = if (on) SEMIBOLD else Typeface.DEFAULT
            mark.visibility = if (on) View.VISIBLE else View.INVISIBLE
        }
        addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** [range] 는 다른 값에 따라 바뀌어도 된다 */
    protected fun LinearLayout.slider(title: Int, range: () -> IntRange, less: Int, more: Int, get: () -> Int, set: (Int) -> Unit, show: (Int) -> String) {
        val name = getString(title)
        val value = text("", 15f, ink, true).apply { fontFeatureSettings = "tnum" }
        val bar = SeekBar(context).apply {
            thumb = context.getDrawable(R.drawable.slider_thumb)
            thumbOffset = dp(12); setPadding(dp(14), 0, dp(14), 0)
            splitTrack = false
            background = null
            contentDescription = name
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) set(p) }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }
        addView(LinearLayout(context).apply {
            addView(text(name, 16f, ink), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(value)
        }, box(top = 16, side = 16))
        nudges(name, bar, range, less, more, get, set)
        var was: IntRange? = null
        binders += {
            val now = range()
            if (now != was) {
                was = now
                bar.min = now.first; bar.max = now.last
                bar.keyProgressIncrement = 1        // 범위를 바꾸면 시스템이 크게 잡는다
                bar.progressDrawable = getDrawable(if (now.first == -now.last) R.drawable.slider_center else R.drawable.slider)
            }
            val v = get()
            bar.progress = v
            value.text = show(v)
            bar.stateDescription = show(v)
        }
    }

    /** [middle] 양옆에 1씩 빼고 더하는 단추 */
    protected fun LinearLayout.nudges(name: String, middle: View, range: () -> IntRange, less: Int, more: Int, get: () -> Int, set: (Int) -> Unit) {
        fun nudge(by: Int, icon: Int, what: Int) = iconButton(icon, "$name ${getString(what)}", getColor(R.color.field)) { set((get() + by).coerceIn(range())) }
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(nudge(-1, R.drawable.ic_minus, less), LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(middle, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(nudge(1, R.drawable.ic_plus, more), LinearLayout.LayoutParams(dp(48), dp(48)))
        }, box(top = 4, bottom = 4, side = 14))
    }

    protected fun LinearLayout.segments(labels: List<Int>, at: () -> Int, side: Int = 14, top: Int = 12, bottom: Int = 10, pick: (Int) -> Unit): View {
        val row = LinearLayout(context).apply { background = round(getColor(R.color.field), 24) }
        labels.forEachIndexed { i, s ->
            val t = text(getString(s), 14f, ink).apply {
                gravity = Gravity.CENTER; maxLines = 1
                accessibilityClassName("android.widget.RadioButton")
                setOnClickListener { pick(i) }
            }
            row.addView(t, LinearLayout.LayoutParams(0, dp(48), 1f))
            binders += {
                val on = at() == i
                t.isSelected = on
                t.background = ripple(if (on) getColor(R.color.fill) else null, 24)
                t.setTextColor(getColor(if (on) R.color.on_fill else R.color.ink))
                t.typeface = if (on) SEMIBOLD else Typeface.DEFAULT
            }
        }
        addView(row, box(top, bottom, side))
        return row
    }

    /** 색 고르는 칸. 돌려주는 일을 부르면 고른 표시를 다시 맞춘다 */
    protected fun LinearLayout.swatches(get: () -> Int, set: (Int) -> Unit): () -> Unit {
        val marks = SWATCHES.chunked(6).flatMap { six ->
            val row = LinearLayout(context)
            addView(row, box(top = 2, side = 10))
            six.map { (name, c) ->
                val dot = View(context).apply {
                    contentDescription = getString(name)
                    accessibilityClassName("android.widget.RadioButton")
                    setOnClickListener { set(c) }
                }
                row.addView(dot, LinearLayout.LayoutParams(0, dp(48), 1f))
                fun() { val on = get() == c; dot.isSelected = on; dot.background = swatch(c, on) }
            }
        }
        return { marks.forEach { it() } }
    }

    // ── 단추와 창 ─────────────────────────────────────────

    protected fun button(label: Int, strong: Boolean = true, click: () -> Unit) = Button(this).apply {
        setText(label)
        isAllCaps = false
        stateListAnimator = null
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = SEMIBOLD
        setTextColor(getColor(if (strong) R.color.on_fill else R.color.ink))
        background = ripple(getColor(if (strong) R.color.fill else R.color.field), 24)
        minHeight = dp(48)
        setPadding(dp(20), dp(6), dp(20), dp(6))
        setOnClickListener { click() }
    }

    protected fun iconButton(icon: Int, name: String, color: Int?, click: () -> Unit) = ImageButton(this).apply {
        setImageDrawable(icon(icon, ink, if (color == null) 24 else 20))
        background = ripple(color, 24)
        contentDescription = name
        setOnClickListener { click() }
    }

    /** 짧은 글이나 숫자를 받는 창 */
    protected fun ask(title: Int, now: String, hint: Int?, max: Int, number: Boolean = false, set: (String) -> Unit) {
        val field = EditText(this).apply {
            inputType = if (number) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
            filters = arrayOf(InputFilter.LengthFilter(max))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(ink); setHintTextColor(ink2)
            minHeight = dp(48)
            setText(now); selectAll()
            hint?.let { setHint(it) }
        }
        AlertDialog.Builder(this).setTitle(title)
            .setView(FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field) })
            .setPositiveButton(android.R.string.ok) { _, _ -> set(field.text.toString().trim()) }
            .setNegativeButton(android.R.string.cancel, null)
            .create().apply { window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE) }.show()
        field.requestFocus()
    }

    // ── 그림 ──────────────────────────────────────────────

    protected fun round(color: Int, r: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() }

    protected fun ripple(color: Int?, r: Int): Drawable =
        RippleDrawable(ColorStateList.valueOf(getColor(R.color.press)), color?.let { round(it, r) }, round(Color.WHITE, r))

    /** 고른 것은 바깥에 굵은 테를 두른다 */
    protected fun choice(color: Int, r: Int, on: Boolean): Drawable {
        val face = round(color, r)
        if (!on) return LayerDrawable(arrayOf(face)).apply { setLayerInset(0, dp(4), dp(4), dp(4), dp(4)) }
        val edge = GradientDrawable().apply { setStroke(dp(2.5f), ink); cornerRadius = dp(r + 4).toFloat() }
        return LayerDrawable(arrayOf(edge, face)).apply { setLayerInset(1, dp(5), dp(5), dp(5), dp(5)) }
    }

    protected fun swatch(color: Int, on: Boolean): Drawable {
        val size = dp(if (on) 26 else 32)
        val face = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color); setStroke(dp(1), getColor(R.color.line)) }
        val edge = GradientDrawable().apply { shape = GradientDrawable.OVAL; if (on) setStroke(dp(2.5f), ink) }
        return LayerDrawable(arrayOf(edge, face)).apply {
            for (i in 0..1) setLayerGravity(i, Gravity.CENTER)
            setLayerSize(0, dp(38), dp(38)); setLayerSize(1, size, size)
        }
    }

    protected fun icon(res: Int, color: Int, size: Int): Drawable = getDrawable(res)!!.mutate().apply { setTint(color); setBounds(0, 0, dp(size), dp(size)) }

    protected companion object {
        val SWATCHES = listOf(
            R.string.set_blue to 0xFF4F8CFF.toInt(), R.string.set_sky to 0xFF35C2F0.toInt(), R.string.set_teal to 0xFF1FC7B0.toInt(),
            R.string.set_green to 0xFF35C46A.toInt(), R.string.set_lime to 0xFFA6D93B.toInt(), R.string.set_yellow to 0xFFFFD23F.toInt(),
            R.string.set_orange to 0xFFFF9248.toInt(), R.string.set_red to 0xFFFF5247.toInt(), R.string.set_pink to 0xFFFF6FA5.toInt(),
            R.string.set_purple to 0xFFA678FF.toInt(), R.string.set_white to Color.WHITE, R.string.set_black to Color.BLACK,
        )
    }
}
