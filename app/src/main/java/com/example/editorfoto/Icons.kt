package com.example.editorfoto

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class Ic {
    BACK, UNDO, REDO, EXPORT, BRUSH, ERASER, SHAPE, TEXT, BUCKET, SELECT, LAYERS, ANIM,
    PLAY, PAUSE, DIAMOND, GEAR, PLUS, SEARCH, HOME, EDIT, MORE, DROPPER, TRASH, CHECK,
    MOVE, INVERT, COPY, FOLDER, VECTOR, TRI_DOWN, TRI_RIGHT, CLOSE, CLOSEPATH, EYE, EYE_OFF, MERGE, GRID
}

// Ikon digambar langsung dengan Canvas pada kotak 24 x 24, jadi tidak perlu file gambar.
class IconView(ctx: Context, var ic: Ic, var tint: Int = Color.WHITE) : View(ctx) {

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        stroke.style = Paint.Style.STROKE
        stroke.strokeCap = Paint.Cap.ROUND
        stroke.strokeJoin = Paint.Join.ROUND
        fillP.style = Paint.Style.FILL
        fillP.strokeJoin = Paint.Join.ROUND
    }

    fun set(newIc: Ic, newTint: Int) {
        ic = newIc
        tint = newTint
        invalidate()
    }

    companion object {
        private val cache = HashMap<String, Path>()

        // format path: perintah dipisah spasi, contoh "M 5 12 L 19 12 Z" (M, L, Q, C, Z)
        fun path(d: String): Path {
            val hit = cache[d]
            if (hit != null) return hit
            val p = Path()
            val t = d.trim().split(" ").filter { it.isNotEmpty() }
            var i = 0
            fun f(): Float {
                val v = t[i].toFloat()
                i++
                return v
            }
            while (i < t.size) {
                when (t[i]) {
                    "M" -> { i++; val x = f(); val y = f(); p.moveTo(x, y) }
                    "L" -> { i++; val x = f(); val y = f(); p.lineTo(x, y) }
                    "Q" -> { i++; val a = f(); val b = f(); val x = f(); val y = f(); p.quadTo(a, b, x, y) }
                    "C" -> { i++; val a = f(); val b = f(); val c = f(); val e = f(); val x = f(); val y = f(); p.cubicTo(a, b, c, e, x, y) }
                    "Z" -> { i++; p.close() }
                    else -> i++
                }
            }
            cache[d] = p
            return p
        }
    }

    private fun s(c: Canvas, d: String) { c.drawPath(path(d), stroke) }
    private fun f(c: Canvas, d: String) { c.drawPath(path(d), fillP) }

    override fun onDraw(c: Canvas) {
        val aw = width - paddingLeft - paddingRight
        val ah = height - paddingTop - paddingBottom
        if (aw <= 0 || ah <= 0) return
        val k = min(aw, ah) / 24f
        stroke.color = tint
        fillP.color = tint
        stroke.strokeWidth = 2f
        c.save()
        c.translate(paddingLeft + (aw - 24f * k) / 2f, paddingTop + (ah - 24f * k) / 2f)
        c.scale(k, k)
        draw24(c)
        c.restore()
    }

    private fun draw24(c: Canvas) {
        when (ic) {
            Ic.BACK -> s(c, "M 19 12 L 5 12 M 11 6 L 5 12 L 11 18")
            Ic.UNDO -> undoShape(c)
            Ic.REDO -> {
                c.save()
                c.scale(-1f, 1f, 12f, 12f)
                undoShape(c)
                c.restore()
            }
            Ic.EXPORT -> s(c, "M 12 4 L 12 15 M 7 10.5 L 12 15.5 L 17 10.5 M 5 19.5 L 19 19.5")
            Ic.BRUSH -> {
                stroke.strokeWidth = 3.2f
                s(c, "M 19.5 4.5 L 11.5 12.5")
                stroke.strokeWidth = 2f
                f(c, "M 10 13.5 C 8 13 6.5 15 6.5 17 C 6.5 18.5 5.5 19.5 4 19.5 C 7 21 11 20.5 12.5 17.5 C 13.2 16 12.5 14.5 10 13.5 Z")
            }
            Ic.ERASER -> s(c, "M 4 15 L 13 6 L 19.5 12.5 L 12 20 L 8 20 Z M 8.5 10.5 L 15.5 17.5")
            Ic.SHAPE -> s(c, "M 6 4.5 L 18 4.5 Q 19.5 4.5 19.5 6 L 19.5 18 Q 19.5 19.5 18 19.5 L 6 19.5 Q 4.5 19.5 4.5 18 L 4.5 6 Q 4.5 4.5 6 4.5 Z")
            Ic.TEXT -> s(c, "M 5 6 L 19 6 M 12 6 L 12 19 M 9 19 L 15 19")
            Ic.BUCKET -> {
                s(c, "M 5 12 L 11 5.5 L 19 13 L 12.5 19.5 Z M 11 5.5 C 11 3 8 3 8 5.5 L 8 9")
                c.drawCircle(20f, 18.5f, 1.7f, fillP)
            }
            Ic.SELECT -> {
                stroke.pathEffect = DashPathEffect(floatArrayOf(2.6f, 2.6f), 0f)
                s(c, "M 5 5 L 19 5 L 19 19 L 5 19 Z")
                stroke.pathEffect = null
            }
            Ic.LAYERS -> s(c, "M 12 3.5 L 21 8.5 L 12 13.5 L 3 8.5 Z M 3 12.5 L 12 17.5 L 21 12.5 M 3 16 L 12 21 L 21 16")
            Ic.ANIM -> s(c, "M 4.5 19.5 L 14 10 M 17 2.5 L 17 9.5 M 13.5 6 L 20.5 6 M 20 13 L 20 17 M 18 15 L 22 15")
            Ic.PLAY -> f(c, "M 7 4.5 L 19.5 12 L 7 19.5 Z")
            Ic.PAUSE -> {
                c.drawRect(6f, 4.5f, 10.5f, 19.5f, fillP)
                c.drawRect(13.5f, 4.5f, 18f, 19.5f, fillP)
            }
            Ic.DIAMOND -> f(c, "M 12 2.5 L 19 12 L 12 21.5 L 5 12 Z")
            Ic.GEAR -> {
                for (i in 0 until 8) {
                    val a = i * Math.PI / 4.0
                    val ca = cos(a).toFloat()
                    val sa = sin(a).toFloat()
                    c.drawLine(12f + ca * 7.8f, 12f + sa * 7.8f, 12f + ca * 10f, 12f + sa * 10f, stroke)
                }
                c.drawCircle(12f, 12f, 6.2f, stroke)
                c.drawCircle(12f, 12f, 2.4f, stroke)
            }
            Ic.PLUS -> s(c, "M 12 5 L 12 19 M 5 12 L 19 12")
            Ic.SEARCH -> {
                c.drawCircle(10.5f, 10.5f, 6.2f, stroke)
                s(c, "M 15.2 15.2 L 20 20")
            }
            Ic.HOME -> f(c, "M 3.5 11.5 L 12 4 L 20.5 11.5 L 18.5 11.5 L 18.5 20 L 14 20 L 14 14.5 L 10 14.5 L 10 20 L 5.5 20 L 5.5 11.5 Z")
            Ic.EDIT -> s(c, "M 5 19 L 5.8 15 L 16.5 4.5 L 19.5 7.5 L 9 18.2 Z M 14 7 L 17 10 M 4 22 L 20 22")
            Ic.MORE -> {
                c.drawCircle(6f, 12f, 1.9f, fillP)
                c.drawCircle(12f, 12f, 1.9f, fillP)
                c.drawCircle(18f, 12f, 1.9f, fillP)
            }
            Ic.DROPPER -> s(c, "M 14 6 L 18 10 M 16 4 L 20 8 M 12.5 7.5 L 5.5 14.5 L 5 19 L 9.5 18.5 L 16.5 11.5")
            Ic.TRASH -> s(c, "M 4.5 7 L 19.5 7 M 9 7 L 9 4.5 L 15 4.5 L 15 7 M 6.5 7 L 7.5 20 L 16.5 20 L 17.5 7 M 10.5 10.5 L 10.5 16.5 M 13.5 10.5 L 13.5 16.5")
            Ic.CHECK -> s(c, "M 5 12.5 L 10 17.5 L 19 7")
            Ic.MOVE -> s(c, "M 12 3 L 12 21 M 3 12 L 21 12 M 9 6 L 12 3 L 15 6 M 9 18 L 12 21 L 15 18 M 6 9 L 3 12 L 6 15 M 18 9 L 21 12 L 18 15")
            Ic.INVERT -> s(c, "M 4 8 L 19 8 M 15 4 L 19 8 L 15 12 M 20 16 L 5 16 M 9 12 L 5 16 L 9 20")
            Ic.COPY -> s(c, "M 9 8.5 L 19 8.5 L 19 19 L 9 19 Z M 5 15 L 5 5 L 15 5")
            Ic.FOLDER -> s(c, "M 3.5 6.5 L 9.5 6.5 L 12 9 L 20.5 9 L 20.5 19 L 3.5 19 Z")
            Ic.VECTOR -> {
                s(c, "M 4.5 18 L 10 7 L 15 15 L 19.5 5")
                val xs = floatArrayOf(4.5f, 10f, 15f, 19.5f)
                val ys = floatArrayOf(18f, 7f, 15f, 5f)
                for (i in xs.indices) c.drawRect(xs[i] - 1.9f, ys[i] - 1.9f, xs[i] + 1.9f, ys[i] + 1.9f, fillP)
            }
            Ic.TRI_DOWN -> f(c, "M 6 9 L 18 9 L 12 16 Z")
            Ic.TRI_RIGHT -> f(c, "M 9 6 L 16 12 L 9 18 Z")
            Ic.CLOSE -> s(c, "M 6 6 L 18 18 M 18 6 L 6 18")
            Ic.CLOSEPATH -> s(c, "M 5 18 L 12 5 L 19 18 Z")
            Ic.EYE -> {
                s(c, "M 2.5 12 Q 12 2 21.5 12 Q 12 22 2.5 12 Z")
                c.drawCircle(12f, 12f, 3.2f, stroke)
            }
            Ic.EYE_OFF -> {
                s(c, "M 2.5 12 Q 12 2 21.5 12 Q 12 22 2.5 12 Z")
                c.drawCircle(12f, 12f, 3.2f, stroke)
                s(c, "M 4.5 20 L 19.5 4")
            }
            Ic.GRID -> s(c, "M 4.5 4.5 L 19.5 4.5 L 19.5 19.5 L 4.5 19.5 Z M 9.5 4.5 L 9.5 19.5 M 14.5 4.5 L 14.5 19.5 M 4.5 9.5 L 19.5 9.5 M 4.5 14.5 L 19.5 14.5")
            Ic.MERGE -> s(c, "M 4 4 L 14 4 L 14 14 L 4 14 Z M 10 10 L 20 10 L 20 20 L 10 20 Z")
        }
    }

    private fun undoShape(c: Canvas) {
        s(c, "M 4 10 L 14 10 C 18 10 20.5 12.5 20.5 15.5 C 20.5 18.5 18 20.5 14.5 20.5 L 9 20.5 M 8.5 5.5 L 4 10 L 8.5 14.5")
    }
}
