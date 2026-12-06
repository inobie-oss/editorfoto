package com.example.editorfoto

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog

val ACCENT_COLOR = Color.parseColor("#2979FF")

val PALETTE = intArrayOf(
    Color.BLACK, Color.WHITE, Color.parseColor("#6B6B6B"),
    Color.parseColor("#E53935"), Color.parseColor("#FDD835"),
    Color.parseColor("#43A047"), Color.parseColor("#1E88E5"),
    Color.parseColor("#8E24AA")
)

fun Context.dp(v: Int): Int = TypedValue.applyDimension(
    TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
).toInt()

fun Context.label(text: String, size: Float = 12f, color: Int = Color.WHITE): TextView {
    val t = TextView(this)
    t.text = text
    t.textSize = size
    t.setTextColor(color)
    return t
}

fun Context.hint(text: String): View {
    val t = label(text, 12f, Color.parseColor("#BBBBBB"))
    t.setPadding(0, 0, 0, dp(4))
    return t
}

fun styleChip(t: TextView, active: Boolean) {
    t.setBackgroundColor(if (active) Color.WHITE else Color.parseColor("#2A2A2A"))
    t.setTextColor(if (active) Color.BLACK else Color.WHITE)
}

fun Context.chip(text: String, active: Boolean, onClick: (TextView) -> Unit): TextView {
    val t = TextView(this)
    t.text = text
    t.textSize = 13f
    t.gravity = Gravity.CENTER
    t.setPadding(dp(12), dp(8), dp(12), dp(8))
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

// palet warna; warna 0 = "tanpa warna" (tombol ✕)
fun Context.palette(withNone: Boolean, current: Int, onPick: (Int) -> Unit): View {
    val rowV = LinearLayout(this)
    rowV.gravity = Gravity.CENTER_VERTICAL
    val dots = ArrayList<Pair<Int, TextView>>()
    fun refresh(cur: Int) {
        for ((col, v) in dots) {
            val bg = v.background as GradientDrawable
            bg.setStroke(dp(if (col == cur) 3 else 1), if (col == cur) ACCENT_COLOR else Color.WHITE)
        }
    }
    val list = if (withNone) listOf(0) + PALETTE.toList() else PALETTE.toList()
    for (col in list) {
        val v = TextView(this)
        v.gravity = Gravity.CENTER
        v.textSize = 12f
        v.setTextColor(Color.WHITE)
        if (col == 0) v.text = "✕"
        val bg = GradientDrawable()
        bg.shape = GradientDrawable.OVAL
        bg.setColor(if (col == 0) Color.parseColor("#333333") else col)
        v.background = bg
        v.setOnClickListener { onPick(col); refresh(col) }
        dots.add(col to v)
        val lp = LinearLayout.LayoutParams(dp(26), dp(26))
        lp.setMargins(dp(2), dp(3), dp(2), dp(3))
        rowV.addView(v, lp)
    }
    refresh(current)
    return rowV
}

fun Context.labeled(text: String, content: View): View {
    val r = LinearLayout(this)
    r.gravity = Gravity.CENTER_VERTICAL
    r.addView(label(text, 12f), LinearLayout.LayoutParams(dp(54), ViewGroup.LayoutParams.WRAP_CONTENT))
    r.addView(content)
    return r
}

fun Context.slider(
    text: String, lo: Int, hi: Int, cur: Int, unit: String,
    onStart: () -> Unit, onChange: (Int) -> Unit
): View {
    val tv = label("$text: $cur$unit", 12f)
    val sb = SeekBar(this)
    sb.max = hi - lo
    sb.progress = cur - lo
    sb.progressTintList = ColorStateList.valueOf(Color.WHITE)
    sb.thumbTintList = ColorStateList.valueOf(Color.WHITE)
    sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
            val v = p + lo
            tv.text = "$text: $v$unit"
            if (fromUser) onChange(v)
        }
        override fun onStartTrackingTouch(s: SeekBar?) { onStart() }
        override fun onStopTrackingTouch(s: SeekBar?) {}
    })
    val r = LinearLayout(this)
    r.gravity = Gravity.CENTER_VERTICAL
    r.addView(tv, LinearLayout.LayoutParams(dp(150), ViewGroup.LayoutParams.WRAP_CONTENT))
    r.addView(sb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    return r
}

// panel gelap yang muncul dari bawah
fun Context.sheet(content: View): AlertDialog {
    val box = LinearLayout(this)
    box.orientation = LinearLayout.VERTICAL
    box.setPadding(dp(16), dp(14), dp(16), dp(18))
    box.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    val d = AlertDialog.Builder(this).setView(box).create()
    d.show()
    d.window?.setBackgroundDrawable(ColorDrawable(Color.parseColor("#111111")))
    d.window?.setGravity(Gravity.BOTTOM)
    d.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    return d
}
