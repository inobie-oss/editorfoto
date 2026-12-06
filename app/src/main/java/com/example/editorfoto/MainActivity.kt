package com.example.editorfoto

import android.app.Activity
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Bundle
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
import kotlin.math.max
import kotlin.math.min

// ================= Tool =================
enum class Tool { BRUSH, ERASER, SHAPE, TEXT, FILL }
enum class ShapeType { RECT, CIRCLE, LINE }

// ================= Kanvas =================
class CanvasView(ctx: android.content.Context) : View(ctx) {

    var tool = Tool.BRUSH
    var shapeType = ShapeType.RECT
    var color = Color.BLACK
    var strokeSize = 12f
    var pendingText: String = ""

    private var bitmap: Bitmap = newBlank(1080, 1440)
    private var canvas = Canvas(bitmap)
    private val undoStack = ArrayList<Bitmap>()
    private val redoStack = ArrayList<Bitmap>()

    private val path = Path()
    private var lastX = 0f
    private var lastY = 0f
    private var startX = 0f
    private var startY = 0f
    private var curX = 0f
    private var curY = 0f
    private var drawing = false

    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()

    private fun newBlank(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(b).drawColor(Color.WHITE)
        return b
    }

    fun setImage(src: Bitmap) {
        val maxSide = 2048f
        val s = min(1f, maxSide / max(src.width, src.height))
        val w = (src.width * s).toInt()
        val h = (src.height * s).toInt()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.WHITE)
        c.drawBitmap(Bitmap.createScaledBitmap(src, w, h, true), 0f, 0f, null)
        bitmap = b
        canvas = Canvas(bitmap)
        undoStack.clear(); redoStack.clear()
        invalidate()
    }

    fun getBitmap(): Bitmap = bitmap

    fun canUndo() = undoStack.isNotEmpty()
    fun canRedo() = redoStack.isNotEmpty()
    var onHistoryChanged: (() -> Unit)? = null

    private fun pushUndo() {
        undoStack.add(bitmap.copy(Bitmap.Config.ARGB_8888, true))
        if (undoStack.size > 30) undoStack.removeAt(0)
        redoStack.clear()
        onHistoryChanged?.invoke()
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.add(bitmap.copy(Bitmap.Config.ARGB_8888, true))
        bitmap = undoStack.removeAt(undoStack.size - 1)
        canvas = Canvas(bitmap)
        invalidate(); onHistoryChanged?.invoke()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(bitmap.copy(Bitmap.Config.ARGB_8888, true))
        bitmap = redoStack.removeAt(redoStack.size - 1)
        canvas = Canvas(bitmap)
        invalidate(); onHistoryChanged?.invoke()
    }

    fun clearAll() {
        pushUndo()
        canvas.drawColor(Color.WHITE)
        invalidate()
    }

    // --- konversi koordinat layar -> bitmap ---
    private fun updateDst() {
        val s = min(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        val w = bitmap.width * s
        val h = bitmap.height * s
        val l = (width - w) / 2f
        val t = (height - h) / 2f
        dst.set(l, t, l + w, t + h)
    }

    private fun toBmpX(x: Float) = (x - dst.left) / dst.width() * bitmap.width
    private fun toBmpY(y: Float) = (y - dst.top) / dst.height() * bitmap.height

    private fun strokePaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = strokeSize
        color = if (tool == Tool.ERASER) Color.WHITE else this@CanvasView.color
    }

    private fun drawShape(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) {
        val p = strokePaint()
        when (shapeType) {
            ShapeType.RECT -> c.drawRect(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2), p)
            ShapeType.CIRCLE -> c.drawOval(RectF(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2)), p)
            ShapeType.LINE -> c.drawLine(x1, y1, x2, y2, p)
        }
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.parseColor("#E9E9E9"))
        updateDst()
        c.drawBitmap(bitmap, null, dst, bmpPaint)

        // pratinjau sementara
        if (drawing) {
            c.save()
            c.clipRect(dst)
            c.translate(dst.left, dst.top)
            val s = dst.width() / bitmap.width
            c.scale(s, s)
            when (tool) {
                Tool.BRUSH, Tool.ERASER -> c.drawPath(path, strokePaint())
                Tool.SHAPE -> drawShape(c, startX, startY, curX, curY)
                else -> {}
            }
            c.restore()
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = toBmpX(e.x)
        val y = toBmpY(e.y)
        val inside = x >= 0 && y >= 0 && x < bitmap.width && y < bitmap.height

        when (e.action) {
            MotionEvent.ACTION_DOWN -> {
                if (!inside) return false
                when (tool) {
                    Tool.FILL -> {
                        pushUndo()
                        floodFill(x.toInt(), y.toInt(), color)
                        invalidate()
                    }
                    Tool.TEXT -> {
                        if (pendingText.isNotEmpty()) {
                            pushUndo()
                            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = this@CanvasView.color
                                textSize = strokeSize * 4f + 24f
                                typeface = Typeface.DEFAULT_BOLD
                            }
                            canvas.drawText(pendingText, x, y, p)
                            invalidate()
                        }
                    }
                    else -> {
                        drawing = true
                        startX = x; startY = y; curX = x; curY = y
                        lastX = x; lastY = y
                        path.reset(); path.moveTo(x, y)
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> if (drawing) {
                curX = x; curY = y
                if (tool == Tool.BRUSH || tool == Tool.ERASER) {
                    path.quadTo(lastX, lastY, (x + lastX) / 2, (y + lastY) / 2)
                    lastX = x; lastY = y
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (drawing) {
                drawing = false
                pushUndo()
                when (tool) {
                    Tool.BRUSH, Tool.ERASER -> {
                        path.lineTo(lastX, lastY)
                        canvas.drawPath(path, strokePaint())
                    }
                    Tool.SHAPE -> drawShape(canvas, startX, startY, x, y)
                    else -> {}
                }
                path.reset()
                invalidate()
            }
        }
        return true
    }

    // --- ember cat (flood fill berbasis scanline) ---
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
    private val toolButtons = HashMap<Tool, TextView>()
    private val REQ_PICK = 101

    private val palette = intArrayOf(
        Color.BLACK, Color.WHITE, Color.parseColor("#6B6B6B"),
        Color.parseColor("#E53935"), Color.parseColor("#1E88E5"),
        Color.parseColor("#43A047"), Color.parseColor("#FDD835")
    )

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }

        // ---- Bar atas: Buka | Undo | Redo | Simpan ----
        val top = LinearLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        fun topBtn(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { onClick() }
        }
        top.addView(topBtn("Buka") { pickImage() })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        undoBtn = topBtn("↶ Undo") { cv.undo() }
        redoBtn = topBtn("↷ Redo") { cv.redo() }
        top.addView(undoBtn); top.addView(redoBtn)
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(topBtn("Baru") { cv.clearAll() })
        top.addView(topBtn("Simpan") { saveImage() })
        root.addView(top, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        // ---- Kanvas di tengah ----
        cv = CanvasView(this)
        cv.onHistoryChanged = { refreshHistory() }
        root.addView(cv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // ---- Bar bawah: warna + ukuran + tools ----
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        // palet warna
        val colorRow = LinearLayout(this).apply { gravity = Gravity.CENTER }
        for (c in palette) {
            val dot = View(this).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(c)
                    setStroke(dp(2), Color.WHITE)
                }
                setOnClickListener { cv.color = c }
            }
            colorRow.addView(dot, LinearLayout.LayoutParams(dp(30), dp(30)).apply {
                setMargins(dp(6), 0, dp(6), 0)
            })
        }
        bottom.addView(colorRow)

        // slider ukuran
        val sizeRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        sizeRow.addView(TextView(this).apply {
            text = "Ukuran"; setTextColor(Color.WHITE); textSize = 12f
        })
        val seek = SeekBar(this).apply {
            max = 80; progress = 12
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                    cv.strokeSize = max(2, p).toFloat()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        sizeRow.addView(seek, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bottom.addView(sizeRow)

        // tombol tools
        val toolRow = LinearLayout(this).apply { weightSum = 5f }
        fun toolBtn(t: Tool, label: String) {
            val b = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(12))
                setOnClickListener { selectTool(t) }
            }
            toolButtons[t] = b
            toolRow.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(3), dp(6), dp(3), 0)
            })
        }
        toolBtn(Tool.BRUSH, "Brush")
        toolBtn(Tool.ERASER, "Hapus")
        toolBtn(Tool.SHAPE, "Shape")
        toolBtn(Tool.TEXT, "Teks")
        toolBtn(Tool.FILL, "Cat")
        bottom.addView(toolRow)

        root.addView(bottom, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setContentView(root)

        selectTool(Tool.BRUSH)
        refreshHistory()
    }

    private fun selectTool(t: Tool) {
        when (t) {
            Tool.SHAPE -> {
                val names = arrayOf("Persegi", "Lingkaran", "Garis")
                AlertDialog.Builder(this).setTitle("Pilih shape")
                    .setItems(names) { _, i ->
                        cv.shapeType = ShapeType.values()[i]
                        applyTool(Tool.SHAPE)
                    }.show()
                return
            }
            Tool.TEXT -> {
                val input = EditText(this).apply {
                    hint = "Ketik teks, lalu ketuk kanvas"
                    inputType = InputType.TYPE_CLASS_TEXT
                    setText(cv.pendingText)
                }
                AlertDialog.Builder(this).setTitle("Teks").setView(input)
                    .setPositiveButton("OK") { _, _ ->
                        cv.pendingText = input.text.toString()
                        applyTool(Tool.TEXT)
                    }
                    .setNegativeButton("Batal", null).show()
                return
            }
            else -> applyTool(t)
        }
    }

    private fun applyTool(t: Tool) {
        cv.tool = t
        for ((tool, btn) in toolButtons) {
            val active = tool == t
            btn.setBackgroundColor(if (active) Color.WHITE else Color.parseColor("#222222"))
            btn.setTextColor(if (active) Color.BLACK else Color.WHITE)
        }
    }

    private fun refreshHistory() {
        undoBtn.alpha = if (cv.canUndo()) 1f else 0.35f
        redoBtn.alpha = if (cv.canRedo()) 1f else 0.35f
    }

    // ---- Buka gambar dari galeri ----
    private fun pickImage() {
        val i = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }
        startActivityForResult(Intent.createChooser(i, "Pilih foto"), REQ_PICK)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK && resultCode == Activity.RESULT_OK) {
            val uri: Uri = data?.data ?: return
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it)?.let { bmp -> cv.setImage(bmp) }
            }
        }
    }

    // ---- Simpan ke galeri (folder Pictures/EditorFoto) ----
    private fun saveImage() {
        try {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME,
                    "edit_${System.currentTimeMillis()}.png")
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/EditorFoto")
                }
            }
            val uri = contentResolver.insert(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
            ) ?: throw Exception("gagal membuat file")
            contentResolver.openOutputStream(uri)?.use {
                cv.getBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            Toast.makeText(this, "Tersimpan di Pictures/EditorFoto", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal menyimpan: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
