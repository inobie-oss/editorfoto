package com.example.editorfoto

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class LSnap(
    val name: String, val bmp: Bitmap, val objs: List<Obj>,
    val folder: Boolean, val parentIdx: Int, val open: Boolean,
    val visible: Boolean = true
)

class Snap(val layers: List<LSnap>, val active: Int, val bg: Int)

class CanvasView(ctx: Context) : View(ctx) {

    var tool: Tool = Tool.BRUSH
        set(v) {
            val old = field
            field = v
            if (old != v) {
                if (old == Tool.VECTOR) commitVector()
                commitFloat()
                pickCb = null
                if (v == Tool.BRUSH || v == Tool.ERASER || v == Tool.FILL || v == Tool.VECTOR) deselect()
                invalidate()
            }
        }

    var shapeType = OType.RECT
    var textFont = ""          // font untuk teks baru
    var color = Color.BLACK
    var brushSize = 12f
    var eraserSize = 30f
    var locked = false
    var dirty = false

    // penghapus warna
    var eraseColorMode = false
    var eraseColor: Int? = null
    var eraseTol = 30

    // seleksi
    var lassoMode = true
    var selInv = false
        private set

    // garis vektor
    var vecClosed = false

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

    private enum class G { NONE, PAINT, CREATE, MOVE, TL, BR, BL, TAP_TEXT, LASSO, VPT, VADD, PICK }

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
    private var tgt: Obj? = null

    private var zooming = false
    private var ignore = false
    private var zoomDist = 0f
    private var zoomMx = 0f
    private var zoomMy = 0f

    private val dst = RectF()

    // seleksi lasso
    private var selPath: Path? = null
    private val lassoPath = Path()

    // garis vektor
    private val vecPts = ArrayList<PointF>()
    private var vecSel = -1

    // pipet warna
    private var pickCb: ((Int) -> Unit)? = null
    private var pickLayerOnly = false
    private var pickBmp: Bitmap? = null
    private var pickSX = 0f
    private var pickSY = 0f
    private var pickCol = Color.BLACK
    private var pickValid = false

    private val antBlack = Paint(Paint.ANTI_ALIAS_FLAG)
    private val antWhite = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ptFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ptStroke = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridDark = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridLight = Paint(Paint.ANTI_ALIAS_FLAG)

    // kisi-kisi: garis bantu di atas kanvas (tidak ikut tersimpan / export)
    var gridOn: Boolean = false
        set(v) { field = v; invalidate() }
    var gridV: Int = 3      // jumlah garis vertikal
        set(v) { field = v.coerceIn(0, 30); invalidate() }
    var gridH: Int = 4      // jumlah garis horizontal
        set(v) { field = v.coerceIn(0, 30); invalidate() }

    private val layer: Layer get() = project.layers[project.active.coerceIn(0, project.layers.size - 1)]

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        antWhite.style = Paint.Style.STROKE
        antWhite.strokeWidth = 3.4f * d
        antWhite.color = Color.WHITE
        antBlack.style = Paint.Style.STROKE
        antBlack.strokeWidth = 1.6f * d
        antBlack.color = Color.BLACK
        antBlack.pathEffect = DashPathEffect(floatArrayOf(8f * d, 6f * d), 0f)
        ptFill.style = Paint.Style.FILL
        ptStroke.style = Paint.Style.STROKE
        ptStroke.strokeWidth = 2f * d
        ptStroke.color = ACCENT_COLOR
        edge.style = Paint.Style.STROKE
        edge.strokeWidth = 1f * d
        edge.color = Color.parseColor("#33FFFFFF")
        gridDark.style = Paint.Style.STROKE
        gridDark.strokeWidth = 3.2f * d
        gridDark.color = Color.argb(90, 0, 0, 0)
        gridLight.style = Paint.Style.STROKE
        gridLight.strokeWidth = 1.3f * d
        gridLight.color = Color.argb(220, 255, 255, 255)
    }

    private fun activeOk(): Boolean {
        if (layer.folder) {
            onMessage?.invoke("Pilih layer dulu, bukan folder")
            return false
        }
        if (!project.isShown(layer)) {
            onMessage?.invoke("Layer sedang disembunyikan, ketuk ikon mata untuk menampilkan")
            return false
        }
        return true
    }

    // ---------- proyek ----------
    fun load(p: Project) {
        project = p
        p.active = p.active.coerceIn(0, p.layers.size - 1)
        undoStack.clear(); redoStack.clear()
        selected = null
        selPath = null
        selInv = false
        vecPts.clear()
        vecSel = -1
        zoom = 1f; panX = 0f; panY = 0f
        currentFrame = 1
        applyFrame(1)
        dirty = false
        invalidate()
        onHistoryChanged?.invoke()
        onSelectionChanged?.invoke()
        onLayersChanged?.invoke()
    }

    // dipanggil sebelum simpan / export agar semua yang masih "melayang" ikut tersimpan
    fun prepareSave() {
        commitFloat()
        commitVector()
    }

    // ---------- riwayat ----------
    private fun snap(): Snap {
        val ls = project.layers.map { l ->
            val pr = l.parent
            val pi = if (pr == null) -1 else project.layers.indexOf(pr)
            LSnap(l.name, l.bmp, l.objs.map { o -> o.dup() }, l.folder, pi, l.open, l.visible)
        }
        return Snap(ls, project.active, project.bg)
    }

    fun canUndo() = undoStack.isNotEmpty() || (tool == Tool.VECTOR && vecPts.isNotEmpty())
    fun canRedo() = redoStack.isNotEmpty()

    fun pushUndo() {
        commitFloat()
        undoStack.add(snap())
        if (undoStack.size > 12) undoStack.removeAt(0)
        redoStack.clear()
        dirty = true
        onHistoryChanged?.invoke()
    }

    // bitmap layer tidak pernah diubah langsung: disalin dulu agar snapshot tetap aman
    private fun beginLayerEdit(flatten: Boolean): Canvas {
        pushUndo()
        val l = layer
        if (flatten) flattenObjs(l)
        l.bmp = l.bmp.copy(Bitmap.Config.ARGB_8888, true)
        return Canvas(l.bmp)
    }

    private fun restore(s: Snap) {
        project.floating = null
        project.layers.clear()
        for (ls in s.layers) {
            val l = Layer(ls.name, ls.bmp, ArrayList(ls.objs.map { it.dup() }), ls.folder)
            l.open = ls.open
            l.visible = ls.visible
            project.layers.add(l)
        }
        s.layers.forEachIndexed { i, ls ->
            if (ls.parentIdx >= 0 && ls.parentIdx < project.layers.size) project.layers[i].parent = project.layers[ls.parentIdx]
        }
        project.active = s.active.coerceIn(0, project.layers.size - 1)
        project.bg = s.bg
        selected = null
        applyFrame(currentFrame)
        dirty = true
        invalidate()
        onHistoryChanged?.invoke()
        onSelectionChanged?.invoke()
        onLayersChanged?.invoke()
    }

    fun undo() {
        if (tool == Tool.VECTOR && vecPts.isNotEmpty()) {
            vecPts.removeAt(vecPts.size - 1)
            vecSel = vecPts.size - 1
            invalidate()
            onSelectionChanged?.invoke()
            onHistoryChanged?.invoke()
            return
        }
        commitFloat()
        if (undoStack.isEmpty()) return
        redoStack.add(snap())
        restore(undoStack.removeAt(undoStack.size - 1))
    }

    fun redo() {
        commitFloat()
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

    // ---------- layer & folder ----------
    private fun blankBmp() = Bitmap.createBitmap(project.w, project.h, Bitmap.Config.ARGB_8888)

    private fun block(a: Layer): List<Layer> {
        val ds = project.descendants(a)
        return project.layers.filter { it === a || ds.contains(it) }
    }

    private fun insertNear(nl: Layer) {
        val ai = project.active.coerceIn(0, project.layers.size - 1)
        val a = project.layers[ai]
        if (a.folder) {
            nl.parent = a
            project.layers.add(ai, nl)
            project.active = ai
        } else {
            nl.parent = a.parent
            project.layers.add(ai + 1, nl)
            project.active = ai + 1
        }
        project.normalize()
        deselect()
        onLayersChanged?.invoke()
        invalidate()
    }

    private fun nextName(prefix: String): String {
        var n = project.layers.size + 1
        val names = project.layers.map { it.name }
        while ("$prefix $n" in names) n++
        return "$prefix $n"
    }

    fun addLayer() {
        pushUndo()
        insertNear(Layer(nextName("Layer"), blankBmp()))
    }

    fun addFolder() {
        pushUndo()
        insertNear(Layer(nextName("Folder"), Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), ArrayList(), true))
    }

    fun duplicateActive() {
        pushUndo()
        val a = layer
        val blk = block(a)
        val map = HashMap<Layer, Layer>()
        val copies = ArrayList<Layer>()
        for (l in blk) {
            val nb = if (l.folder) l.bmp else l.bmp.copy(Bitmap.Config.ARGB_8888, true)
            val c = Layer(if (l === a) l.name + " salin" else l.name, nb, ArrayList(l.objs.map { it.dup() }), l.folder)
            c.open = l.open
            c.visible = l.visible
            map[l] = c
            copies.add(c)
        }
        for (l in blk) {
            val c = map[l]
            val p = l.parent
            if (c != null) c.parent = if (p != null && map.containsKey(p)) map[p] else p
        }
        val at = project.layers.indexOf(a) + 1
        project.layers.addAll(at, copies)
        val na = map[a]
        project.active = if (na == null) project.active else project.layers.indexOf(na)
        project.normalize()
        deselect()
        onLayersChanged?.invoke()
        invalidate()
    }

    fun deleteActiveLayer() {
        val a = layer
        val blk = block(a)
        val remaining = project.layers.count { !it.folder && !blk.contains(it) }
        if (remaining < 1) {
            onMessage?.invoke("Minimal harus ada satu layer")
            return
        }
        pushUndo()
        val oldIdx = project.active
        project.layers.removeAll { blk.contains(it) }
        project.active = min(oldIdx, project.layers.size - 1).coerceAtLeast(0)
        project.normalize()
        deselect()
        onLayersChanged?.invoke()
        invalidate()
    }

    // geser baris layer: shift = berapa baris naik(-) / turun(+); dir = +1 masuk folder, -1 keluar folder
    fun moveRow(x: Layer, shift: Int, dir: Int) {
        if (shift == 0 && dir == 0) return
        val vis = project.visibleRows()
        val a = vis.indexOf(x)
        if (a < 0) return
        pushUndo()
        val blk = block(x)
        val rest = vis.filter { !blk.contains(it) }
        val flat = ArrayList(project.layers)
        val origAt = flat.indexOf(blk[0])
        flat.removeAll(blk.toSet())
        var newParent: Layer? = x.parent
        var insertFlat = origAt.coerceIn(0, flat.size)
        if (shift != 0) {
            val ins = (a + shift).coerceIn(0, rest.size)
            val above: Layer? = if (ins == 0) null else rest[ins - 1]
            if (above == null) {
                newParent = null
                insertFlat = flat.size
            } else if (above.folder && above.open) {
                newParent = above
                insertFlat = flat.indexOf(above)
            } else if (above.folder) {
                newParent = above.parent
                var low: Layer = above
                var lowIdx = flat.indexOf(above)
                for (dsc in project.descendants(above)) {
                    val fi = flat.indexOf(dsc)
                    if (fi in 0 until lowIdx) { low = dsc; lowIdx = fi }
                }
                insertFlat = flat.indexOf(low)
            } else {
                newParent = above.parent
                insertFlat = flat.indexOf(above)
            }
        } else if (dir > 0) {
            if (a > 0) {
                val prev = vis[a - 1]
                newParent = if (prev.folder && prev.open) prev else prev.parent
            }
        } else if (dir < 0) {
            newParent = x.parent?.parent
        }
        insertFlat = insertFlat.coerceIn(0, flat.size)
        flat.addAll(insertFlat, blk)
        project.layers.clear()
        project.layers.addAll(flat)
        x.parent = newParent
        project.active = project.layers.indexOf(x)
        project.normalize()
        onLayersChanged?.invoke()
        invalidate()
    }

    fun toggleOpen(l: Layer) {
        l.open = !l.open
        dirty = true
        onLayersChanged?.invoke()
    }

    fun setActiveLayer(i: Int) {
        commitFloat()
        project.active = i.coerceIn(0, project.layers.size - 1)
        deselect()
        onLayersChanged?.invoke()
    }

    // ikon mata: sembunyikan / tampilkan layer atau folder beserta seluruh isinya
    fun toggleVisible(l: Layer) {
        pushUndo()
        l.visible = !l.visible
        val sel = selected
        if (sel != null && project.layers.any { x -> x.objs.contains(sel) && !project.isShown(x) }) deselect()
        invalidate()
        onLayersChanged?.invoke()
    }

    // ---------- gabungkan layer ----------
    // bitmap + shape/teks beberapa layer (urut dari bawah ke atas) dijadikan satu bitmap
    private fun flattenInto(list: List<Layer>): Bitmap {
        val nb = blankBmp()
        val c = Canvas(nb)
        val bp = Paint(Paint.FILTER_BITMAP_FLAG)
        for (l in list) {
            c.drawBitmap(l.bmp, 0f, 0f, bp)
            for (o in l.objs) Gfx.drawObj(c, o)
        }
        return nb
    }

    // tombol "Gabung": layer aktif digabung ke layer tepat di bawahnya;
    // kalau yang aktif folder, semua layer di dalamnya digabung jadi satu layer
    fun mergeActive() {
        commitFloat()
        val a = layer
        if (a.folder) mergeFolder(a) else mergeDown(a)
    }

    private fun mergeDown(a: Layer) {
        val below = project.layers.getOrNull(project.layers.indexOf(a) - 1)
        if (below == null || below.folder || below.parent !== a.parent) {
            onMessage?.invoke("Tidak ada layer tepat di bawahnya untuk digabung")
            return
        }
        if (!project.isShown(a) || !project.isShown(below)) {
            onMessage?.invoke("Layer yang disembunyikan tidak bisa digabung, tampilkan dulu")
            return
        }
        pushUndo()
        below.bmp = flattenInto(listOf(below, a))
        below.objs.clear()
        project.layers.remove(a)
        project.active = project.layers.indexOf(below).coerceAtLeast(0)
        project.normalize()
        deselect()
        onMessage?.invoke("Digabung ke \"" + below.name + "\"")
        onLayersChanged?.invoke()
        invalidate()
    }

    private fun mergeFolder(f: Layer) {
        val kids = project.descendants(f).filter { !it.folder }
        if (kids.isEmpty()) {
            onMessage?.invoke("Folder ini masih kosong")
            return
        }
        if (!project.isShown(f) || kids.any { !project.isShown(it) }) {
            onMessage?.invoke("Ada layer tersembunyi di folder ini, tampilkan dulu")
            return
        }
        val blk = block(f)
        val firstIdx = blk.minOf { project.layers.indexOf(it) }
        pushUndo()
        val merged = Layer(f.name, flattenInto(kids))
        merged.parent = f.parent
        project.layers.removeAll { blk.contains(it) }
        project.layers.add(firstIdx.coerceIn(0, project.layers.size), merged)
        project.active = project.layers.indexOf(merged).coerceAtLeast(0)
        project.normalize()
        deselect()
        onMessage?.invoke("Isi folder digabung jadi satu layer")
        onLayersChanged?.invoke()
        invalidate()
    }

    fun setBg(c: Int) {
        pushUndo()
        project.bg = c
        invalidate()
    }

    // ---------- gabungkan shape/teks ke dalam bitmap layer ----------
    private fun flattenObjs(l: Layer): Boolean {
        if (l.objs.isEmpty()) return false
        val nb = l.bmp.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(nb)
        for (o in l.objs) Gfx.drawObj(c, o)
        l.bmp = nb
        val sel = selected
        if (sel != null && l.objs.contains(sel)) selected = null
        l.objs.clear()
        onMessage?.invoke("Shape / teks digabung ke layer")
        onSelectionChanged?.invoke()
        return true
    }

    // tombol "Gabung": semua shape/teks di layer aktif dijadikan satu gambar (bitmap) di layer itu
    fun mergeShapes() {
        if (!activeOk()) return
        commitFloat()
        if (layer.objs.isEmpty()) {
            onMessage?.invoke("Tidak ada shape / teks di layer ini")
            return
        }
        pushUndo()
        flattenObjs(layer)
        invalidate()
        onLayersChanged?.invoke()
    }

    // ---------- pindahkan / besarkan layer atau folder ----------
    private fun contentBounds(b: Bitmap): Rect? {
        val w = b.width
        val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if ((px[row + x] ushr 24) != 0) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        return if (maxX < 0) null else Rect(minX, minY, maxX + 1, maxY + 1)
    }

    fun beginLayerMove() {
        commitFloat()
        val a = layer
        if (!project.isShown(a)) {
            onMessage?.invoke("Layer sedang disembunyikan, ketuk ikon mata untuk menampilkan")
            return
        }
        val targets: List<Layer> = if (a.folder) project.descendants(a).filter { !it.folder && project.isShown(it) } else listOf(a)
        if (targets.isEmpty()) {
            onMessage?.invoke("Folder ini masih kosong")
            return
        }
        var sl = Float.MAX_VALUE
        var st = Float.MAX_VALUE
        var sr = -Float.MAX_VALUE
        var sb = -Float.MAX_VALUE
        val bounds = ArrayList<Rect?>()
        for (l in targets) {
            val b = contentBounds(l.bmp)
            bounds.add(b)
            if (b != null) {
                sl = min(sl, b.left.toFloat()); st = min(st, b.top.toFloat())
                sr = max(sr, b.right.toFloat()); sb = max(sb, b.bottom.toFloat())
            }
            for (o in l.objs) {
                val r = Gfx.rectOf(o)
                val pad = if (o.type == OType.TEXT) 0f else o.strokeW / 2f
                sl = min(sl, r.left - pad); st = min(st, r.top - pad)
                sr = max(sr, r.right + pad); sb = max(sb, r.bottom + pad)
            }
        }
        if (sr < sl || sb < st) {
            onMessage?.invoke("Layer ini kosong")
            return
        }
        if (sr - sl < 40f) { val m = (sl + sr) / 2f; sl = m - 20f; sr = m + 20f }
        if (sb - st < 40f) { val m = (st + sb) / 2f; st = m - 20f; sb = m + 20f }

        pushUndo()
        val parts = ArrayList<FloatPart>()
        targets.forEachIndexed { i, l ->
            val b = bounds[i]
            if (b != null) {
                val crop = Bitmap.createBitmap(l.bmp, b.left, b.top, b.width(), b.height())
                parts.add(FloatPart(l, crop, b.left.toFloat(), b.top.toFloat()))
                l.bmp = blankBmp()
            }
        }
        val src = RectF(sl, st, sr, sb)
        val o = Obj(OType.RECT, src.centerX(), src.centerY(), src.width(), src.height())
        project.floating = Floating(parts, src, o, targets, true)
        selected = null
        invalidate()
        onSelectionChanged?.invoke()
        onLayersChanged?.invoke()
    }

    fun hasFloat() = project.floating != null

    fun commitFloat() {
        val fl = project.floating ?: return
        project.floating = null
        val m = fl.matrix()
        for (part in fl.parts) {
            val c = Canvas(part.layer.bmp)
            c.concat(m)
            c.drawBitmap(part.bmp, part.x, part.y, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        if (fl.xformObjs) {
            val v = FloatArray(9)
            m.getValues(v)
            for (l in fl.layers) for (o in l.objs) o.xf(v[Matrix.MSCALE_X], v[Matrix.MSCALE_Y], v[Matrix.MTRANS_X], v[Matrix.MTRANS_Y])
        } else {
            selPath?.transform(m)
        }
        dirty = true
        invalidate()
        onSelectionChanged?.invoke()
        onLayersChanged?.invoke()
    }

    // ---------- seleksi lasso ----------
    fun hasSelection() = selPath != null

    fun clearSelection() {
        commitFloat()
        selPath = null
        selInv = false
        invalidate()
        onSelectionChanged?.invoke()
    }

    fun invertSelection() {
        commitFloat()
        if (selPath == null) return
        selInv = !selInv
        invalidate()
        onSelectionChanged?.invoke()
    }

    @Suppress("DEPRECATION")
    private fun clipSel(c: Canvas) {
        val p = selPath ?: return
        if (selInv) c.clipPath(p, Region.Op.DIFFERENCE) else c.clipPath(p)
    }

    fun deleteSelection() {
        if (selPath == null) {
            onMessage?.invoke("Buat seleksi dulu")
            return
        }
        if (!activeOk()) return
        pushUndo()
        flattenObjs(layer)
        val nb = layer.bmp.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(nb)
        c.save()
        clipSel(c)
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        c.restore()
        layer.bmp = nb
        invalidate()
    }

    fun beginSelMove() {
        commitFloat()
        val sp = selPath
        if (sp == null) {
            onMessage?.invoke("Buat seleksi dulu")
            return
        }
        if (!activeOk()) return
        val w = project.w
        val h = project.h
        val crop = Rect()
        if (selInv) {
            crop.set(0, 0, w, h)
        } else {
            val rb = RectF()
            sp.computeBounds(rb, true)
            crop.set(
                max(0, Math.floor(rb.left.toDouble()).toInt()), max(0, Math.floor(rb.top.toDouble()).toInt()),
                min(w, Math.ceil(rb.right.toDouble()).toInt()), min(h, Math.ceil(rb.bottom.toDouble()).toInt())
            )
        }
        if (crop.width() < 1 || crop.height() < 1) {
            onMessage?.invoke("Seleksi di luar kanvas")
            return
        }
        pushUndo()
        flattenObjs(layer)
        val fb = Bitmap.createBitmap(crop.width(), crop.height(), Bitmap.Config.ARGB_8888)
        val fc = Canvas(fb)
        fc.translate(-crop.left.toFloat(), -crop.top.toFloat())
        fc.save()
        clipSel(fc)
        fc.drawBitmap(layer.bmp, 0f, 0f, null)
        fc.restore()
        val base = layer.bmp.copy(Bitmap.Config.ARGB_8888, true)
        val bc = Canvas(base)
        bc.save()
        clipSel(bc)
        bc.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        bc.restore()
        layer.bmp = base
        val src = RectF(crop)
        val o = Obj(OType.RECT, src.centerX(), src.centerY(), src.width(), src.height())
        project.floating = Floating(
            listOf(FloatPart(layer, fb, crop.left.toFloat(), crop.top.toFloat())),
            src, o, listOf(layer), false
        )
        selected = null
        invalidate()
        onSelectionChanged?.invoke()
    }

    // area seleksi sebagai peta true/false per piksel (sudah memperhitungkan "balikkan")
    private fun selMaskArr(): BooleanArray? {
        val sp = selPath ?: return null
        val w = project.w
        val h = project.h
        val mb = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(mb)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        c.drawPath(sp, p)
        val px = IntArray(w * h)
        mb.getPixels(px, 0, w, 0, 0, w, h)
        mb.recycle()
        val out = BooleanArray(w * h)
        for (i in px.indices) {
            val inside = (px[i] ushr 24) > 127
            out[i] = if (selInv) !inside else inside
        }
        return out
    }

    // ---------- pipet warna ----------
    fun startPick(layerOnly: Boolean, cb: (Int) -> Unit) {
        commitFloat()
        pickLayerOnly = layerOnly
        pickCb = cb
        onMessage?.invoke("Seret jari di kanvas, lepas untuk memilih warna")
    }

    fun isPicking() = pickCb != null

    fun cancelPick() {
        pickCb = null
        pickBmp?.recycle()
        pickBmp = null
        invalidate()
    }

    private fun startPickGesture(sx: Float, sy: Float, bx: Float, by: Float) {
        pickBmp?.recycle()
        val b = Bitmap.createBitmap(project.w, project.h, Bitmap.Config.ARGB_8888)
        if (pickLayerOnly) {
            val c = Canvas(b)
            val l = layer
            if (!l.folder) {
                c.drawBitmap(l.bmp, 0f, 0f, null)
                for (o in l.objs) Gfx.drawObj(c, o)
            }
        } else {
            Gfx.render(b, project, -1, true)
        }
        pickBmp = b
        g = G.PICK
        updatePick(sx, sy, bx, by)
    }

    private fun updatePick(sx: Float, sy: Float, bx: Float, by: Float) {
        pickSX = sx
        pickSY = sy
        val b = pickBmp ?: return
        val x = bx.toInt()
        val y = by.toInt()
        if (bx >= 0f && by >= 0f && x < b.width && y < b.height) {
            val p = b.getPixel(x, y)
            if ((p ushr 24) > 0) {
                pickCol = Color.rgb(Color.red(p), Color.green(p), Color.blue(p))
                pickValid = true
            } else {
                pickValid = false
            }
        } else {
            pickValid = false
        }
    }

    // ---------- hapus berdasarkan warna ----------
    fun eraseByColor() {
        val ec = eraseColor
        if (ec == null) {
            onMessage?.invoke("Klik Pick, lalu seret jari ke warna yang mau dihapus")
            return
        }
        if (!activeOk()) return
        commitFloat()
        val hadObjs = layer.objs.isNotEmpty()
        if (hadObjs) {
            pushUndo()
            flattenObjs(layer)
        }
        val w = project.w
        val h = project.h
        val orig = layer.bmp
        val px = IntArray(w * h)
        orig.getPixels(px, 0, w, 0, 0, w, h)
        val er = Color.red(ec)
        val eg = Color.green(ec)
        val eb = Color.blue(ec)
        val tol = eraseTol
        var n = 0
        for (i in px.indices) {
            val c = px[i]
            if ((c ushr 24) == 0) continue
            if (abs(Color.red(c) - er) <= tol && abs(Color.green(c) - eg) <= tol && abs(Color.blue(c) - eb) <= tol) {
                px[i] = 0
                n++
            }
        }
        if (n == 0) {
            onMessage?.invoke("Tidak ada piksel dengan warna itu di layer ini")
            invalidate()
            return
        }
        if (!hadObjs) pushUndo()
        val edited = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        edited.setPixels(px, 0, w, 0, 0, w, h)
        if (selPath == null) {
            layer.bmp = edited
        } else {
            val res = orig.copy(Bitmap.Config.ARGB_8888, true)
            val rc = Canvas(res)
            rc.save()
            clipSel(rc)
            rc.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            rc.drawBitmap(edited, 0f, 0f, null)
            rc.restore()
            layer.bmp = res
        }
        dirty = true
        invalidate()
    }

    // ---------- objek ----------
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

    fun addText(t: String, x: Float, y: Float) {
        if (!activeOk()) return
        pushUndo()
        val o = Obj(OType.TEXT, x, y, 0f, 0f, fill = color, text = t, font = textFont)
        layer.objs.add(o)
        selectObj(layer, o)
    }

    // ---------- garis vektor ----------
    val vecCount: Int get() = vecPts.size

    private fun vecPath(): Path {
        val p = Path()
        for ((i, pt) in vecPts.withIndex()) {
            if (i == 0) p.moveTo(pt.x, pt.y) else p.lineTo(pt.x, pt.y)
        }
        if (vecClosed && vecPts.size >= 3) p.close()
        return p
    }

    private fun vecPaint(): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.strokeWidth = brushSize
        p.color = color
        return p
    }

    fun vecDeleteSel() {
        if (vecSel !in vecPts.indices) return
        vecPts.removeAt(vecSel)
        vecSel = vecPts.size - 1
        invalidate()
        onSelectionChanged?.invoke()
        onHistoryChanged?.invoke()
    }

    fun vecClear() {
        vecPts.clear()
        vecSel = -1
        vecClosed = false
        invalidate()
        onSelectionChanged?.invoke()
        onHistoryChanged?.invoke()
    }

    fun commitVector() {
        if (vecPts.isEmpty()) return
        if (!activeOk()) return
        val cnv = beginLayerEdit(false)
        cnv.save()
        clipSel(cnv)
        val p = vecPaint()
        if (vecPts.size == 1) {
            p.style = Paint.Style.FILL
            cnv.drawCircle(vecPts[0].x, vecPts[0].y, brushSize / 2f, p)
        } else {
            cnv.drawPath(vecPath(), p)
        }
        cnv.restore()
        vecPts.clear()
        vecSel = -1
        vecClosed = false
        invalidate()
        onSelectionChanged?.invoke()
        onHistoryChanged?.invoke()
    }

    // ---------- animasi (keyframe milik tiap objek) ----------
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

    fun selectedKeys(): Set<Int> = selected?.kf?.keys ?: emptySet()

    fun toggleKeyframe(): Boolean {
        val o = selected
        if (o == null) {
            onMessage?.invoke("Pilih objek dulu (ketuk shape / teks), lalu klik Keyframe")
            return false
        }
        val f = currentFrame
        pushUndo()
        if (o.kf.containsKey(f)) {
            o.kf.remove(f)
            if (o.kf.isNotEmpty()) o.useKF(o.at(f).snapKF())
        } else {
            o.kf[f] = o.snapKF()
        }
        invalidate()
        return true
    }

    // slider Angka: ubah isi teks angka yang dipilih. Kalau objek sudah punya keyframe,
    // nilainya langsung disimpan sebagai keyframe di frame ini (frame jadi biru)
    fun setSelectedNumber(v: Int) {
        val o = selected ?: return
        if (!o.isNumber()) return
        o.text = v.toString()
        if (o.kf.isNotEmpty()) o.kf[currentFrame] = o.snapKF()
        dirty = true
        invalidate()
    }

    // pindahkan keyframe objek terpilih dari frame "from" ke frame "to" (isi keyframe tetap sama)
    fun moveKeyframe(from: Int, to: Int): Boolean {
        val o = selected ?: return false
        if (from == to || to !in 1..max(1, project.frames)) return false
        if (!o.kf.containsKey(from)) return false
        if (o.kf.containsKey(to)) {
            onMessage?.invoke("Frame $to sudah punya keyframe")
            return false
        }
        pushUndo()
        val k = o.kf.remove(from) ?: return false
        o.kf[to] = k
        setFrame(to)
        return true
    }

    private fun commitGeom(o: Obj) {
        if (o.kf.containsKey(currentFrame)) {
            o.kf[currentFrame] = o.snapKF()
        } else if (o.kf.isNotEmpty()) {
            onMessage?.invoke("Klik Keyframe untuk menyimpan posisi di frame ini")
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
            if (!project.isShown(l)) continue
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

    private fun drawAnts(c: Canvas, p: Path) {
        c.drawPath(p, antWhite)
        c.drawPath(p, antBlack)
    }

    private fun screenMatrix(extra: Matrix?): Matrix {
        val m = Matrix()
        if (extra != null) m.set(extra)
        m.postScale(sc(), sc())
        m.postTranslate(dst.left, dst.top)
        return m
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(C_CANVAS_BG)
        updateDst()
        val s = sc()
        c.save()
        c.clipRect(dst)
        c.translate(dst.left, dst.top)
        Gfx.compose(project, c, s, -1, true)
        c.scale(s, s)
        if (g == G.PAINT) {
            c.save()
            clipSel(c)
            c.drawPath(path, strokePaint(false))
            c.restore()
        }
        if (g == G.CREATE && (abs(curX - downX) >= 40 || abs(curY - downY) >= 40)) {
            Gfx.drawObj(c, buildShape(curX, curY))
        }
        if (tool == Tool.VECTOR && vecPts.size >= 2) {
            c.save()
            clipSel(c)
            c.drawPath(vecPath(), vecPaint())
            c.restore()
        }
        c.restore()
        c.drawRect(dst, edge)

        // kisi-kisi: garis dibagi rata, makin banyak garis makin rapat
        if (gridOn) {
            for (i in 1..gridV) {
                val x = dst.left + dst.width() * i / (gridV + 1f)
                c.drawLine(x, dst.top, x, dst.bottom, gridDark)
                c.drawLine(x, dst.top, x, dst.bottom, gridLight)
            }
            for (i in 1..gridH) {
                val y = dst.top + dst.height() * i / (gridH + 1f)
                c.drawLine(dst.left, y, dst.right, y, gridDark)
                c.drawLine(dst.left, y, dst.right, y, gridLight)
            }
        }

        // garis putus-putus seleksi (ikut bergeser saat dipindah)
        val fl = project.floating
        val sp = selPath
        if (sp != null) {
            val extra: Matrix? = if (fl != null && !fl.xformObjs) fl.matrix() else null
            val out = Path()
            sp.transform(screenMatrix(extra), out)
            drawAnts(c, out)
        }
        if (g == G.LASSO) {
            val out = Path()
            lassoPath.transform(screenMatrix(null), out)
            drawAnts(c, out)
        }

        if (fl != null) {
            drawHandles(c, fl.o)
        } else {
            selected?.let { drawHandles(c, it) }
        }

        if (tool == Tool.VECTOR) {
            for ((i, pt) in vecPts.withIndex()) {
                val x = toSx(pt.x)
                val y = toSy(pt.y)
                val half = 5.5f * d
                ptFill.color = if (i == vecSel) ACCENT_COLOR else Color.WHITE
                c.drawRect(x - half, y - half, x + half, y + half, ptFill)
                c.drawRect(x - half, y - half, x + half, y + half, ptStroke)
            }
        }

        if (g == G.PICK) {
            val lx = pickSX
            val ly = pickSY - 70 * d
            val fp = Paint(Paint.ANTI_ALIAS_FLAG)
            fp.style = Paint.Style.FILL
            fp.color = if (pickValid) pickCol else Color.parseColor("#444444")
            c.drawCircle(lx, ly, 28 * d, fp)
            val rp = Paint(Paint.ANTI_ALIAS_FLAG)
            rp.style = Paint.Style.STROKE
            rp.strokeWidth = 3.5f * d
            rp.color = Color.WHITE
            c.drawCircle(lx, ly, 28 * d, rp)
            rp.strokeWidth = 1.5f * d
            rp.color = Color.BLACK
            c.drawCircle(pickSX, pickSY, 7 * d, rp)
            rp.color = Color.WHITE
            c.drawCircle(pickSX, pickSY, 5 * d, rp)
        }
    }

    // ---------- sentuhan ----------
    private fun cancelGesture() {
        if (g == G.PAINT) path.reset()
        if (g == G.LASSO) lassoPath.reset()
        if (g == G.PICK) {
            pickBmp?.recycle()
            pickBmp = null
        }
        if (g == G.MOVE || g == G.TL || g == G.BR || g == G.BL) {
            val so = startObj
            if (so != null) tgt?.assign(so)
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
        tgt = o
        startObj = o.dup()
        val r = Gfx.rectOf(o)
        startRect = r
        pending = if (project.floating?.o === o) null else snap()
        val cx = if (h == G.TL || h == G.BL) r.left else r.right
        val cy = if (h == G.TL) r.top else r.bottom
        grabX = bx - cx
        grabY = by - cy
        moved = false
    }

    private fun down(sx: Float, sy: Float, bx: Float, by: Float, inside: Boolean) {
        downX = bx; downY = by; downSX = sx; downSY = sy
        curX = bx; curY = by
        moved = false

        // sedang memindah / membesarkan sesuatu: hanya handle yang aktif
        val fl = project.floating
        if (fl != null) {
            val h = hitHandle(fl.o, sx, sy)
            if (h != null) {
                beginGesture(h, fl.o, bx, by)
                return
            }
            val r = Gfx.rectOf(fl.o)
            if (bx >= r.left && bx <= r.right && by >= r.top && by <= r.bottom) beginGesture(G.MOVE, fl.o, bx, by)
            return
        }

        if (pickCb != null) {
            startPickGesture(sx, sy, bx, by)
            return
        }

        when (tool) {
            Tool.FILL -> if (inside && activeOk()) fillAt(bx.toInt(), by.toInt())
            Tool.BRUSH -> if (inside && activeOk()) startPaint(bx, by)
            Tool.ERASER -> if (inside && !eraseColorMode && activeOk()) startPaint(bx, by)
            Tool.VECTOR -> vectorDown(sx, sy, bx, by, inside)
            Tool.SELECT -> {
                if (lassoMode) {
                    g = G.LASSO
                    lassoPath.reset()
                    lassoPath.moveTo(bx, by)
                    lastX = bx; lastY = by
                } else {
                    objectDown(sx, sy, bx, by, inside)
                }
            }
            else -> objectDown(sx, sy, bx, by, inside)
        }
    }

    private fun startPaint(bx: Float, by: Float) {
        g = G.PAINT
        lastX = bx; lastY = by
        path.reset()
        path.moveTo(bx, by)
    }

    private fun vectorDown(sx: Float, sy: Float, bx: Float, by: Float, inside: Boolean) {
        var best = -1
        var bd = 26 * d
        for (i in vecPts.indices) {
            val dd = hypot(sx - toSx(vecPts[i].x), sy - toSy(vecPts[i].y))
            if (dd <= bd) { bd = dd; best = i }
        }
        if (best >= 0) {
            vecSel = best
            g = G.VPT
            grabX = vecPts[best].x - bx
            grabY = vecPts[best].y - by
            invalidate()
        } else if (inside) {
            g = G.VADD
        }
    }

    private fun objectDown(sx: Float, sy: Float, bx: Float, by: Float, inside: Boolean) {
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

    private fun move(sx: Float, sy: Float, bx: Float, by: Float) {
        when (g) {
            G.PAINT -> {
                path.quadTo(lastX, lastY, (bx + lastX) / 2, (by + lastY) / 2)
                lastX = bx; lastY = by
                moved = true
            }
            G.CREATE -> { curX = bx; curY = by }
            G.TAP_TEXT -> if (hypot(sx - downSX, sy - downSY) > 20 * d) g = G.NONE
            G.LASSO -> {
                lassoPath.quadTo(lastX, lastY, (bx + lastX) / 2, (by + lastY) / 2)
                lastX = bx; lastY = by
                if (hypot(sx - downSX, sy - downSY) > 8 * d) moved = true
            }
            G.VPT -> {
                if (hypot(sx - downSX, sy - downSY) > 4 * d) moved = true
                if (moved && vecSel in vecPts.indices) {
                    vecPts[vecSel].x = bx + grabX
                    vecPts[vecSel].y = by + grabY
                }
            }
            G.VADD -> if (hypot(sx - downSX, sy - downSY) > 14 * d) g = G.NONE
            G.PICK -> updatePick(sx, sy, bx, by)
            G.MOVE, G.TL, G.BR, G.BL -> {
                val o = tgt ?: return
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
                } else if (h == G.TL) {
                    // bulatan atas: hanya meninggikan / memendekkan, lebar tetap, sisi bawah tetap
                    val bottom = r.bottom
                    val top = min(ty, bottom - 20f)
                    o.cy = (top + bottom) / 2
                    o.h = bottom - top
                } else {
                    // bulatan bawah: hanya melebarkan / menyempitkan, tinggi tetap, sisi kiri tetap
                    val left = r.left
                    val right = max(tx, left + 20f)
                    o.cx = (left + right) / 2
                    o.w = right - left
                }
            }
            else -> {}
        }
    }

    private fun up(bx: Float, by: Float) {
        when (g) {
            G.PAINT -> {
                val cnv = beginLayerEdit(tool == Tool.ERASER)
                cnv.save()
                clipSel(cnv)
                val p = strokePaint(true)
                if (moved) {
                    path.lineTo(lastX, lastY)
                    cnv.drawPath(path, p)
                } else {
                    cnv.drawPoint(downX, downY, p)
                }
                cnv.restore()
                path.reset()
            }
            G.CREATE -> {
                if (activeOk()) {
                    val o = buildShape(bx, by)
                    pushUndo()
                    layer.objs.add(o)
                    selectObj(layer, o)
                }
            }
            G.TAP_TEXT -> if (activeOk()) onRequestText?.invoke(downX, downY)
            G.LASSO -> {
                if (moved) {
                    lassoPath.lineTo(lastX, lastY)
                    lassoPath.close()
                    val rb = RectF()
                    lassoPath.computeBounds(rb, true)
                    if (rb.width() * sc() >= 12 * d && rb.height() * sc() >= 12 * d) {
                        selPath = Path(lassoPath)
                        selInv = false
                        onSelectionChanged?.invoke()
                    }
                } else if (selPath != null) {
                    selPath = null
                    selInv = false
                    onSelectionChanged?.invoke()
                }
                lassoPath.reset()
            }
            G.VADD -> {
                if (activeOk()) {
                    vecPts.add(PointF(downX, downY))
                    vecSel = vecPts.size - 1
                    onSelectionChanged?.invoke()
                    onHistoryChanged?.invoke()
                }
            }
            G.VPT -> {
                onSelectionChanged?.invoke()
            }
            G.PICK -> {
                val cb = pickCb
                if (pickValid && cb != null) {
                    pickCb = null
                    cb(pickCol)
                } else {
                    onMessage?.invoke("Tidak ada warna di titik itu, coba lagi")
                }
                pickBmp?.recycle()
                pickBmp = null
            }
            G.MOVE, G.TL, G.BR, G.BL -> {
                if (moved) {
                    val o = tgt
                    if (o != null && project.floating?.o !== o) commitGeom(o)
                    dirty = true
                }
            }
            else -> {}
        }
        g = G.NONE
        pending = null
        invalidate()
    }

    // ---------- ember cat (mengisi berdasarkan gambar semua layer, dibatasi seleksi) ----------
    private fun fillAt(sx: Int, sy: Int) {
        val w = project.w
        val h = project.h
        if (sx < 0 || sy < 0 || sx >= w || sy >= h) return

        val sel = selMaskArr()
        if (sel != null && !sel[sy * w + sx]) {
            onMessage?.invoke("Ketuk di area yang terseleksi")
            return
        }

        val comp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cc = Canvas(comp)
        cc.drawColor(project.bg)
        for (l in project.layers) if (!l.folder && project.isShown(l)) cc.drawBitmap(l.bmp, 0f, 0f, null)
        val cpx = IntArray(w * h)
        comp.getPixels(cpx, 0, w, 0, 0, w, h)
        comp.recycle()

        val target = cpx[sy * w + sx]
        val tol = 40
        fun similar(a: Int): Boolean =
            abs(Color.red(a) - Color.red(target)) <= tol &&
            abs(Color.green(a) - Color.green(target)) <= tol &&
            abs(Color.blue(a) - Color.blue(target)) <= tol

        fun ok(i: Int): Boolean = (sel == null || sel[i]) && similar(cpx[i])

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
            if (visited[y * w + x] || !ok(y * w + x)) continue
            var lx = x
            while (lx - 1 >= 0 && !visited[y * w + lx - 1] && ok(y * w + lx - 1)) lx--
            var rx = x
            while (rx + 1 < w && !visited[y * w + rx + 1] && ok(y * w + rx + 1)) rx++
            for (i in lx..rx) { visited[y * w + i] = true; lpx[y * w + i] = fill }
            for (ny in intArrayOf(y - 1, y + 1)) {
                if (ny < 0 || ny >= h) continue
                var inRun = false
                for (i in lx..rx) {
                    val good = !visited[ny * w + i] && ok(ny * w + i)
                    if (good && !inRun) { stack.addLast(i); stack.addLast(ny); inRun = true }
                    else if (!good) inRun = false
                }
            }
        }
        nb.setPixels(lpx, 0, w, 0, 0, w, h)
        invalidate()
    }
}
