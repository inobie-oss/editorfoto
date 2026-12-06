package com.example.editorfoto

import android.content.Context
import android.graphics.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.TreeMap
import java.util.TreeSet
import kotlin.math.max

enum class Tool { BRUSH, ERASER, SHAPE, TEXT, FILL, SELECT, ANIM }
enum class OType { RECT, CIRCLE, LINE, TEXT }

// keyframe satu objek: posisi, ukuran, ukuran huruf
data class KF(val cx: Float, val cy: Float, val w: Float, val h: Float, val ts: Float)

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
    val kf: TreeMap<Int, KF> = TreeMap()
) {
    fun dup() = Obj(type, cx, cy, w, h, fill, stroke, strokeW, shadow, flip, text, textSize, bold, italic, TreeMap<Int, KF>(kf))
    fun assign(s: Obj) { cx = s.cx; cy = s.cy; w = s.w; h = s.h; textSize = s.textSize }
    fun snapKF() = KF(cx, cy, w, h, textSize)
    fun useKF(k: KF) { cx = k.cx; cy = k.cy; w = k.w; h = k.h; textSize = k.ts }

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
                a.ts + (b.ts - a.ts) * t
            )
        }
        val c = dup()
        c.useKF(k)
        return c
    }
}

class Layer(var name: String, var bmp: Bitmap, val objs: ArrayList<Obj> = ArrayList())

class Project(val id: String, var name: String, val w: Int, val h: Int) {
    var bg = Color.WHITE
    val layers = ArrayList<Layer>()
    var active = 0
    var fps = 12
    var frames = 24
    val keyframes = TreeSet<Int>()
}

// ================= Penggambar =================
object Gfx {
    fun textPaint(o: Obj): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.textSize = o.textSize
        val st = if (o.bold && o.italic) Typeface.BOLD_ITALIC
        else if (o.bold) Typeface.BOLD
        else if (o.italic) Typeface.ITALIC
        else Typeface.NORMAL
        p.typeface = Typeface.create(Typeface.DEFAULT, st)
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

    // frame < 0 = pakai keadaan objek saat ini (live)
    fun compose(p: Project, c: Canvas, scale: Float, frame: Int, withBg: Boolean) {
        if (withBg) c.drawColor(p.bg)
        val bp = Paint(Paint.FILTER_BITMAP_FLAG)
        val dst = RectF(0f, 0f, p.w * scale, p.h * scale)
        for (l in p.layers) {
            c.drawBitmap(l.bmp, null, dst, bp)
            c.save()
            c.scale(scale, scale)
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

    fun save(c: Context, p: Project, thumb: Bitmap?) {
        val d = dir(c, p.id)
        d.mkdirs()
        val j = JSONObject()
        j.put("name", p.name); j.put("w", p.w); j.put("h", p.h); j.put("bg", p.bg)
        j.put("fps", p.fps); j.put("frames", p.frames); j.put("active", p.active)
        j.put("keyframes", JSONArray(p.keyframes.toList()))
        val la = JSONArray()
        val keep = HashSet<String>()
        p.layers.forEachIndexed { i, l ->
            val fn = "layer_$i.png"
            keep.add(fn)
            File(d, fn).outputStream().use { l.bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val lj = JSONObject()
            lj.put("name", l.name); lj.put("file", fn)
            val oa = JSONArray()
            for (o in l.objs) oa.put(objToJson(o))
            lj.put("objs", oa)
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
            val ka = j.optJSONArray("keyframes")
            if (ka != null) for (i in 0 until ka.length()) p.keyframes.add(ka.getInt(i))
            val la = j.getJSONArray("layers")
            for (i in 0 until la.length()) {
                val lj = la.getJSONObject(i)
                val opts = BitmapFactory.Options()
                opts.inMutable = true
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888
                val raw = BitmapFactory.decodeFile(File(d, lj.getString("file")).absolutePath, opts)
                val bmp = if (raw == null) Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888)
                else if (raw.isMutable) raw else raw.copy(Bitmap.Config.ARGB_8888, true)
                val l = Layer(lj.getString("name"), bmp)
                val oa = lj.optJSONArray("objs")
                if (oa != null) for (k in 0 until oa.length()) l.objs.add(objFromJson(oa.getJSONObject(k)))
                p.layers.add(l)
            }
            if (p.layers.isEmpty()) p.layers.add(Layer("Layer 1", Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888)))
            p.active = p.active.coerceIn(0, p.layers.size - 1)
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
        val ka = JSONArray()
        for ((f, k) in o.kf) {
            val kj = JSONObject()
            kj.put("f", f)
            kj.put("cx", k.cx.toDouble()); kj.put("cy", k.cy.toDouble())
            kj.put("w", k.w.toDouble()); kj.put("h", k.h.toDouble()); kj.put("ts", k.ts.toDouble())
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
        val ka = j.optJSONArray("kf")
        if (ka != null) for (i in 0 until ka.length()) {
            val k = ka.getJSONObject(i)
            o.kf[k.getInt("f")] = KF(
                k.getDouble("cx").toFloat(), k.getDouble("cy").toFloat(),
                k.getDouble("w").toFloat(), k.getDouble("h").toFloat(), k.getDouble("ts").toFloat()
            )
        }
        return o
    }
}
