package com.example.editorfoto

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class LSnap(val name: String, val bmp: Bitmap, val objs: List<Obj>)
class Snap(val layers: List<LSnap>, val active: Int, val bg: Int, val kfs: List<Int>)

class CanvasView(ctx: Context) : View(ctx) {

    var tool = Tool.BRUSH
    var shapeType = OType.RECT
    var color = Color.BLACK
    var brushSize = 12f
    var eraserSize = 30f
    var locked = false
    var dirty = false

    var currentFrame = 1
        private set

    var onHistoryChanged: (() -> Unit)? = null
    var onSelectionChanged: (() -> Unit)? = null
    var onLayersChanged: (() -> Unit)? = null
    var onRequestText: ((Float, Float) -> Unit)? = null
    var onMessage: ((String) -> Unit)? = null

    var project: Project = Project("", "", 1, 1).also {
        it.layers.add(Layer("Layer 1", Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)))
    }
        private set

    var selected: Obj? = null
        private set

    private val d = resources.displayMetrics.density
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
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

    private var zooming = false
    private var ignore = false
    private var zoomDist = 0f
    private var zoomMx = 0f
    private var zoomMy = 0f

    private val dst = RectF()

    private val layer: Layer get() = project.layers[project.active.coerceIn(0, project.layers.size - 1)]

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

    // ---------- proyek ----------
    fun load(p: Project) {
        project = p
        p.active = p.active.coerceIn(0, p.layers.size - 1)
        undoStack.clear(); redoStack.clear()
        selected = null
        zoom = 1f; panX = 0f; panY = 0f
        currentFrame = 1
        applyFrame(1)
        dirty = false
        invalidate()
        onHistoryChanged?.invoke()
        onSelectionChanged?.invoke()
        onLayersChanged?.invoke()
    }

    // ---------- riwayat ----------
    private fun snap() = Snap(
        project.layers.map { LSnap(it.name, it.bmp, it.objs.map { o -> o.dup() }) },
        project.active, project.bg, project.keyframes.toList()
    )

    fun canUndo() = undoStack.isNotEmpty()
    fun canRedo() = redoStack.isNotEmpty()

    fun pushUndo() {
        undoStack.add(snap())
        if (undoStack.size > 12) undoStack.removeAt(0)
        redoStack.clear()
        dirty = true
        onHistoryChanged?.invoke()
    }

    // bitmap layer tidak pernah diubah langsung: disalin dulu agar snapshot tetap aman
    private fun beginLayerEdit(): Canvas {
        pushUndo()
        val l = layer
        l.bmp = l.bmp.copy(Bitmap.Config.ARGB_8888, true)
        return Canvas(l.bmp)
    }

    private fun restore(s: Snap) {
        project.layers.clear()
        for (ls in s.layers) project.layers.add(Layer(ls.name, ls.bmp, ArrayList(ls.objs.map { it.dup() })))
        project.active = s.active.coerceIn(0, project.layers.size - 1)
        project.bg = s.bg
        project.keyframes.clear()
        project.keyframes.addAll(s.kfs)
        selected = null
        applyFrame(currentFrame)
        dirty = true
        invalidate()
        onHistoryChanged?.invoke()
        onSelectionChanged?.invoke()
        onLayersChanged?.invoke()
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
            if (undoStack.size > 12) undoStack.removeAt(0)
            redoStack.clear()
            dirty = true
            onHistoryChanged?.invoke()
        }
        pending = null
    }

    // ---------- layer ----------
    private fun blankBmp() = Bitmap.createBitmap(project.w, project.h, Bitmap.Config.ARGB_8888)

    fun addLayer() {
        pushUndo()
        var n = project.layers.size + 1
        val names = project.layers.map { it.name }
        while ("Layer $n" in names) n++
        val at = project.active + 1
        project.layers.add(at, Layer("Layer $n", blankBmp()))
        project.active = at
        deselect()
        onLayersChanged?.invoke()
        invalidate()
    }

    fun deleteActiveLayer() {
        if (project.layers.size <= 1) { onMessage?.invoke("Minimal harus ada satu layer"); return }
        pushUndo()
        project.layers.removeAt(project.active)
        project.active = project.active.coerceIn(0, project.layers.size - 1)
        deselect()
        onLayersChanged?.invoke()
        invalidate()
    }

    fun moveLayer(from: Int, to: Int) {
        if (from == to) return
        pushUndo()
        val l = project.layers.removeAt(from)
        project.layers.add(to, l)
        project.active = to
        onLayersChanged?.invoke()
        invalidate()
    }

    fun setActiveLayer(i: Int) {
        project.active = i.coerceIn(0, project.layers.size - 1)
        deselect()
        onLayersChanged?.invoke()
    }

    fun setBg(c: Int) {
        pushUndo()
        project.bg = c
        invalidate()
    }

    // ---------- seleksi & objek ----------
    private fun selectObj(l: Layer, o: Obj) {
        val i = project.layers.indexOf(l)
        if (i >= 0) project.active = i
        selected = o
        invalidate()
        onSelectionChanged?.invoke()
        onLayersChanged?.invoke()
    }

    fun deselect() {
        val had = selected != null
        selected = null
        invalidate()
        if (had) onSelectionChanged?.invoke()
    }

    fun editSelected(snapshot: Boolean, block: (Obj) -> Unit) {
        val o = selected ?: return
        if (snapshot) pushUndo()
        block(o)
        dirty = true
        invalidate()
    }

    fun deleteSelected() {
        val o = selected ?: return
        pushUndo()
        for (l in project.layers) l.objs.removeAll { it === o }
        deselect()
    }

    private fun afterAdd(o: Obj) {
        if (project.keyframes.contains(currentFrame)) o.kf[currentFrame] = o.snapKF()
    }

    fun addText(t: String, x: Float, y: Float) {
        pushUndo()
        val o = Obj(OType.TEXT, x, y, 0f, 0f, fill = color, text = t)
        layer.objs.add(o)
        afterAdd(o)
        selectObj(layer, o)
    }

    // ---------- animasi ----------
    private fun applyFrame(f: Int) {
        for (l in project.layers) for (o in l.objs) {
            if (o.kf.isNotEmpty()) o.useKF(o.at(f).snapKF())
        }
    }

    fun setFrame(f: Int) {
        currentFrame = f.coerceIn(1, max(1, project.frames))
        applyFrame(currentFrame)
        invalidate()
    }

    fun toggleKeyframe() {
        val f = currentFrame
        pushUndo()
        if (project.keyframes.contains(f)) {
            project.keyframes.remove(f)
            for (l in project.layers) for (o in l.objs) o.kf.remove(f)
            applyFrame(f)
        } else {
            project.keyframes.add(f)
            for (l in project.layers) for (o in l.objs) o.kf[f] = o.snapKF()
        }
        invalidate()
    }

    private fun commitGeom(o: Obj) {
        if (project.keyframes.contains(currentFrame)) {
            o.kf[currentFrame] = o.snapKF()
        } else if (o.kf.isNotEmpty()) {
            o.useKF(o.at(currentFrame).snapKF())
            onMessage?.invoke("Objek ini beranimasi. Klik Keyframe di frame ini dulu, baru geser.")
        }
    }

    // ---------- koordinat & zoom ----------
    private fun fit() = min(max(1f, width.toFloat()) / project.w, max(1f, height.toFloat()) / project.h)
    private fun sc() = fit() * zoom
    private fun toBx(sx: Float) = (sx - width / 2f - panX) / sc() + project.w / 2f
    private fun toBy(sy: Float) = (sy - height / 2f - panY) / sc() + project.h / 2f
    private fun toSx(bx: Float) = width / 2f + panX + (bx - project.w / 2f) * sc()
    private fun toSy(by: Float) = height / 2f + panY + (by - project.h / 2f) * sc()

    private fun updateDst() { dst.set(toSx(0f), toSy(0f), toSx(project.w.toFloat()), toSy(project.h.toFloat())) }

    private fun screenRect(o: Obj): RectF {
        val r = Gfx.rectOf(o)
        val pad = 6 * d
        return RectF(toSx(r.left) - pad, toSy(r.top) - pad, toSx(r.right) + pad, toSy(r.bottom) + pad)
    }

    private fun distToSeg(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        val l2 = dx * dx + dy * dy
        val t = if (l2 == 0f) 0f else (((px - x1) * dx + (py - y1) * dy) / l2).coerceIn(0f, 1f)
        return hypot(px - (x1 + t * dx), py - (y1 + t * dy))
    }

    private fun hitObject(bx: Float, by: Float): Pair<Layer, Obj>? {
        val tol = 12 * d / sc()
        for (li in project.layers.indices.reversed()) {
            val l = project.layers[li]
            for (i in l.objs.indices.reversed()) {
                val o = l.objs[i]
                val r = Gfx.rectOf(o)
                if (o.type == OType.LINE) {
                    val y1 = if (o.flip) r.bottom else r.top
                    val y2 = if (o.flip) r.top else r.bottom
                    if (distToSeg(bx, by, r.left, y1, r.right, y2) <= max(tol, o.strokeW / 2 + 8)) return l to o
                } else if (bx >= r.left - tol && bx <= r.right + tol && by >= r.top - tol && by <= r.bottom + tol) {
                    return l to o
                }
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
    private fun strokePaint(commit: Boolean): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        if (tool == Tool.ERASER) {
            p.strokeWidth = eraserSize
            if (commit) {
                p.color = Color.BLACK
                p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            } else {
                p.color = Color.argb(150, 255, 255, 255)
            }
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

        for ((x, y) in listOf(r.left to r.top, r.right to r.bottom)) {
            c.drawCircle(x, y, rad, white)
            c.drawCircle(x, y, rad, ring)
        }
        c.drawCircle(r.left, r.bottom, rad, solid)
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
        c.drawColor(Color.parseColor("#D4D4D4"))
        updateDst()
        val s = sc()
        c.save()
        c.clipRect(dst)
        c.translate(dst.left, dst.top)
        Gfx.compose(project, c, s, -1, true)
        c.scale(s, s)
        if (g == G.PAINT) c.drawPath(path, strokePaint(false))
        if (g == G.CREATE && (abs(curX - downX) >= 40 || abs(curY - downY) >= 40)) {
            Gfx.drawObj(c, buildShape(curX, curY))
        }
        c.restore()
        selected?.let { drawHandles(c, it) }
    }

    // ---------- sentuhan ----------
    private fun cancelGesture() {
        if (g == G.PAINT) path.reset()
        if (g == G.MOVE || g == G.TL || g == G.BR || g == G.BL) {
            val so = startObj
            if (so != null) selected?.assign(so)
        }
        g = G.NONE
        pending = null
    }

    private fun pDist(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))

    private fun doZoom(e: MotionEvent) {
        val nd = pDist(e)
        val mx = (e.getX(0) + e.getX(1)) / 2
        val my = (e.getY(0) + e.getY(1)) / 2
        if (zoomDist > 0f) {
            val bx = toBx(zoomMx)
            val by = toBy(zoomMy)
            zoom = (zoom * nd / zoomDist).coerceIn(0.3f, 12f)
            panX = mx - width / 2f - (bx - project.w / 2f) * sc()
            panY = my - height / 2f - (by - project.h / 2f) * sc()
        }
        zoomDist = nd; zoomMx = mx; zoomMy = my
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.pointerCount == 2) {
                    cancelGesture()
                    zooming = true
                    ignore = true
                    zoomDist = pDist(e)
                    zoomMx = (e.getX(0) + e.getX(1)) / 2
                    zoomMy = (e.getY(0) + e.getY(1)) / 2
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (e.pointerCount <= 2) zooming = false
                return true
            }
            MotionEvent.ACTION_MOVE -> if (zooming && e.pointerCount >= 2) {
                doZoom(e)
                return true
            }
            MotionEvent.ACTION_DOWN -> { ignore = false; zooming = false }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (ignore) {
                ignore = false
                zooming = false
                return true
            }
        }
        if (ignore || locked) return true

        updateDst()
        val bx = toBx(e.x)
        val by = toBy(e.y)
        val inside = bx >= 0 && by >= 0 && bx < project.w && by < project.h
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(e.x, e.y, bx, by, inside)
            MotionEvent.ACTION_MOVE -> move(e.x, e.y, bx, by)
            MotionEvent.ACTION_UP -> up(bx, by)
            MotionEvent.ACTION_CANCEL -> { cancelGesture(); invalidate() }
        }
        return true
    }

    private fun beginGesture(h: G, o: Obj, bx: Float, by: Float) {
        g = h
        startObj = o.dup()
        val r = Gfx.rectOf(o)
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
            Tool.FILL -> if (inside) fillAt(bx.toInt(), by.toInt())
            Tool.BRUSH, Tool.ERASER -> if (inside) {
                g = G.PAINT
                lastX = bx; lastY = by
                path.reset()
                path.moveTo(bx, by)
            }
            Tool.SHAPE, Tool.TEXT, Tool.SELECT, Tool.ANIM -> {
                val sel = selected
                if (sel != null) {
                    val h = hitHandle(sel, sx, sy)
                    if (h != null) { beginGesture(h, sel, bx, by); return }
                }
                val hit = hitObject(bx, by)
                if (hit != null) {
                    selectObj(hit.first, hit.second)
                    beginGesture(G.MOVE, hit.second, bx, by)
                    return
                }
                val had = sel != null
                deselect()
                if (had || !inside) return
                g = when (tool) {
                    Tool.SHAPE -> G.CREATE
                    Tool.TEXT -> G.TAP_TEXT
                    else -> G.NONE
                }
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
                // skala seragam terhadap pusat: bentuk tidak berubah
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
                val cnv = beginLayerEdit()
                val p = strokePaint(true)
                if (moved) {
                    path.lineTo(lastX, lastY)
                    cnv.drawPath(path, p)
                } else {
                    cnv.drawPoint(downX, downY, p)
                }
                path.reset()
            }
            G.CREATE -> {
                val o = buildShape(bx, by)
                pushUndo()
                layer.objs.add(o)
                afterAdd(o)
                selectObj(layer, o)
            }
            G.TAP_TEXT -> onRequestText?.invoke(downX, downY)
            G.MOVE, G.TL, G.BR, G.BL -> {
                if (moved) {
                    selected?.let { commitGeom(it) }
                    dirty = true
                }
            }
            else -> {}
        }
        g = G.NONE
        pending = null
        invalidate()
    }

    // ---------- ember cat (mengisi berdasarkan gambar semua layer) ----------
    private fun fillAt(sx: Int, sy: Int) {
        val w = project.w
        val h = project.h
        if (sx < 0 || sy < 0 || sx >= w || sy >= h) return

        val comp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cc = Canvas(comp)
        cc.drawColor(project.bg)
        for (l in project.layers) cc.drawBitmap(l.bmp, 0f, 0f, null)
        val cpx = IntArray(w * h)
        comp.getPixels(cpx, 0, w, 0, 0, w, h)
        comp.recycle()

        val target = cpx[sy * w + sx]
        val tol = 40
        fun similar(a: Int): Boolean =
            abs(Color.red(a) - Color.red(target)) <= tol &&
            abs(Color.green(a) - Color.green(target)) <= tol &&
            abs(Color.blue(a) - Color.blue(target)) <= tol

        val l = layer
        pushUndo()
        val nb = l.bmp.copy(Bitmap.Config.ARGB_8888, true)
        l.bmp = nb
        val lpx = IntArray(w * h)
        nb.getPixels(lpx, 0, w, 0, 0, w, h)
        val visited = BooleanArray(w * h)
        val fill = color

        val stack = ArrayDeque<Int>()
        stack.addLast(sx); stack.addLast(sy)
        while (stack.isNotEmpty()) {
            val y = stack.removeLast()
            val x = stack.removeLast()
            if (visited[y * w + x] || !similar(cpx[y * w + x])) continue
            var lx = x
            while (lx - 1 >= 0 && !visited[y * w + lx - 1] && similar(cpx[y * w + lx - 1])) lx--
            var rx = x
            while (rx + 1 < w && !visited[y * w + rx + 1] && similar(cpx[y * w + rx + 1])) rx++
            for (i in lx..rx) { visited[y * w + i] = true; lpx[y * w + i] = fill }
            for (ny in intArrayOf(y - 1, y + 1)) {
                if (ny < 0 || ny >= h) continue
                var inRun = false
                for (i in lx..rx) {
                    val ok = !visited[ny * w + i] && similar(cpx[ny * w + i])
                    if (ok && !inRun) { stack.addLast(i); stack.addLast(ny); inRun = true }
                    else if (!ok) inRun = false
                }
            }
        }
        nb.setPixels(lpx, 0, w, 0, 0, w, h)
        invalidate()
    }
}
