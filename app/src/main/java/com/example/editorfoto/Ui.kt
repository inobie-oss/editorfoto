package com.example.editorfoto

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

// ---------- warna tema gelap ----------
val ACCENT_COLOR = Color.parseColor("#1A6BFF")
val C_BG = Color.parseColor("#0D1017")
val C_PANEL = Color.parseColor("#151A23")
val C_PANEL_A = Color.parseColor("#F0151A23")
val C_PANEL2 = Color.parseColor("#1E2531")
val C_BORDER = Color.parseColor("#2C3546")
val C_DIM = Color.parseColor("#8E97A8")
val C_ACCENT_BG = Color.parseColor("#12306A")
val C_CANVAS_BG = Color.parseColor("#0B0E14")

val PALETTE = intArrayOf(
    Color.BLACK, Color.WHITE, Color.parseColor("#6B6B6B"),
    Color.parseColor("#E53935"), Color.parseColor("#FDD835"),
    Color.parseColor("#43A047"), Color.parseColor("#1E88E5"),
    Color.parseColor("#8E24AA"),
    Color.parseColor("#BDBDBD"), Color.parseColor("#FB8C00"),
    Color.parseColor("#EC407A"), Color.parseColor("#C0CA33"),
    Color.parseColor("#00ACC1"), Color.parseColor("#00897B"),
    Color.parseColor("#283593"), Color.parseColor("#6D4C41"),
    Color.parseColor("#FF8A80"), Color.parseColor("#FFE082"),
    Color.parseColor("#A5D6A7"), Color.parseColor("#90CAF9")
)

// warna buatan sendiri (disimpan di perangkat, dipakai di semua palet)
object CustomColors {
    private const val KEY = "custom_colors"
    private fun prefs(c: Context) = c.getSharedPreferences("editor_prefs", Context.MODE_PRIVATE)

    fun list(c: Context): List<Int> {
        val s = prefs(c).getString(KEY, "") ?: ""
        return s.split(",").mapNotNull { it.trim().toIntOrNull() }
    }

    private fun save(c: Context, l: List<Int>) {
        prefs(c).edit().putString(KEY, l.joinToString(",")).apply()
    }

    fun add(c: Context, col: Int) {
        val l = list(c).toMutableList()
        l.remove(col)
        l.add(0, col)
        save(c, l.take(30))
    }

    fun remove(c: Context, col: Int) {
        save(c, list(c).filter { it != col })
    }
}

fun Context.dp(v: Int): Int = TypedValue.applyDimension(
    TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
).toInt()

fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

fun Context.rounded(color: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 0f): GradientDrawable {
    val g = GradientDrawable()
    g.setColor(color)
    g.cornerRadius = dpf(radiusDp)
    if (strokeColor != 0 && strokeDp > 0f) g.setStroke(maxOf(1, dpf(strokeDp).toInt()), strokeColor)
    return g
}

fun Context.label(text: String, size: Float = 12f, color: Int = Color.WHITE): TextView {
    val t = TextView(this)
    t.text = text
    t.textSize = size
    t.setTextColor(color)
    return t
}

fun Context.hint(text: String): View {
    val t = label(text, 12f, C_DIM)
    t.setPadding(dp(2), 0, 0, dp(6))
    return t
}

fun styleChip(t: TextView, active: Boolean) {
    val c = t.context
    t.background = c.rounded(if (active) ACCENT_COLOR else C_PANEL2, 12f, if (active) ACCENT_COLOR else C_BORDER, 1f)
    t.setTextColor(Color.WHITE)
}

fun Context.chip(text: String, active: Boolean, onClick: (TextView) -> Unit): TextView {
    val t = TextView(this)
    t.text = text
    t.textSize = 13f
    t.gravity = Gravity.CENTER
    t.setPadding(dp(14), dp(9), dp(14), dp(9))
    styleChip(t, active)
    t.setOnClickListener { onClick(t) }
    return t
}

fun Context.hbox(): LinearLayout {
    val r = LinearLayout(this)
    r.gravity = Gravity.CENTER_VERTICAL
    r.setPadding(0, dp(4), 0, dp(2))
    return r
}

fun Context.addChip(r: LinearLayout, c: View) {
    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    lp.setMargins(dp(3), 0, dp(3), 0)
    r.addView(c, lp)
}

// tombol bulat berisi ikon (undo, redo, kembali, dst)
fun Context.circleBtn(ic: Ic, onClick: () -> Unit): IconView {
    val v = IconView(this, ic, Color.WHITE)
    v.setPadding(dp(9), dp(9), dp(9), dp(9))
    v.background = rounded(C_PANEL2, 40f, C_BORDER, 1f)
    v.setOnClickListener { onClick() }
    return v
}

// tombol aksi: ikon di atas, teks kecil di bawah
fun Context.actionBtn(ic: Ic, text: String, active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit): View {
    val b = LinearLayout(this)
    b.orientation = LinearLayout.VERTICAL
    b.gravity = Gravity.CENTER
    b.setPadding(dp(10), dp(7), dp(10), dp(6))
    b.background = rounded(if (active) C_ACCENT_BG else Color.TRANSPARENT, 12f, if (active) ACCENT_COLOR else 0, 1f)
    val col = if (active) ACCENT_COLOR else Color.WHITE
    b.addView(IconView(this, ic, col), LinearLayout.LayoutParams(dp(22), dp(22)))
    val t = label(text, 10.5f, col)
    t.gravity = Gravity.CENTER
    b.addView(t, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    b.alpha = if (enabled) 1f else 0.38f
    if (enabled) b.setOnClickListener { onClick() }
    return b
}

// tombol toolbar bawah
class TabBtn(val box: LinearLayout, val icon: IconView, val txt: TextView) {
    fun style(active: Boolean) {
        val c = box.context
        box.background = c.rounded(if (active) C_ACCENT_BG else Color.TRANSPARENT, 16f)
        val col = if (active) ACCENT_COLOR else Color.WHITE
        icon.set(icon.ic, col)
        txt.setTextColor(col)
    }
}

fun Context.tabBtn(ic: Ic, text: String): TabBtn {
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.gravity = Gravity.CENTER
    box.setPadding(0, dp(8), 0, dp(7))
    val icon = IconView(this, ic, Color.WHITE)
    box.addView(icon, LinearLayout.LayoutParams(dp(26), dp(26)))
    val t = label(text, 11.5f)
    t.gravity = Gravity.CENTER
    t.setPadding(0, dp(3), 0, 0)
    box.addView(t, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    val tb = TabBtn(box, icon, t)
    tb.style(false)
    return tb
}

// palet warna: bulatan pertama = warna aktif; warna 0 = "tanpa warna" (tombol ✕).
// urutan: warna aktif, tombol + (pemilih warna lengkap), pipet (opsional), warna saya, warna standar.
// tekan lama warna saya untuk menghapusnya.
fun Context.palette(withNone: Boolean, current: Int, eyedrop: (() -> Unit)? = null, onPick: (Int) -> Unit): View {
    val hs = HorizontalScrollView(this)
    hs.isHorizontalScrollBarEnabled = false
    val rowV = LinearLayout(this)
    rowV.gravity = Gravity.CENTER_VERTICAL
    rowV.setPadding(dp(2), dp(2), dp(2), dp(2))
    var cur = current

    val swatch = TextView(this)
    swatch.gravity = Gravity.CENTER
    swatch.textSize = 13f
    swatch.setTextColor(Color.WHITE)
    fun paintSwatch(col: Int) {
        cur = col
        val bg = GradientDrawable()
        bg.shape = GradientDrawable.OVAL
        bg.setColor(if (col == 0) C_PANEL2 else col)
        bg.setStroke(dp(3), ACCENT_COLOR)
        swatch.background = bg
        swatch.text = if (col == 0) "✕" else ""
    }
    paintSwatch(current)
    val slp = LinearLayout.LayoutParams(dp(34), dp(34))
    slp.setMargins(dp(2), 0, dp(8), 0)
    rowV.addView(swatch, slp)

    val customBox = LinearLayout(this)
    customBox.gravity = Gravity.CENTER_VERTICAL

    fun dot(col: Int, custom: Boolean): View {
        val v = TextView(this)
        v.gravity = Gravity.CENTER
        v.textSize = 12f
        v.setTextColor(Color.WHITE)
        if (col == 0) v.text = "✕"
        val bg = GradientDrawable()
        bg.shape = GradientDrawable.OVAL
        bg.setColor(if (col == 0) C_PANEL2 else col)
        bg.setStroke(dp(1), Color.parseColor("#4A5568"))
        v.background = bg
        v.setOnClickListener {
            onPick(col)
            paintSwatch(col)
        }
        if (custom) {
            v.setOnLongClickListener {
                CustomColors.remove(this, col)
                customBox.removeView(v)
                Toast.makeText(this, "Warna dihapus dari palet", Toast.LENGTH_SHORT).show()
                true
            }
        }
        val lp = LinearLayout.LayoutParams(dp(28), dp(28))
        lp.setMargins(dp(3), dp(3), dp(3), dp(3))
        v.layoutParams = lp
        return v
    }

    // tombol + : pemilih warna lengkap (hue / kepekatan / kecerahan / kode hex)
    val plus = TextView(this)
    plus.text = "+"
    plus.textSize = 20f
    plus.gravity = Gravity.CENTER
    plus.setTextColor(Color.WHITE)
    plus.background = rounded(C_PANEL2, 20f, ACCENT_COLOR, 1.5f)
    plus.setOnClickListener {
        colorDialog(if (cur == 0) Color.WHITE else cur) { col, save ->
            onPick(col)
            paintSwatch(col)
            if (save) {
                val had = CustomColors.list(this).contains(col)
                CustomColors.add(this, col)
                if (!had) customBox.addView(dot(col, true), 0)
            }
        }
    }
    val plp = LinearLayout.LayoutParams(dp(34), dp(34))
    plp.setMargins(dp(3), 0, dp(3), 0)
    rowV.addView(plus, plp)

    if (eyedrop != null) {
        val eb = IconView(this, Ic.DROPPER, Color.WHITE)
        eb.setPadding(dp(8), dp(8), dp(8), dp(8))
        eb.background = rounded(C_PANEL2, 20f, C_BORDER, 1f)
        eb.setOnClickListener { eyedrop() }
        val elp = LinearLayout.LayoutParams(dp(34), dp(34))
        elp.setMargins(dp(3), 0, dp(3), 0)
        rowV.addView(eb, elp)
    }

    for (col in CustomColors.list(this)) customBox.addView(dot(col, true))
    rowV.addView(customBox)

    val div = View(this)
    div.setBackgroundColor(C_BORDER)
    val dlp = LinearLayout.LayoutParams(dp(1), dp(24))
    dlp.setMargins(dp(8), 0, dp(8), 0)
    rowV.addView(div, dlp)

    val list = if (withNone) listOf(0) + PALETTE.toList() else PALETTE.toList()
    for (col in list) rowV.addView(dot(col, false))

    hs.addView(rowV)
    return hs
}

// pemilih warna lengkap: tiga slider (warna, kepekatan, kecerahan) + kode hex.
// onApply(warna, simpanKePalet)
fun Context.colorDialog(initial: Int, onApply: (Int, Boolean) -> Unit) {
    val hsv = FloatArray(3)
    Color.colorToHSV(initial, hsv)
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.addView(label("Pilih warna", 18f))

    val preview = View(this)
    val hex = EditText(this)
    hex.setTextColor(Color.WHITE)
    hex.setHintTextColor(C_DIM)
    hex.hint = "RRGGBB"
    hex.background = rounded(C_PANEL2, 12f, C_BORDER, 1f)
    hex.setPadding(dp(12), dp(8), dp(12), dp(8))
    hex.setSingleLine(true)
    hex.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    hex.filters = arrayOf(InputFilter.LengthFilter(6))

    fun track(colors: IntArray): GradientDrawable {
        val g = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors)
        g.cornerRadius = dpf(7f)
        g.setSize(dp(240), dp(14))
        g.setStroke(dp(1), C_BORDER)
        return g
    }
    val hueTrack = track(IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f)) })
    val satTrack = track(intArrayOf(Color.WHITE, Color.RED))
    val valTrack = track(intArrayOf(Color.BLACK, Color.RED))
    fun bar(max: Int, tr: GradientDrawable): SeekBar {
        val sb = SeekBar(this)
        sb.max = max
        sb.progressDrawable = tr
        sb.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        return sb
    }
    val hueSb = bar(360, hueTrack)
    val satSb = bar(100, satTrack)
    val valSb = bar(100, valTrack)

    var updating = false
    fun sync(setHex: Boolean) {
        updating = true
        val c = Color.HSVToColor(hsv)
        hueSb.progress = hsv[0].toInt().coerceIn(0, 360)
        satSb.progress = (hsv[1] * 100).toInt().coerceIn(0, 100)
        valSb.progress = (hsv[2] * 100).toInt().coerceIn(0, 100)
        satTrack.setColors(intArrayOf(Color.HSVToColor(floatArrayOf(hsv[0], 0f, hsv[2])), Color.HSVToColor(floatArrayOf(hsv[0], 1f, hsv[2]))))
        valTrack.setColors(intArrayOf(Color.BLACK, Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], 1f))))
        preview.background = rounded(c, 14f, C_BORDER, 1f)
        if (setHex) hex.setText(String.format("%06X", c and 0xFFFFFF))
        updating = false
    }
    fun listen(sb: SeekBar, apply: (Int) -> Unit) {
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser && !updating) {
                    apply(p)
                    sync(true)
                }
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }
    listen(hueSb) { hsv[0] = it.toFloat() }
    listen(satSb) { hsv[1] = it / 100f }
    listen(valSb) { hsv[2] = it / 100f }

    hex.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
        override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) {
            if (updating) return
            val t = s?.toString() ?: return
            if (t.length == 6) {
                try {
                    Color.colorToHSV(Color.parseColor("#" + t), hsv)
                    sync(false)
                } catch (e: Exception) {
                }
            }
        }
    })

    val prow = hbox()
    prow.addView(preview, LinearLayout.LayoutParams(0, dp(44), 1f))
    val hl = label("#", 16f, C_DIM)
    hl.setPadding(dp(12), 0, dp(4), 0)
    prow.addView(hl)
    prow.addView(hex, LinearLayout.LayoutParams(dp(110), ViewGroup.LayoutParams.WRAP_CONTENT))
    val plp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    plp.topMargin = dp(12)
    box.addView(prow, plp)

    fun addBar(name: String, sb: SeekBar) {
        val l = label(name, 12f, C_DIM)
        l.setPadding(dp(2), dp(10), 0, 0)
        box.addView(l)
        box.addView(sb, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    addBar("Warna", hueSb)
    addBar("Kepekatan", satSb)
    addBar("Kecerahan", valSb)

    var dlg: AlertDialog? = null
    val row = hbox()
    row.gravity = Gravity.END
    row.setPadding(0, dp(14), 0, 0)
    addChip(row, chip("Batal", false) { dlg?.dismiss() })
    addChip(row, chip("Pakai", false) {
        dlg?.dismiss()
        onApply(Color.HSVToColor(hsv), false)
    })
    addChip(row, chip("Simpan ke palet", true) {
        dlg?.dismiss()
        onApply(Color.HSVToColor(hsv), true)
    })
    box.addView(row)
    sync(true)
    dlg = sheet(box)
}

fun Context.labeled(text: String, content: View): View {
    val r = LinearLayout(this)
    r.gravity = Gravity.CENTER_VERTICAL
    r.addView(label(text, 12f, C_DIM), LinearLayout.LayoutParams(dp(54), ViewGroup.LayoutParams.WRAP_CONTENT))
    r.addView(content, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    return r
}

fun Context.slider(
    text: String, lo: Int, hi: Int, cur: Int, unit: String,
    onStart: () -> Unit, onChange: (Int) -> Unit
): View {
    val tv = label("$text • $cur$unit", 12.5f)
    val sb = SeekBar(this)
    sb.max = hi - lo
    sb.progress = cur - lo
    sb.progressTintList = ColorStateList.valueOf(ACCENT_COLOR)
    sb.progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#3A4254"))
    sb.thumbTintList = ColorStateList.valueOf(Color.WHITE)
    sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
            val v = p + lo
            tv.text = "$text • $v$unit"
            if (fromUser) onChange(v)
        }
        override fun onStartTrackingTouch(s: SeekBar?) { onStart() }
        override fun onStopTrackingTouch(s: SeekBar?) {}
    })
    val r = LinearLayout(this)
    r.gravity = Gravity.CENTER_VERTICAL
    r.addView(tv, LinearLayout.LayoutParams(dp(132), ViewGroup.LayoutParams.WRAP_CONTENT))
    r.addView(sb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    return r
}

// panel gelap yang muncul dari bawah
fun Context.sheet(content: View): AlertDialog {
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.setPadding(dp(18), dp(16), dp(18), dp(20))
    box.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    val d = AlertDialog.Builder(this).setView(box).create()
    d.show()
    val bg = GradientDrawable()
    bg.setColor(C_PANEL)
    val r = dpf(22f)
    bg.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
    bg.setStroke(dp(1), C_BORDER)
    d.window?.setBackgroundDrawable(bg)
    d.window?.setGravity(Gravity.BOTTOM)
    d.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    return d
}

// daftar pilihan (pengganti AlertDialog.setItems)
fun Context.menuSheet(title: String, items: List<String>, onPick: (Int) -> Unit) {
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.addView(label(title, 18f))
    var dlg: AlertDialog? = null
    for ((i, s) in items.withIndex()) {
        val t = label(s, 15f)
        t.setPadding(dp(16), dp(14), dp(16), dp(14))
        t.background = rounded(C_PANEL2, 14f, C_BORDER, 1f)
        t.setOnClickListener {
            dlg?.dismiss()
            onPick(i)
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(10)
        box.addView(t, lp)
    }
    dlg = sheet(box)
}

fun Context.confirmSheet(title: String, message: String, okText: String, onOk: () -> Unit) {
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.addView(label(title, 18f))
    val m = label(message, 14f, C_DIM)
    m.setPadding(0, dp(8), 0, dp(6))
    box.addView(m)
    var dlg: AlertDialog? = null
    val row = hbox()
    row.gravity = Gravity.END
    row.setPadding(0, dp(12), 0, 0)
    addChip(row, chip("Batal", false) { dlg?.dismiss() })
    addChip(row, chip(okText, true) {
        dlg?.dismiss()
        onOk()
    })
    box.addView(row)
    dlg = sheet(box)
}

fun Context.inputSheet(title: String, initial: String, hintText: String, multiline: Boolean, onOk: (String) -> Unit) {
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.addView(label(title, 18f))
    val input = EditText(this)
    input.setText(initial)
    input.hint = hintText
    input.setTextColor(Color.WHITE)
    input.setHintTextColor(C_DIM)
    input.background = rounded(C_PANEL2, 12f, C_BORDER, 1f)
    input.setPadding(dp(14), dp(12), dp(14), dp(12))
    input.inputType = if (multiline) (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE) else InputType.TYPE_CLASS_TEXT
    input.setSelection(input.text.length)
    val ilp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    ilp.topMargin = dp(12)
    box.addView(input, ilp)
    var dlg: AlertDialog? = null
    val row = hbox()
    row.gravity = Gravity.END
    row.setPadding(0, dp(12), 0, 0)
    addChip(row, chip("Batal", false) { dlg?.dismiss() })
    addChip(row, chip("OK", true) {
        dlg?.dismiss()
        onOk(input.text.toString())
    })
    box.addView(row)
    val shown = sheet(box)
    dlg = shown
    input.requestFocus()
    shown.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
}
