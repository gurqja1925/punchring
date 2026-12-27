package app.punchring.ui

import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import app.punchring.R
import app.punchring.model.Prefs
import java.text.Collator
import kotlin.concurrent.thread

/** 앱 고르기: 숨길 앱, 알림을 안 띄울 앱(여러 개), 길게 눌러 실행할 앱(하나). PICK 은 저장하지 않고 고른 하나를 결과의 PKG 로 돌려준다 */
class AppPickerActivity : SettingsParts() {
    private class App(val pkg: String, val name: String, val icon: Drawable)

    private lateinit var prefs: Prefs
    private val kind by lazy { intent.getStringExtra(KIND) ?: HIDDEN }
    private var all: List<App> = emptyList()
    private var shown: List<App> = emptyList()
    private lateinit var state: TextView
    private lateinit var search: EditText

    private var chosen: Set<String>
        get() = when (kind) { HIDDEN -> prefs.hiddenApps; MUTED -> prefs.mutedApps; PICK -> emptySet(); else -> setOf(prefs.longPressApp) }
        set(v) = when (kind) { HIDDEN -> prefs.hiddenApps = v; MUTED -> prefs.mutedApps = v; else -> prefs.longPressApp = v.firstOrNull() ?: "" }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        prefs = Prefs(this)
        val name = getString(when (kind) { HIDDEN -> R.string.pick_hidden; MUTED -> R.string.pick_muted; PICK -> R.string.pick_one; else -> R.string.pick_launch })
        title = name
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(getColor(R.color.bg)) }
        root.titleBar(name)
        search = EditText(this).apply {
            setHint(R.string.pick_search)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(ink); setHintTextColor(ink2)
            setSingleLine()
            background = round(getColor(R.color.surface), 24)
            setPadding(dp(20), 0, dp(20), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = filter()
            })
        }
        root.addView(search, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)).apply { setMargins(dp(16), 0, dp(16), dp(8)) })
        state = text(getString(R.string.pick_loading), 15f, ink2).apply { gravity = Gravity.CENTER; setPadding(0, dp(40), 0, 0) }
        root.addView(state)
        val list = ListView(this).apply {
            divider = null
            clipToPadding = false
            adapter = rows
            setOnItemClickListener { _, _, i, _ -> pick(shown[i].pkg) }
        }
        root.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        root.setOnApplyWindowInsetsListener { v, i ->
            val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(s.left, s.top, s.right, 0)
            list.setPadding(0, 0, 0, s.bottom + dp(16))
            WindowInsets.CONSUMED
        }
        setContentView(root)
        thread {
            val pm = packageManager
            val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }.filter { it.packageName != packageName }
                .map { App(it.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm)) }
            // 고른 앱이 맨 위. 누를 때마다 자리가 바뀌면 어지러우니 처음 한 번만 정한다
            val on = chosen
            val names = Collator.getInstance()
            val sorted = apps.sortedWith { a, b -> compareValues(b.pkg in on, a.pkg in on).takeIf { it != 0 } ?: names.compare(a.name, b.name) }
            runOnUiThread { all = sorted; filter() }
        }
    }

    private fun filter() {
        val q = search.text.toString().trim()
        shown = all.filter { it.name.contains(q, ignoreCase = true) }
        state.text = if (all.isEmpty()) getString(R.string.pick_empty) else getString(R.string.pick_missing, q)
        state.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        rows.notifyDataSetChanged()
    }

    private fun pick(pkg: String) {
        if (kind == PICK) { setResult(RESULT_OK, Intent().putExtra(PKG, pkg)); finish(); return }
        if (kind == LAUNCH) { chosen = setOf(pkg); finish(); return }
        chosen = if (pkg in chosen) chosen - pkg else chosen + pkg
        rows.notifyDataSetChanged()
    }

    private val rows = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val row = old as? LinearLayout ?: LinearLayout(this@AppPickerActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(64)
                setPadding(dp(20), dp(8), dp(20), dp(8))
                addView(ImageView(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(16) })
                addView(text("", 16f, ink).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(ImageView(context).apply { setImageDrawable(icon(R.drawable.ic_check, ink, 24)) }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(12) })
            }
            val app = shown[i]
            val on = app.pkg in chosen
            (row.getChildAt(0) as ImageView).setImageDrawable(app.icon)
            (row.getChildAt(1) as TextView).apply { text = app.name; typeface = if (on) SEMIBOLD else Typeface.DEFAULT }
            row.getChildAt(2).visibility = if (on) View.VISIBLE else View.INVISIBLE
            row.stateDescription = getString(if (on) R.string.pick_on else R.string.pick_off)
            return row
        }
    }

    companion object {
        const val KIND = "kind"
        const val HIDDEN = "hidden"
        const val MUTED = "muted"
        const val LAUNCH = "launch"
        const val PICK = "pick"
        const val PKG = "pkg"
    }
}
