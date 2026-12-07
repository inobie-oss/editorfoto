package com.example.editorfoto

import android.content.Context
import android.graphics.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.TreeMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class Tool { BRUSH, ERASER, SHAPE, TEXT, FILL, SELECT, ANIM, VECTOR }
enum class OType { RECT, CIRCLE, LINE, TEXT }

// keyframe satu objek: posisi, ukuran, ukuran huruf
// nv = nilai angka teks pada keyframe ini (NaN = teks bukan angka, tidak ikut dianimasikan)
data class KF(val cx: Float, val cy: Float, val w: Float, val h: Float, val ts: Float, val nv: Float = Float.NaN)

class Obj(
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
    var italic: Boolean = false,
    var corner: Float = 0f,
    val kf: TreeMap<Int, KF> = TreeMap(),
    var font: String = ""      // nama file font hasil import (kosong = font bawaan)
) {
    fun dup() = Obj(type, cx, cy, w, h, fill, stroke, strokeW, shadow, flip, text, textSize, bold, italic, corner, TreeMap<Int, KF>(kf), font)
    fun assign(s: Obj) { cx = s.cx; cy = s.cy; w = s.w; h = s.h; textSize = s.textSize }
    // teks yang isinya hanya bilangan bulat (mis. "1") bisa diubah slider Angka dan dianimasikan berhitung
    fun isNumber(): Boolean = type == OType.TEXT && NUM_RE.matches(text.trim())
    fun snapKF() = KF(cx, cy, w, h, textSize, if (isNumber()) text.trim().toFloat() else Float.NaN)

    // dipakai saat layer dipindah / dibesarkan: ubah posisi + ukuran objek dan semua keyframe-nya
    fun xf(sx: Float, sy: Float, tx: Float, ty: Float) {
        val k = (sx + sy) / 2f
        cx = cx * sx + tx; cy = cy * sy + ty
        w *= sx; h *= sy
        textSize = max(8f, textSize * k)
        val old = ArrayList<Pair<Int, KF>>()
        for ((f, v) in kf) old.add(f to v)
        for ((f, v) in old) {
            kf[f] = KF(v.cx * sx + tx, v.cy * sy + ty, v.w * sx, v.h * sy, max(8f, v.ts * k), v.nv)
        }
    }
    fun useKF(k: KF) {
        cx = k.cx; cy = k.cy; w = k.w; h = k.h; textSize = k.ts
        if (!k.nv.isNaN() && isNumber()) text = Math.round(k.nv).toString()
    }

    // keadaan objek pada frame f (interpolasi linear antar keyframe)
    fun at(f: Int): Obj {
        if (kf.isEmpty()) return this
        val lo = kf.floorEntry(f)
        val hi = kf.ceilingEntry(f)
        val k: KF = if (lo == null) {
            hi.value
        } else if (hi == null || lo.key == hi.key) {
            lo.value
        } else {
            val t = (f - lo.key).toFloat() / (hi.key - lo.key)
            val a = lo.value
            val b = hi.value
            KF(
                a.cx + (b.cx - a.cx) * t, a.cy + (b.cy - a.cy) * t,
                a.w + (b.w - a.w) * t, a.h + (b.h - a.h) * t,
                a.ts + (b.ts - a.ts) * t,
                if (a.nv.isNaN() || b.nv.isNaN()) a.nv else a.nv + (b.nv - a.nv) * t
            )
        }
        val c = dup()
        c.useKF(k)
        return c
    }

    companion object {
        val NUM_RE = Regex("-?[0-9]{1,9}")
    }
}

class Layer(
    var name: String,
    var bmp: Bitmap,
    val objs: ArrayList<Obj> = ArrayList(),
    val folder: Boolean = false
) {
    var parent: Layer? = null
    var open: Boolean = true
    var visible: Boolean = true   // ikon mata: false = layer (dan isinya) disembunyikan
}

// potongan isi layer yang sedang "melayang" (dipindah / dibesarkan)
class FloatPart(val layer: Layer, val bmp: Bitmap, val x: Float, val y: Float)

class Floating(
    val parts: List<FloatPart>,
    val src: RectF,
    val o: Obj,                // kotak handle saat ini (bertipe RECT)
    val layers: List<Layer>,
    val xformObjs: Boolean     // true = shape/teks di dalam layer ikut dipindah
) {
    fun matrix(): Matrix {
        val m = Matrix()
        m.setRectToRect(src, Gfx.rectOf(o), Matrix.ScaleToFit.FILL)
        return m
    }
}

class Project(val id: String, var name: String, val w: Int, val h: Int) {
    var bg = Color.WHITE
    val layers = ArrayList<Layer>()
    var active = 0
    var fps = 12
    var frames = 24
    var floating: Floating? = null

    fun depth(l: Layer): Int {
        var d = 0
        var p = l.parent
        while (p != null && d < 50) { d++; p = p.parent }
        return d
    }

    // layer benar-benar tampil di kanvas: matanya terbuka dan semua folder induknya juga terbuka
    fun isShown(l: Layer): Boolean {
        if (!l.visible) return false
        var p = l.parent
        var n = 0
        while (p != null && n < 50) {
            if (!p.visible) return false
            p = p.parent
            n++
        }
        return true
    }

    fun isVisibleRow(l: Layer): Boolean {
        var p = l.parent
        var n = 0
        while (p != null && n < 50) {
            if (!p.open) return false
            p = p.parent
            n++
        }
        return true
    }

    // urutan baris di panel layer: dari atas ke bawah, anak folder yang tertutup disembunyikan
    fun visibleRows(): List<Layer> {
        val out = ArrayList<Layer>()
        for (i in layers.indices.reversed()) if (isVisibleRow(layers[i])) out.add(layers[i])
        return out
    }

    fun descendants(f: Layer): List<Layer> {
        val out = ArrayList<Layer>()
        for (l in layers) {
            var p = l.parent
            var n = 0
            while (p != null && n < 50) {
                if (p === f) { out.add(l); break }
                p = p.parent
                n++
            }
        }
        return out
    }

    // anak folder selalu berada tepat di bawah folder-nya (urutan: anak dulu, header folder terakhir)
    fun normalize() {
        val act = layers.getOrNull(active)
        for (l in layers) {
            val p = l.parent
            if (p != null && (!layers.contains(p) || !p.folder || p === l)) l.parent = null
        }
        for (l in layers) {
            var p = l.parent
            var n = 0
            while (p != null && n < 60) {
                if (p === l) { l.parent = null; break }
                p = p.parent
                n++
            }
        }
        val src = ArrayList(layers)
        val out = ArrayList<Layer>()
        fun emit(parent: Layer?) {
            for (l in src) {
                if (l.parent === parent) {
                    emit(l)
                    out.add(l)
                }
            }
        }
        emit(null)
        for (l in src) if (!out.contains(l)) out.add(l)
        layers.clear()
        layers.addAll(out)
        active = if (act == null) 0 else layers.indexOf(act).coerceAtLeast(0)
    }
}

// ================= Font hasil import (.ttf / .otf) =================
object Fonts {
    private var dir: File? = null
    private val cache = HashMap<String, Typeface>()

    fun init(c: Context) {
        if (dir == null) dir = File(c.filesDir, "fonts").also { it.mkdirs() }
    }

    // nama file font yang sudah diimport, urut abjad
    fun list(): List<String> =
        (dir?.listFiles() ?: emptyArray()).filter { it.isFile }.map { it.name }.sortedBy { it.lowercase() }

    fun label(name: String) = name.substringBeforeLast('.')

    fun get(name: String): Typeface? {
        if (name.isEmpty()) return null
        cache[name]?.let { return it }
        val f = File(dir ?: return null, name)
        if (!f.exists()) return null
        return try {
            val t = Typeface.createFromFile(f)
            cache[name] = t
            t
        } catch (e: Exception) {
            null
        }
    }

    private fun safeName(n: String): String {
        val cleaned = n.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim()
        return if (cleaned.isEmpty()) "font.ttf" else cleaned
    }

    private fun saveBytes(name: String, bytes: ByteArray): String? {
        val d = dir ?: return null
        val f = File(d, safeName(name))
        f.writeBytes(bytes)
        // pastikan file benar-benar font yang valid
        return try {
            Typeface.createFromFile(f)
            cache.remove(f.name)
            f.name
        } catch (e: Exception) {
            f.delete()
            null
        }
    }

    // terima .ttf / .otf langsung, atau .zip dari dafont (semua .ttf/.otf di dalamnya diambil).
    // hasil: daftar nama font yang berhasil diimport
    fun import(c: Context, uri: android.net.Uri, displayName: String): List<String> {
        val out = ArrayList<String>()
        val lower = displayName.lowercase()
        val input = c.contentResolver.openInputStream(uri) ?: return out
        input.use { ins ->
            if (lower.endsWith(".zip")) {
                val zin = java.util.zip.ZipInputStream(ins)
                while (true) {
                    val e = zin.nextEntry ?: break
                    val n = e.name.substringAfterLast('/')
                    val ln = n.lowercase()
                    if (!e.isDirectory && !n.startsWith(".") && (ln.endsWith(".ttf") || ln.endsWith(".otf"))) {
                        val bytes = zin.readBytes()
                        saveBytes(n, bytes)?.let { out.add(it) }
                    }
                    zin.closeEntry()
                }
            } else if (lower.endsWith(".ttf") || lower.endsWith(".otf")) {
                saveBytes(displayName, ins.readBytes())?.let { out.add(it) }
            }
        }
        return out
    }
}

// ================= Penggambar =================
object Gfx {
    fun textPaint(o: Obj): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.textSize = o.textSize
        val base = Fonts.get(o.font) ?: Typeface.DEFAULT
        val st = if (o.bold && o.italic) Typeface.BOLD_ITALIC
        else if (o.bold) Typeface.BOLD
        else if (o.italic) Typeface.ITALIC
        else Typeface.NORMAL
        p.typeface = Typeface.create(base, st)
        return p
    }

    fun rectOf(o: Obj): RectF {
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

    private fun shadow(p: Paint) = p.setShadowLayer(14f, 8f, 8f, Color.argb(160, 0, 0, 0))

    private fun drawShape(c: Canvas, o: Obj, r: RectF, p: Paint) {
        if (o.type == OType.RECT) {
            val rad = if (o.corner > 0f) o.corner * min(r.width(), r.height()) / 2f else 0f
            if (rad > 0.5f) c.drawRoundRect(r, rad, rad, p) else c.drawRect(r, p)
        } else {
            c.drawOval(r, p)
        }
    }

    fun drawObj(c: Canvas, o: Obj) {
        val r = rectOf(o)
        when (o.type) {
            OType.RECT, OType.CIRCLE -> {
                var shadowUsed = false
                if (o.fill != 0) {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG)
                    p.style = Paint.Style.FILL
                    p.color = o.fill
                    if (o.shadow) { shadow(p); shadowUsed = true }
                    drawShape(c, o, r, p)
                }
                if (o.stroke != 0 && o.strokeW > 0) {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG)
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = o.strokeW
                    p.strokeJoin = Paint.Join.ROUND
                    p.color = o.stroke
                    if (o.shadow && !shadowUsed) shadow(p)
                    drawShape(c, o, r, p)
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

    // frame < 0 = pakai keadaan objek saat ini (live)
    fun compose(p: Project, c: Canvas, scale: Float, frame: Int, withBg: Boolean) {
        if (withBg) c.drawColor(p.bg)
        val bp = Paint(Paint.FILTER_BITMAP_FLAG)
        val dst = RectF(0f, 0f, p.w * scale, p.h * scale)
        val fl = p.floating
        for (l in p.layers) {
            if (l.folder || !p.isShown(l)) continue
            c.drawBitmap(l.bmp, null, dst, bp)
            var fm: Matrix? = null
            if (fl != null) {
                val m = fl.matrix()
                for (part in fl.parts) {
                    if (part.layer === l) {
                        c.save()
                        c.scale(scale, scale)
                        c.concat(m)
                        c.drawBitmap(part.bmp, part.x, part.y, bp)
                        c.restore()
                    }
                }
                if (fl.xformObjs && fl.layers.contains(l)) fm = m
            }
            c.save()
            c.scale(scale, scale)
            if (fm != null) c.concat(fm)
            for (o in l.objs) drawObj(c, if (frame < 0) o else o.at(frame))
            c.restore()
        }
    }

    fun render(b: Bitmap, p: Project, frame: Int, withBg: Boolean) {
        val c = Canvas(b)
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        compose(p, c, b.width / p.w.toFloat(), frame, withBg)
    }

    fun thumb(p: Project, side: Int = 360): Bitmap {
        val s = side / max(p.w, p.h).toFloat()
        val b = Bitmap.createBitmap(max(1, (p.w * s).toInt()), max(1, (p.h * s).toInt()), Bitmap.Config.ARGB_8888)
        render(b, p, -1, true)
        return b
    }
}

// ================= Penyimpanan proyek =================
object Store {
    class Meta(val id: String, val name: String, val w: Int, val h: Int, val time: Long, val thumb: File)

    private fun root(c: Context): File {
        val f = File(c.filesDir, "projects")
        f.mkdirs()
        return f
    }

    private fun dir(c: Context, id: String) = File(root(c), id)

    fun list(c: Context): List<Meta> {
        val out = ArrayList<Meta>()
        for (d in root(c).listFiles() ?: emptyArray()) {
            val m = File(d, "meta.json")
            if (!m.exists()) continue
            try {
                val j = JSONObject(m.readText())
                out.add(Meta(d.name, j.getString("name"), j.getInt("w"), j.getInt("h"), m.lastModified(), File(d, "thumb.png")))
            } catch (e: Exception) {
            }
        }
        return out.sortedByDescending { it.time }
    }

    fun create(c: Context, name: String, w: Int, h: Int, image: Bitmap?): Project {
        val p = Project(System.currentTimeMillis().toString(), name, w, h)
        val l1 = Layer(if (image != null) "Gambar" else "Layer 1", Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888))
        if (image != null) Canvas(l1.bmp).drawBitmap(image, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        p.layers.add(l1)
        if (image != null) {
            p.layers.add(Layer("Layer 2", Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
            p.active = 1
        }
        save(c, p, Gfx.thumb(p))
        return p
    }

    fun delete(c: Context, id: String) { dir(c, id).deleteRecursively() }

    fun rename(c: Context, id: String, name: String) {
        val m = File(dir(c, id), "meta.json")
        val j = JSONObject(m.readText())
        j.put("name", name)
        m.writeText(j.toString())
    }

    private fun idxOf(p: Project, l: Layer?): Int = if (l == null) -1 else p.layers.indexOf(l)

    fun save(c: Context, p: Project, thumb: Bitmap?) {
        val d = dir(c, p.id)
        d.mkdirs()
        val j = JSONObject()
        j.put("name", p.name); j.put("w", p.w); j.put("h", p.h); j.put("bg", p.bg)
        j.put("fps", p.fps); j.put("frames", p.frames); j.put("active", p.active)
        val la = JSONArray()
        val keep = HashSet<String>()
        p.layers.forEachIndexed { i, l ->
            val lj = JSONObject()
            lj.put("name", l.name)
            lj.put("folder", l.folder)
            lj.put("open", l.open)
            lj.put("visible", l.visible)
            lj.put("parent", idxOf(p, l.parent))
            if (!l.folder) {
                val fn = "layer_$i.png"
                keep.add(fn)
                File(d, fn).outputStream().use { l.bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                lj.put("file", fn)
                val oa = JSONArray()
                for (o in l.objs) oa.put(objToJson(o))
                lj.put("objs", oa)
            }
            la.put(lj)
        }
        j.put("layers", la)
        d.listFiles()?.forEach { if (it.name.startsWith("layer_") && it.name !in keep) it.delete() }
        if (thumb != null) File(d, "thumb.png").outputStream().use { thumb.compress(Bitmap.CompressFormat.PNG, 90, it) }
        File(d, "meta.json").writeText(j.toString())
    }

    fun load(c: Context, id: String): Project? {
        try {
            val d = dir(c, id)
            val j = JSONObject(File(d, "meta.json").readText())
            val p = Project(id, j.getString("name"), j.getInt("w"), j.getInt("h"))
            p.bg = j.optInt("bg", Color.WHITE)
            p.fps = j.optInt("fps", 12)
            p.frames = j.optInt("frames", 24)
            p.active = j.optInt("active", 0)
            val la = j.getJSONArray("layers")
            val parents = IntArray(la.length()) { -1 }
            for (i in 0 until la.length()) {
                val lj = la.getJSONObject(i)
                parents[i] = lj.optInt("parent", -1)
                val isFolder = lj.optBoolean("folder", false)
                val l: Layer
                if (isFolder) {
                    l = Layer(lj.getString("name"), Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), ArrayList(), true)
                } else {
                    val opts = BitmapFactory.Options()
                    opts.inMutable = true
                    opts.inPreferredConfig = Bitmap.Config.ARGB_8888
                    val raw = BitmapFactory.decodeFile(File(d, lj.getString("file")).absolutePath, opts)
                    val bmp = if (raw == null) Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888)
                    else if (raw.isMutable) raw else raw.copy(Bitmap.Config.ARGB_8888, true)
                    l = Layer(lj.getString("name"), bmp)
                    val oa = lj.optJSONArray("objs")
                    if (oa != null) for (k in 0 until oa.length()) l.objs.add(objFromJson(oa.getJSONObject(k)))
                }
                l.open = lj.optBoolean("open", true)
                l.visible = lj.optBoolean("visible", true)
                p.layers.add(l)
            }
            for (i in parents.indices) {
                val pi = parents[i]
                if (pi >= 0 && pi < p.layers.size && pi != i) p.layers[i].parent = p.layers[pi]
            }
            if (p.layers.none { !it.folder }) p.layers.add(0, Layer("Layer 1", Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888)))
            p.active = p.active.coerceIn(0, p.layers.size - 1)
            p.normalize()
            if (p.layers[p.active].folder) {
                val firstReal = p.layers.indexOfFirst { !it.folder }
                if (firstReal >= 0) p.active = firstReal
            }
            return p
        } catch (e: Exception) {
            return null
        }
    }

    private fun objToJson(o: Obj): JSONObject {
        val j = JSONObject()
        j.put("t", o.type.name)
        j.put("cx", o.cx.toDouble()); j.put("cy", o.cy.toDouble())
        j.put("w", o.w.toDouble()); j.put("h", o.h.toDouble())
        j.put("fill", o.fill); j.put("stroke", o.stroke); j.put("sw", o.strokeW.toDouble())
        j.put("sh", o.shadow); j.put("fl", o.flip)
        j.put("text", o.text); j.put("ts", o.textSize.toDouble())
        j.put("b", o.bold); j.put("i", o.italic)
        j.put("cr", o.corner.toDouble())
        j.put("font", o.font)
        val ka = JSONArray()
        for ((f, k) in o.kf) {
            val kj = JSONObject()
            kj.put("f", f)
            kj.put("cx", k.cx.toDouble()); kj.put("cy", k.cy.toDouble())
            kj.put("w", k.w.toDouble()); kj.put("h", k.h.toDouble()); kj.put("ts", k.ts.toDouble())
            if (!k.nv.isNaN()) kj.put("nv", k.nv.toDouble())
            ka.put(kj)
        }
        j.put("kf", ka)
        return j
    }

    private fun objFromJson(j: JSONObject): Obj {
        val o = Obj(
            OType.valueOf(j.getString("t")),
            j.getDouble("cx").toFloat(), j.getDouble("cy").toFloat(),
            j.getDouble("w").toFloat(), j.getDouble("h").toFloat()
        )
        o.fill = j.getInt("fill"); o.stroke = j.getInt("stroke"); o.strokeW = j.getDouble("sw").toFloat()
        o.shadow = j.getBoolean("sh"); o.flip = j.getBoolean("fl")
        o.text = j.optString("text", ""); o.textSize = j.getDouble("ts").toFloat()
        o.bold = j.getBoolean("b"); o.italic = j.getBoolean("i")
        o.corner = j.optDouble("cr", 0.0).toFloat()
        o.font = j.optString("font", "")
        val ka = j.optJSONArray("kf")
        if (ka != null) for (i in 0 until ka.length()) {
            val k = ka.getJSONObject(i)
            o.kf[k.getInt("f")] = KF(
                k.getDouble("cx").toFloat(), k.getDouble("cy").toFloat(),
                k.getDouble("w").toFloat(), k.getDouble("h").toFloat(), k.getDouble("ts").toFloat(),
                if (k.has("nv")) k.getDouble("nv").toFloat() else Float.NaN
            )
        }
        return o
    }
}
