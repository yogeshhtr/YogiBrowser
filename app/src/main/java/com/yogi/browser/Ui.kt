package com.yogi.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Calm teal look. Light by default; [night] switches to dark colours (set before building views). */
object C {
    var BG = 0; var CARD = 0; var CARD2 = 0; var TEXT = 0; var SUB = 0; var LINE = 0; var BAR = 0
    const val ACCENT = 0xFF0F766E.toInt()
    const val ACCENT2 = 0xFF14B8A6.toInt()
    const val RED = 0xFFDC2626.toInt()
    const val GREEN = 0xFF16A34A.toInt()
    const val ORANGE = 0xFFEA580C.toInt()
    const val PURPLE = 0xFF7C3AED.toInt()
    var night = false
    fun apply(dark: Boolean) {
        night = dark
        if (dark) {
            BG = 0xFF0B1214.toInt(); CARD = 0xFF162024.toInt(); CARD2 = 0xFF22302F.toInt()
            TEXT = 0xFFEFF5F4.toInt(); SUB = 0xFF9DB0AE.toInt(); LINE = 0xFF2C3A3A.toInt(); BAR = 0xFF111A1C.toInt()
        } else {
            BG = 0xFFF4F6F8.toInt(); CARD = 0xFFFFFFFF.toInt(); CARD2 = 0xFFE6ECEB.toInt()
            TEXT = 0xFF111827.toInt(); SUB = 0xFF5B6470.toInt(); LINE = 0xFFD5DCDB.toInt(); BAR = 0xFFFFFFFF.toInt()
        }
    }
    init { apply(false) }
}

object Store {
    private lateinit var sp: SharedPreferences
    fun init(ctx: Context) {
        if (!::sp.isInitialized) sp = ctx.applicationContext.getSharedPreferences("yogibrowser", Context.MODE_PRIVATE)
    }
    fun str(k: String, d: String = ""): String = sp.getString(k, d) ?: d
    fun setStr(k: String, v: String) { sp.edit().putString(k, v).apply() }
    fun bool(k: String, d: Boolean): Boolean = sp.getBoolean(k, d)
    fun setBool(k: String, v: Boolean) { sp.edit().putBoolean(k, v).apply() }
    fun int(k: String, d: Int): Int = sp.getInt(k, d)
    fun setInt(k: String, v: Int) { sp.edit().putInt(k, v).apply() }
    fun long(k: String, d: Long): Long = sp.getLong(k, d)
    fun setLong(k: String, v: Long) { sp.edit().putLong(k, v).apply() }
    fun obj(k: String): JSONObject = try { JSONObject(str(k, "{}")) } catch (_: Exception) { JSONObject() }
    fun setObj(k: String, o: JSONObject) { sp.edit().putString(k, o.toString()).apply() }
    fun prefs(): SharedPreferences = sp
}

/** App text size multiplier: Normal / Large / Extra large (for elders). */
val textScale: Float get() = when (Store.int("uitext", 1)) { 0 -> 1f; 2 -> 1.3f; else -> 1.15f }

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

fun rounded(color: Int, radius: Float, strokeW: Int = 0, strokeColor: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (strokeW > 0) setStroke(strokeW, strokeColor)
    }

fun Context.ripple(color: Int, radiusDp: Float): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(0x33808080), rounded(color, dpf(radiusDp)), null)

fun Context.label(s: CharSequence, size: Float = 16f, color: Int = C.TEXT, bold: Boolean = false): TextView =
    TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size * textScale)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

fun Context.vbox(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.hbox(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun <T : View> T.lin(w: Int = MATCH, h: Int = WRAP, weight: Float = 0f, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0): T {
    layoutParams = LinearLayout.LayoutParams(w, h, weight).also { it.setMargins(l, t, r, b) }
    return this
}

fun Context.card(color: Int = C.CARD): LinearLayout = vbox().apply {
    background = rounded(color, dpf(14f))
    setPadding(dp(14), dp(12), dp(14), dp(12))
    layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).also { it.setMargins(dp(12), dp(5), dp(12), dp(5)) }
}

fun Context.chip(s: String, selected: Boolean, onClick: () -> Unit): TextView =
    label(s, 15f, if (selected) Color.WHITE else C.TEXT, selected).apply {
        gravity = Gravity.CENTER
        background = ripple(if (selected) C.ACCENT else C.CARD2, 18f)
        setPadding(dp(14), dp(9), dp(14), dp(9))
        setOnClickListener { onClick() }
    }.lin(WRAP, WRAP, r = dp(8), b = dp(6))

fun Context.button(s: String, color: Int = C.ACCENT, textColor: Int = Color.WHITE, onClick: () -> Unit): TextView =
    label(s, 16f, textColor, true).apply {
        gravity = Gravity.CENTER
        background = ripple(color, 12f)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        setOnClickListener { onClick() }
    }

/** A row of equal-width buttons. */
fun Context.buttons(vararg items: Pair<String, () -> Any?>, color: Int = C.CARD2, textColor: Int = C.ACCENT): LinearLayout {
    val r = hbox()
    items.forEachIndexed { i, (s, f) ->
        r.addView(button(s, color, textColor) { f() }.apply { textSize = 15f * textScale }.lin(0, WRAP, 1f, l = if (i > 0) dp(6) else 0))
    }
    return r
}

/** A big on/off row: title, explanation, and a coloured ON/OFF pill. */
fun Context.toggle(title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
    var v = value
    val row = hbox()
    row.setPadding(0, dp(8), 0, dp(8))
    val texts = vbox()
    texts.addView(label(title, 17f, C.TEXT, true))
    if (sub.isNotEmpty()) texts.addView(label(sub, 14f, C.SUB))
    row.addView(texts.lin(0, WRAP, 1f))
    val pill = label("", 15f, Color.WHITE, true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(8), dp(14), dp(8))
    }
    fun paint() {
        pill.text = if (v) "ON" else "OFF"
        pill.background = rounded(if (v) C.ACCENT else 0xFF9CA3AF.toInt(), dpf(16f))
    }
    paint()
    row.addView(pill.lin(dp(72), WRAP, l = dp(8)))
    row.setOnClickListener { v = !v; paint(); onChange(v) }
    row.background = ripple(Color.TRANSPARENT, 8f)
    return row
}

/** A tappable list row with a title, a grey second line and an optional long-press. */
fun Context.row(title: String, sub: String = "", onLong: (() -> Unit)? = null, onClick: () -> Unit): LinearLayout {
    val r = vbox()
    r.setPadding(dp(4), dp(10), dp(4), dp(10))
    r.addView(label(title, 17f, C.TEXT).apply { maxLines = 2 })
    if (sub.isNotEmpty()) r.addView(label(sub, 13f, C.SUB).apply { maxLines = 1 })
    r.background = ripple(Color.TRANSPARENT, 8f)
    r.setOnClickListener { onClick() }
    if (onLong != null) r.setOnLongClickListener { onLong(); true }
    return r
}

fun Context.section(s: String): TextView = label(s.uppercase(Locale.getDefault()), 13f, C.SUB, true).lin(t = dp(14), b = dp(4), l = dp(16))

fun Context.divider(): View = View(this).apply { setBackgroundColor(C.LINE) }.lin(MATCH, 1, t = dp(2), b = dp(2))

fun Context.field(hint: String, value: String = "", multi: Boolean = false): EditText = EditText(this).apply {
    setText(value)
    this.hint = hint
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f * textScale)
    setTextColor(C.TEXT)
    setHintTextColor(C.SUB)
    background = rounded(C.CARD2, dpf(10f))
    setPadding(dp(12), dp(10), dp(12), dp(10))
    inputType = if (multi) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    if (multi) { minLines = 3; maxLines = 10; gravity = Gravity.TOP } else isSingleLine = true
}

fun Context.toast(s: String) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }

fun Context.copy(s: String) {
    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Yogi Browser", s))
    toast("Copied")
}

fun Context.shareText(s: String, subject: String = "") {
    try {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s)
        if (subject.isNotEmpty()) i.putExtra(Intent.EXTRA_SUBJECT, subject)
        startActivity(Intent.createChooser(i, "Share"))
    } catch (_: Exception) { toast("No app to share with") }
}

private val mainH = Handler(Looper.getMainLooper())
fun ui(f: () -> Unit) { mainH.post(f) }
fun uiLater(ms: Long, f: () -> Unit) { mainH.postDelayed(f, ms) }
fun bg(f: () -> Unit) { Thread { try { f() } catch (_: Throwable) {} }.start() }

private val dateFmt = SimpleDateFormat("EEE d MMM yyyy", Locale.getDefault())
private val dateTimeFmt = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault())
private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
fun date(ms: Long): String = synchronized(dateFmt) { dateFmt.format(Date(ms)) }
fun dateTime(ms: Long): String = synchronized(dateTimeFmt) { dateTimeFmt.format(Date(ms)) }
fun time(ms: Long): String = synchronized(timeFmt) { timeFmt.format(Date(ms)) }

fun size(b: Long): String {
    if (b < 1024) return "$b B"
    val units = listOf("KB", "MB", "GB", "TB")
    var v = b / 1024.0
    var i = 0
    while (v >= 1024 && i < units.size - 1) { v /= 1024; i++ }
    return String.format(Locale.US, if (v >= 100) "%.0f %s" else "%.1f %s", v, units[i])
}

fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

/** A Kotlin string as a JavaScript string literal. */
fun jsStr(s: String): String = JSONObject.quote(s)
