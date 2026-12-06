package com.example.editorfoto

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private val ACCENT_COLOR = Color.parseColor("#2979FF")

enum class Tool { BRUSH, ERASER, SHAPE, TEXT, FILL }
enum class OType { RECT, CIRCLE, LINE, TEXT }

// Objek yang masih bisa diedit (shape & teks). warna 0 = tanpa warna.
data class Obj(
    val type: OType,
    var cx: Float, var cy: Float, var w: Float, var h: Float,
    var fill: Int = Color.BLACK,
    var stroke: Int = 0,
    var strokeW: Float = 8f,
    var shadow: Boolean = false,
    var flip: Boolean = false,
    var text: String = "",
    var textSize: Float = 96f,
    var bold: Boolean = false,
    var italic: Boolean = false
)

class Snap(val bmp: Bitmap, val objs: List<Obj>)

// ================= Kanvas =================
class CanvasView(ctx: Context) : View(ctx) {

    var tool = Tool.BRUSH
    var shapeType = OType.RECT
    var color = Color.BLACK
    var brushSize = 12f
    var eraserSize = 30f

    var onHistoryChanged: (() -> Unit)? = null
    var onSelectionChanged: (() -> Unit)? = null
    var onRequestText: ((Float, Float) -> Unit)? = null

    var selected: Obj? = null
        private set

    private val d = resources.displayMetrics.density
    private var bitmap: Bitmap = blank(1080, 1440)
    private var canvas = Canvas(bitmap)
    private val objs = ArrayList<Obj>()
    private val undoStack = ArrayList<Snap>()
    private val redoStack = ArrayList<Snap>()
    private var pending: Snap? = null

    private enum class G { NONE, PAINT, CREATE, MOVE, TL, BR, BL, TAP_TEXT }
    private var g = G.NONE
    private val path = Path()
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downSX = 0f
    private var downSY = 0f
    private var curX = 0f
    private var curY = 0f
    private var grabX = 0f
    private var grabY = 0f
    private var moved = false
    private var startObj: Obj? = null
    private var startRect = RectF()

    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

    private fun blank(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(b).drawColor(Color.WHITE)
        return b
    }

    // ---------- riwayat (undo/redo) ----------
    private fun snap() = Snap(bitmap, objs.map { it.copy() })

    fun canUndo() = undoStack.isNotEmpty()
    fun canRedo() = redoStack.isNotEmpty()

    fun pushUndo() {
        undoStack.add(snap())
        if (undoStack.size > 15) undoStack.removeAt(0)
        redoStack.clear()
        onHistoryChanged?.invoke()
    }

    // bitmap dasar tidak pernah diubah langsung: salin dulu agar snapshot aman
    private fun beginBaseEdit() {
        pushUndo()
        bitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        canvas = Canvas(bitmap)
    }

    private fun restore(s: Snap) {
        bitmap = s.bmp
        canvas = Canvas(bitmap)
        objs.clear()
        objs.addAll(s.objs.map { it.copy() })
        selected = null
        invalidate()
        onHistoryChanged?.invoke()
        onSelectionChanged?.invoke()
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.add(snap())
        restore(undoStack.removeAt(undoStack.size - 1))
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(snap())
        restore(redoStack.removeAt(redoStack.size - 1))
    }

    private fun commitPending() {
        pending?.let {
            undoStack.add(it)
            if (undoStack.size > 15) undoStack.removeAt(0)
            redoStack.clear()
            onHistoryChanged?.invoke()
        }
        pending = null
    }

    // ---------- gambar & objek ----------
    fun setImage(src: Bitmap) {
        val s = min(1f, 1600f / max(src.width, src.height))
        val w = (src.width * s).toInt()
        val h = (src.height * s).toInt()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.WHITE)
        c.drawBitmap(Bitmap.createScaledBitmap(src, w, h, true), 0f, 0f, null)
        bitmap = b
        canvas = Canvas(bitmap)
        objs.clear()
        undoStack.clear(); redoStack.clear()
        selected = null
        invalidate()
        onHistoryChanged?.invoke()
        onSelectionChanged?.invoke()
    }

    fun clearAll() {
        beginBaseEdit()
        canvas.drawColor(Color.WHITE)
        objs.clear()
        select(null)
    }

    // gabungkan shape/teks ke gambar (dipakai sebelum brush, penghapus, cat)
    fun commitObjects() {
        if (objs.isEmpty()) { select(null); return }
        beginBaseEdit()
        for (o in objs) drawObj(canvas, o)
        objs.clear()
        select(null)
    }

    fun renderFinal(): Bitmap {
        val b = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(b)
        for (o in objs) drawObj(c, o)
        return b
    }

    fun select(o: Obj?) {
        val changed = selected !== o
        selected = o
        invalidate()
        if (changed) onSelectionChanged?.invoke()
    }

    fun addText(t: String, x: Float, y: Float) {
        pushUndo()
        val o = Obj(OType.TEXT, x, y, 0f, 0f, fill = color, text = t)
        objs.add(o)
        select(o)
    }

    fun editSelected(snapshot: Boolean, block: (Obj) -> Unit) {
        val o = selected ?: return
        if (snapshot) pushUndo()
        block(o)
        invalidate()
    }

    fun deleteSelected() {
        val o = selected ?: return
        pushUndo()
        objs.removeAll { it === o }
        select(null)
    }

    // ---------- geometri ----------
    private fun updateDst() {
        val s = min(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        val w = bitmap.width * s
        val h = bitmap.height * s
        val l = (width - w) / 2f
        val t = (height - h) / 2f
        dst.set(l, t, l + w, t + h)
    }

    private fun scl() = dst.width() / bitmap.width
    private fun toBmpX(x: Float) = (x - dst.left) / dst.width() * bitmap.width
    private fun toBmpY(y: Float) = (y - dst.top) / dst.height() * bitmap.height

    private fun textPaint(o: Obj): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.textSize = o.textSize
        val st = if (o.bold && o.italic) Typeface.BOLD_ITALIC
        else if (o.bold) Typeface.BOLD
        else if (o.italic) Typeface.ITALIC
        else Typeface.NORMAL
        p.typeface = Typeface.create(Typeface.DEFAULT, st)
        return p
    }

    private fun rectOf(o: Obj): RectF {
        if (o.type == OType.TEXT) {
            val p = textPaint(o)
            val lines = o.text.split("\n")
            val tw = lines.maxOf { p.measureText(it) }
            val fm = p.fontMetrics
            val th = (fm.descent - fm.ascent) * lines.size
            return RectF(o.cx - tw / 2, o.cy - th / 2, o.cx + tw / 2, o.cy + th / 2)
        }
        return RectF(o.cx - o.w / 2, o.cy - o.h / 2, o.cx + o.w / 2, o.cy + o.h / 2)
    }

    private fun screenRect(o: Obj): RectF {
        val r = rectOf(o)
        val sc = scl()
        val pad = 6 * d
        return RectF(
            dst.left + r.left * sc - pad, dst.top + r.top * sc - pad,
            dst.left + r.right * sc + pad, dst.top + r.bottom * sc + pad
        )
    }

    private fun distToSeg(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        val l2 = dx * dx + dy * dy
        val t = if (l2 == 0f) 0f else (((px - x1) * dx + (py - y1) * dy) / l2).coerceIn(0f, 1f)
        return hypot(px - (x1 + t * dx), py - (y1 + t * dy))
    }

    private fun hitObject(bx: Float, by: Float): Obj? {
        val tol = 12 * d / scl()
        for (i in objs.indices.reversed()) {
            val o = objs[i]
            val r = rectOf(o)
            if (o.type == OType.LINE) {
                val y1 = if (o.flip) r.bottom else r.top
                val y2 = if (o.flip) r.top else r.bottom
                if (distToSeg(bx, by, r.left, y1, r.right, y2) <= max(tol, o.strokeW / 2 + 8)) return o
            } else if (bx >= r.left - tol && bx <= r.right + tol && by >= r.top - tol && by <= r.bottom + tol) {
                return o
            }
        }
        return null
    }

    private fun hitHandle(o: Obj, sx: Float, sy: Float): G? {
        val r = screenRect(o)
        val rad = 24 * d
        fun near(x: Float, y: Float) = hypot(sx - x, sy - y) <= rad
        return when {
            near(r.right, r.top) -> G.MOVE
            near(r.left, r.bottom) -> G.BL
            near(r.left, r.top) -> G.TL
            near(r.right, r.bottom) -> G.BR
            else -> null
        }
    }

    // ---------- menggambar ----------
    private fun shadow(p: Paint) = p.setShadowLayer(14f, 8f, 8f, Color.argb(160, 0, 0, 0))

    private fun drawObj(c: Canvas, o: Obj) {
        val r = rectOf(o)
        when (o.type) {
            OType.RECT, OType.CIRCLE -> {
                var shadowUsed = false
                if (o.fill != 0) {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG)
                    p.style = Paint.Style.FILL
                    p.color = o.fill
                    if (o.shadow) { shadow(p); shadowUsed = true }
                    if (o.type == OType.RECT) c.drawRect(r, p) else c.drawOval(r, p)
                }
                if (o.stroke != 0 && o.strokeW > 0) {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG)
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = o.strokeW
                    p.strokeJoin = Paint.Join.ROUND
                    p.color = o.stroke
                    if (o.shadow && !shadowUsed) shadow(p)
                    if (o.type == OType.RECT) c.drawRect(r, p) else c.drawOval(r, p)
                }
            }
            OType.LINE -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.style = Paint.Style.STROKE
                p.strokeCap = Paint.Cap.ROUND
                p.strokeWidth = max(1f, o.strokeW)
                p.color = o.stroke
                if (o.shadow) shadow(p)
                val y1 = if (o.flip) r.bottom else r.top
                val y2 = if (o.flip) r.top else r.bottom
                c.drawLine(r.left, y1, r.right, y2, p)
            }
            OType.TEXT -> {
                val p = textPaint(o)
                val fm = p.fontMetrics
                val lh = fm.descent - fm.ascent
                val hasStroke = o.stroke != 0 && o.strokeW > 0
                var y = r.top - fm.ascent
                for (ln in o.text.split("\n")) {
                    val x = o.cx - p.measureText(ln) / 2
                    if (hasStroke) {
                        p.style = Paint.Style.STROKE
                        p.strokeWidth = o.strokeW * 2
                        p.strokeJoin = Paint.Join.ROUND
                        p.color = o.stroke
                        if (o.shadow) shadow(p) else p.clearShadowLayer()
                        c.drawText(ln, x, y, p)
                    }
                    p.style = Paint.Style.FILL
                    p.color = o.fill
                    if (o.shadow && !hasStroke) shadow(p) else p.clearShadowLayer()
                    c.drawText(ln, x, y, p)
                    y += lh
                }
            }
        }
    }

    private fun strokePaint(): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        if (tool == Tool.ERASER) {
            p.strokeWidth = eraserSize
            p.color = Color.WHITE
        } else {
            p.strokeWidth = brushSize
            p.color = color
        }
        return p
    }

    private fun drawHandles(c: Canvas, o: Obj) {
        val r = screenRect(o)
        val dash = Paint(Paint.ANTI_ALIAS_FLAG)
        dash.style = Paint.Style.STROKE
        dash.strokeWidth = 2 * d
        dash.color = ACCENT_COLOR
        dash.pathEffect = DashPathEffect(floatArrayOf(10 * d, 6 * d), 0f)
        c.drawRect(r, dash)

        val rad = 11 * d
        val white = Paint(Paint.ANTI_ALIAS_FLAG)
        white.color = Color.WHITE
        val ring = Paint(Paint.ANTI_ALIAS_FLAG)
        ring.style = Paint.Style.STROKE
        ring.strokeWidth = 2.5f * d
        ring.color = ACCENT_COLOR
        val solid = Paint(Paint.ANTI_ALIAS_FLAG)
        solid.color = ACCENT_COLOR

        // kiri atas & kanan bawah: lingkaran kosong (ubah ukuran bebas)
        for ((x, y) in listOf(r.left to r.top, r.right to r.bottom)) {
            c.drawCircle(x, y, rad, white)
            c.drawCircle(x, y, rad, ring)
        }
        // kiri bawah: titik terisi (kecilkan/besarkan tanpa ubah bentuk)
        c.drawCircle(r.left, r.bottom, rad, solid)
        // kanan atas: ikon geser
        drawMoveIcon(c, r.right, r.top, rad)
    }

    private fun drawMoveIcon(c: Canvas, x: Float, y: Float, r: Float) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.color = Color.WHITE
        c.drawCircle(x, y, r + 3 * d, bg)
        val dark = Color.parseColor("#222222")
        val line = Paint(Paint.ANTI_ALIAS_FLAG)
        line.style = Paint.Style.STROKE
        line.strokeWidth = 2 * d
        line.strokeCap = Paint.Cap.ROUND
        line.color = dark
        val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
        fillP.color = dark
        val a = r * 0.8f
        val ah = r * 0.38f
        c.drawLine(x - a, y, x + a, y, line)
        c.drawLine(x, y - a, x, y + a, line)
        for ((dx, dy) in listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)) {
            val tx = x + dx * a
            val ty = y + dy * a
            val tri = Path()
            tri.moveTo(tx, ty)
            tri.lineTo(tx - dx * ah + dy * ah * 0.8f, ty - dy * ah + dx * ah * 0.8f)
            tri.lineTo(tx - dx * ah - dy * ah * 0.8f, ty - dy * ah - dx * ah * 0.8f)
            tri.close()
            c.drawPath(tri, fillP)
        }
    }

    private fun buildShape(ex: Float, ey: Float): Obj {
        val dx = ex - downX
        val dy = ey - downY
        val o = if (abs(dx) < 40 && abs(dy) < 40) {
            Obj(shapeType, downX, downY, 300f, if (shapeType == OType.LINE) 120f else 300f)
        } else {
            Obj(shapeType, (downX + ex) / 2, (downY + ey) / 2, max(abs(dx), 40f), max(abs(dy), 40f), flip = dx * dy < 0)
        }
        if (shapeType == OType.LINE) {
            o.fill = 0
            o.stroke = color
            o.strokeW = 10f
        } else {
            o.fill = color
        }
        return o
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.parseColor("#E9E9E9"))
        updateDst()
        c.drawBitmap(bitmap, null, dst, bmpPaint)

        val sc = scl()
        c.save()
        c.clipRect(dst)
        c.translate(dst.left, dst.top)
        c.scale(sc, sc)
        for (o in objs) drawObj(c, o)
        if (g == G.PAINT) c.drawPath(path, strokePaint())
        if (g == G.CREATE && (abs(curX - downX) >= 40 || abs(curY - downY) >= 40)) {
            drawObj(c, buildShape(curX, curY))
        }
        c.restore()

        selected?.let { drawHandles(c, it) }
    }

    // ---------- sentuhan ----------
    override fun onTouchEvent(e: MotionEvent): Boolean {
        updateDst()
        val bx = toBmpX(e.x)
        val by = toBmpY(e.y)
        val inside = bx >= 0 && by >= 0 && bx < bitmap.width && by < bitmap.height
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(e.x, e.y, bx, by, inside)
            MotionEvent.ACTION_MOVE -> move(e.x, e.y, bx, by)
            MotionEvent.ACTION_UP -> up(bx, by)
            MotionEvent.ACTION_CANCEL -> { g = G.NONE; path.reset(); pending = null; invalidate() }
        }
        return true
    }

    private fun beginGesture(h: G, o: Obj, bx: Float, by: Float) {
        g = h
        startObj = o.copy()
        val r = rectOf(o)
        startRect = r
        pending = snap()
        val cx = if (h == G.TL || h == G.BL) r.left else r.right
        val cy = if (h == G.TL) r.top else r.bottom
        grabX = bx - cx
        grabY = by - cy
        moved = false
    }

    private fun down(sx: Float, sy: Float, bx: Float, by: Float, inside: Boolean) {
        downX = bx; downY = by; downSX = sx; downSY = sy
        moved = false
        when (tool) {
            Tool.FILL -> if (inside) {
                beginBaseEdit()
                floodFill(bx.toInt(), by.toInt(), color)
                invalidate()
            }
            Tool.BRUSH, Tool.ERASER -> if (inside) {
                g = G.PAINT
                lastX = bx; lastY = by
                path.reset()
                path.moveTo(bx, by)
            }
            Tool.SHAPE, Tool.TEXT -> {
                val sel = selected
                if (sel != null) {
                    val h = hitHandle(sel, sx, sy)
                    if (h != null) { beginGesture(h, sel, bx, by); return }
                }
                val hit = hitObject(bx, by)
                if (hit != null) {
                    select(hit)
                    beginGesture(G.MOVE, hit, bx, by)
                    return
                }
                val had = sel != null
                select(null)
                if (had || !inside) return
                g = if (tool == Tool.SHAPE) G.CREATE else G.TAP_TEXT
            }
        }
    }

    private fun move(sx: Float, sy: Float, bx: Float, by: Float) {
        when (g) {
            G.PAINT -> {
                path.quadTo(lastX, lastY, (bx + lastX) / 2, (by + lastY) / 2)
                lastX = bx; lastY = by
                moved = true
            }
            G.CREATE -> { curX = bx; curY = by }
            G.TAP_TEXT -> if (hypot(sx - downSX, sy - downSY) > 20 * d) g = G.NONE
            G.MOVE, G.TL, G.BR, G.BL -> {
                val o = selected ?: return
                val so = startObj ?: return
                if (!moved) {
                    if (hypot(sx - downSX, sy - downSY) < 6 * d) return
                    moved = true
                    commitPending()
                }
                transform(o, so, g, bx - grabX, by - grabY, bx, by)
            }
            else -> {}
        }
        invalidate()
    }

    private fun transform(o: Obj, so: Obj, h: G, tx: Float, ty: Float, bx: Float, by: Float) {
        val r = startRect
        when (h) {
            G.MOVE -> {
                o.cx = so.cx + (bx - downX)
                o.cy = so.cy + (by - downY)
            }
            G.BL -> {
                // skala seragam terhadap pusat (bentuk tidak berubah)
                val d0 = hypot(r.left - so.cx, r.bottom - so.cy).coerceAtLeast(1f)
                val f = (hypot(tx - so.cx, ty - so.cy) / d0).coerceIn(0.1f, 20f)
                if (o.type == OType.TEXT) {
                    o.textSize = max(10f, so.textSize * f)
                } else {
                    o.w = max(20f, so.w * f)
                    o.h = max(20f, so.h * f)
                }
            }
            G.TL, G.BR -> {
                val ax = if (h == G.TL) r.right else r.left
                val ay = if (h == G.TL) r.bottom else r.top
                if (o.type == OType.TEXT) {
                    val hx = if (h == G.TL) r.left else r.right
                    val hy = if (h == G.TL) r.top else r.bottom
                    val f = (hypot(tx - ax, ty - ay) / hypot(hx - ax, hy - ay).coerceAtLeast(1f)).coerceIn(0.1f, 20f)
                    o.textSize = max(10f, so.textSize * f)
                    o.cx = ax + (so.cx - ax) * f
                    o.cy = ay + (so.cy - ay) * f
                } else {
                    val l = min(tx, ax)
                    val rr = max(tx, ax)
                    val t = min(ty, ay)
                    val b = max(ty, ay)
                    if (rr - l >= 40f && b - t >= 40f) {
                        o.cx = (l + rr) / 2
                        o.cy = (t + b) / 2
                        o.w = rr - l
                        o.h = b - t
                    }
                }
            }
            else -> {}
        }
    }

    private fun up(bx: Float, by: Float) {
        when (g) {
            G.PAINT -> {
                beginBaseEdit()
                val p = strokePaint()
                if (moved) {
                    path.lineTo(lastX, lastY)
                    canvas.drawPath(path, p)
                } else {
                    canvas.drawPoint(downX, downY, p)
                }
                path.reset()
            }
            G.CREATE -> {
                val o = buildShape(bx, by)
                pushUndo()
                objs.add(o)
                select(o)
            }
            G.TAP_TEXT -> onRequestText?.invoke(downX, downY)
            else -> {}
        }
        g = G.NONE
        pending = null
        invalidate()
    }

    // ---------- ember cat ----------
    private fun floodFill(sx: Int, sy: Int, fill: Int) {
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        val target = px[sy * w + sx]
        if (target == fill) return
        val tol = 40

        fun similar(a: Int): Boolean =
            abs(Color.red(a) - Color.red(target)) <= tol &&
            abs(Color.green(a) - Color.green(target)) <= tol &&
            abs(Color.blue(a) - Color.blue(target)) <= tol

        val stack = ArrayDeque<Int>()
        stack.addLast(sx); stack.addLast(sy)
        while (stack.isNotEmpty()) {
            val y = stack.removeLast()
            val x = stack.removeLast()
            var l = x
            while (l >= 0 && px[y * w + l] != fill && similar(px[y * w + l])) l--
            l++
            var r = x
            while (r < w && px[y * w + r] != fill && similar(px[y * w + r])) r++
            r--
            for (i in l..r) px[y * w + i] = fill
            for (ny in intArrayOf(y - 1, y + 1)) {
                if (ny < 0 || ny >= h) continue
                var inRun = false
                for (i in l..r) {
                    val ok = px[ny * w + i] != fill && similar(px[ny * w + i])
                    if (ok && !inRun) { stack.addLast(i); stack.addLast(ny); inRun = true }
                    else if (!ok) inRun = false
                }
            }
        }
        bitmap.setPixels(px, 0, w, 0, 0, w, h)
    }
}

// ================= Activity =================
class MainActivity : AppCompatActivity() {

    private lateinit var cv: CanvasView
    private lateinit var undoBtn: TextView
    private lateinit var redoBtn: TextView
    private lateinit var panel: LinearLayout
    private lateinit var panelScroll: ScrollView
    private val toolButtons = HashMap<Tool, TextView>()
    private val REQ_PICK = 101

    private val colors = intArrayOf(
        Color.BLACK, Color.WHITE, Color.parseColor("#6B6B6B"),
        Color.parseColor("#E53935"), Color.parseColor("#FDD835"),
        Color.parseColor("#43A047"), Color.parseColor("#1E88E5"),
        Color.parseColor("#8E24AA")
    )

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.WHITE)

        // ---- Bar atas ----
        val top = LinearLayout(this)
        top.setBackgroundColor(Color.BLACK)
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(8), dp(4), dp(8), dp(4))
        fun topBtn(label: String, onClick: () -> Unit): TextView {
            val t = TextView(this)
            t.text = label
            t.setTextColor(Color.WHITE)
            t.textSize = 14f
            t.gravity = Gravity.CENTER
            t.setPadding(dp(14), dp(10), dp(14), dp(10))
            t.setOnClickListener { onClick() }
            return t
        }
        top.addView(topBtn("Buka") { pickImage() })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        undoBtn = topBtn("↶ Undo") { cv.undo() }
        redoBtn = topBtn("↷ Redo") { cv.redo() }
        top.addView(undoBtn)
        top.addView(redoBtn)
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(topBtn("Baru") { cv.clearAll() })
        top.addView(topBtn("Simpan") { saveImage() })
        root.addView(top, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        // ---- Kanvas ----
        cv = CanvasView(this)
        cv.onHistoryChanged = { refreshHistory() }
        cv.onSelectionChanged = { refreshPanel() }
        cv.onRequestText = { x, y -> showTextDialog("") { t -> cv.addText(t, x, y) } }
        root.addView(cv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // ---- Bar bawah: panel opsi + tombol tools ----
        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.VERTICAL
        bottom.setBackgroundColor(Color.BLACK)
        bottom.setPadding(dp(8), dp(6), dp(8), dp(8))

        panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panelScroll = ScrollView(this)
        panelScroll.addView(panel)
        bottom.addView(panelScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val toolRow = LinearLayout(this)
        toolRow.weightSum = 5f
        fun toolBtn(t: Tool, label: String) {
            val b = TextView(this)
            b.text = label
            b.textSize = 13f
            b.gravity = Gravity.CENTER
            b.setPadding(0, dp(12), 0, dp(12))
            b.setOnClickListener { selectTool(t) }
            toolButtons[t] = b
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            lp.setMargins(dp(3), dp(6), dp(3), 0)
            toolRow.addView(b, lp)
        }
        toolBtn(Tool.BRUSH, "Brush")
        toolBtn(Tool.ERASER, "Hapus")
        toolBtn(Tool.SHAPE, "Shape")
        toolBtn(Tool.TEXT, "Teks")
        toolBtn(Tool.FILL, "Cat")
        bottom.addView(toolRow)

        root.addView(bottom, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setContentView(root)

        applyTool(Tool.BRUSH)
        refreshHistory()
    }

    // ---------- komponen UI kecil ----------
    private fun styleChip(t: TextView, active: Boolean) {
        t.setBackgroundColor(if (active) Color.WHITE else Color.parseColor("#2A2A2A"))
        t.setTextColor(if (active) Color.BLACK else Color.WHITE)
    }

    private fun chip(label: String, active: Boolean, onClick: (TextView) -> Unit): TextView {
        val t = TextView(this)
        t.text = label
        t.textSize = 13f
        t.gravity = Gravity.CENTER
        t.setPadding(dp(12), dp(8), dp(12), dp(8))
        styleChip(t, active)
        t.setOnClickListener { onClick(t) }
        return t
    }

    private fun row(): LinearLayout {
        val r = LinearLayout(this)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, dp(4), 0, dp(2))
        return r
    }

    private fun addChip(r: LinearLayout, c: TextView) {
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.setMargins(dp(3), 0, dp(3), 0)
        r.addView(c, lp)
    }

    private fun palette(withNone: Boolean, current: Int, onPick: (Int) -> Unit): View {
        val rowV = LinearLayout(this)
        rowV.gravity = Gravity.CENTER_VERTICAL
        val dots = ArrayList<Pair<Int, TextView>>()
        fun refresh(cur: Int) {
            for ((col, v) in dots) {
                val bg = v.background as GradientDrawable
                bg.setStroke(dp(if (col == cur) 3 else 1), if (col == cur) ACCENT_COLOR else Color.WHITE)
            }
        }
        val list = if (withNone) listOf(0) + colors.toList() else colors.toList()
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

    private fun labeled(label: String, content: View): View {
        val r = LinearLayout(this)
        r.gravity = Gravity.CENTER_VERTICAL
        val tv = TextView(this)
        tv.text = label
        tv.setTextColor(Color.WHITE)
        tv.textSize = 12f
        r.addView(tv, LinearLayout.LayoutParams(dp(46), ViewGroup.LayoutParams.WRAP_CONTENT))
        r.addView(content)
        return r
    }

    private fun slider(label: String, lo: Int, hi: Int, cur: Int, onStart: () -> Unit, onChange: (Int) -> Unit): View {
        val tv = TextView(this)
        tv.setTextColor(Color.WHITE)
        tv.textSize = 12f
        tv.text = "$label: $cur px"
        val sb = SeekBar(this)
        sb.max = hi - lo
        sb.progress = cur - lo
        sb.progressTintList = ColorStateList.valueOf(Color.WHITE)
        sb.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val v = p + lo
                tv.text = "$label: $v px"
                if (fromUser) onChange(v)
            }
            override fun onStartTrackingTouch(s: SeekBar?) { onStart() }
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        val r = LinearLayout(this)
        r.gravity = Gravity.CENTER_VERTICAL
        r.addView(tv, LinearLayout.LayoutParams(dp(135), ViewGroup.LayoutParams.WRAP_CONTENT))
        r.addView(sb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return r
    }

    private fun hint(text: String): View {
        val t = TextView(this)
        t.text = text
        t.setTextColor(Color.parseColor("#BBBBBB"))
        t.textSize = 12f
        t.setPadding(0, 0, 0, dp(4))
        return t
    }

    // ---------- panel opsi ----------
    private fun refreshPanel() {
        panel.removeAllViews()
        val lp = panelScroll.layoutParams
        val sel = cv.selected
        if ((cv.tool == Tool.SHAPE || cv.tool == Tool.TEXT) && sel != null) {
            lp.height = dp(190)
            buildObjectPanel(sel)
        } else {
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            when (cv.tool) {
                Tool.BRUSH -> {
                    panel.addView(palette(false, cv.color) { cv.color = it })
                    panel.addView(slider("Brush", 1, 100, cv.brushSize.toInt(), {}, { cv.brushSize = it.toFloat() }))
                }
                Tool.ERASER -> {
                    panel.addView(slider("Penghapus", 1, 200, cv.eraserSize.toInt(), {}, { cv.eraserSize = it.toFloat() }))
                }
                Tool.FILL -> {
                    panel.addView(hint("Ketuk area di kanvas untuk mengisi warna"))
                    panel.addView(palette(false, cv.color) { cv.color = it })
                }
                Tool.SHAPE -> {
                    panel.addView(hint("Seret di kanvas untuk membuat shape, atau ketuk untuk ukuran standar"))
                    panel.addView(palette(false, cv.color) { cv.color = it })
                }
                Tool.TEXT -> {
                    panel.addView(hint("Ketuk kanvas untuk menambah teks"))
                    panel.addView(palette(false, cv.color) { cv.color = it })
                }
            }
        }
        panelScroll.layoutParams = lp
    }

    private fun buildObjectPanel(o: Obj) {
        if (o.type == OType.TEXT) {
            panel.addView(labeled("Warna", palette(false, o.fill) { c -> cv.editSelected(true) { it.fill = c } }))
            panel.addView(labeled("Outline", palette(true, o.stroke) { c -> cv.editSelected(true) { it.stroke = c } }))
            panel.addView(slider("Tebal outline", 1, 40, o.strokeW.toInt().coerceIn(1, 40),
                { cv.pushUndo() }, { v -> cv.editSelected(false) { it.strokeW = v.toFloat() } }))
            val r1 = row()
            val b = chip("B", o.bold) { t ->
                cv.editSelected(true) { it.bold = !it.bold }
                styleChip(t, cv.selected?.bold == true)
            }
            b.setTypeface(null, Typeface.BOLD)
            val i = chip("I", o.italic) { t ->
                cv.editSelected(true) { it.italic = !it.italic }
                styleChip(t, cv.selected?.italic == true)
            }
            i.setTypeface(null, Typeface.ITALIC)
            addChip(r1, b)
            addChip(r1, i)
            addChip(r1, shadowChip(o))
            addChip(r1, chip("Edit teks", false) { _ ->
                showTextDialog(o.text) { t -> cv.editSelected(true) { it.text = t } }
            })
            panel.addView(r1)
        } else {
            if (o.type != OType.LINE) {
                panel.addView(labeled("Isi", palette(true, o.fill) { c -> cv.editSelected(true) { it.fill = c } }))
            }
            panel.addView(labeled("Garis", palette(o.type != OType.LINE, o.stroke) { c -> cv.editSelected(true) { it.stroke = c } }))
            panel.addView(slider("Tebal garis", 1, 60, o.strokeW.toInt().coerceIn(1, 60),
                { cv.pushUndo() }, { v -> cv.editSelected(false) { it.strokeW = v.toFloat() } }))
            val r1 = row()
            addChip(r1, shadowChip(o))
            panel.addView(r1)
        }
        val r2 = row()
        addChip(r2, chip("Hapus", false) { _ -> cv.deleteSelected() })
        addChip(r2, chip("Selesai", true) { _ -> cv.select(null) })
        panel.addView(r2)
    }

    private fun shadowChip(o: Obj): TextView = chip("Bayangan", o.shadow) { t ->
        cv.editSelected(true) { it.shadow = !it.shadow }
        styleChip(t, cv.selected?.shadow == true)
    }

    private fun showTextDialog(initial: String, onOk: (String) -> Unit) {
        val input = EditText(this)
        input.hint = "Ketik teks"
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        input.setText(initial)
        input.setSelection(input.text.length)
        AlertDialog.Builder(this).setTitle("Teks").setView(input)
            .setPositiveButton("OK") { _, _ ->
                val t = input.text.toString()
                if (t.isNotBlank()) onOk(t)
            }
            .setNegativeButton("Batal", null).show()
    }

    // ---------- tools ----------
    private fun selectTool(t: Tool) {
        if (t == Tool.SHAPE) {
            val names = arrayOf("Persegi", "Lingkaran", "Garis")
            val types = arrayOf(OType.RECT, OType.CIRCLE, OType.LINE)
            AlertDialog.Builder(this).setTitle("Pilih shape")
                .setItems(names) { _, i ->
                    cv.shapeType = types[i]
                    applyTool(Tool.SHAPE)
                }.show()
        } else {
            applyTool(t)
        }
    }

    private fun applyTool(t: Tool) {
        cv.tool = t
        // brush/penghapus/cat bekerja di gambar, jadi shape & teks digabung dulu
        if (t == Tool.BRUSH || t == Tool.ERASER || t == Tool.FILL) cv.commitObjects()
        for ((tool, btn) in toolButtons) {
            val active = tool == t
            btn.setBackgroundColor(if (active) Color.WHITE else Color.parseColor("#222222"))
            btn.setTextColor(if (active) Color.BLACK else Color.WHITE)
        }
        refreshPanel()
    }

    private fun refreshHistory() {
        undoBtn.alpha = if (cv.canUndo()) 1f else 0.35f
        redoBtn.alpha = if (cv.canRedo()) 1f else 0.35f
    }

    // ---- Buka gambar dari galeri ----
    private fun pickImage() {
        val i = Intent(Intent.ACTION_GET_CONTENT)
        i.type = "image/*"
        startActivityForResult(Intent.createChooser(i, "Pilih foto"), REQ_PICK)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it)?.let { bmp -> cv.setImage(bmp) }
            }
        }
    }

    // ---- Simpan ke galeri (Pictures/EditorFoto) ----
    private fun saveImage() {
        try {
            val values = ContentValues()
            values.put(MediaStore.Images.Media.DISPLAY_NAME, "edit_${System.currentTimeMillis()}.png")
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= 29) {
                values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/EditorFoto")
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw Exception("gagal membuat file")
            contentResolver.openOutputStream(uri)?.use {
                cv.renderFinal().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            Toast.makeText(this, "Tersimpan di Pictures/EditorFoto", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal menyimpan: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
