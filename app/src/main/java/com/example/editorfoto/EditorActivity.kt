package com.example.editorfoto

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import kotlin.math.max
import kotlin.math.min

class EditorActivity : AppCompatActivity() {

    private lateinit var project: Project
    private lateinit var cv: CanvasView
    private lateinit var undoBtn: TextView
    private lateinit var redoBtn: TextView
    private lateinit var optScroll: ScrollView
    private lateinit var opt: LinearLayout
    private lateinit var layerPanel: LinearLayout
    private lateinit var timeline: LinearLayout
    private lateinit var frameBox: LinearLayout
    private lateinit var frameScroll: HorizontalScrollView
    private lateinit var playBtn: TextView
    private lateinit var frameLabel: TextView
    private var layerBtn: TextView? = null
    private val toolButtons = HashMap<Tool, TextView>()
    private val cells = ArrayList<TextView>()
    private var layerOpen = false
    private var playing = false
    private var photoSize = 1080
    private var videoSize = 1080
    private val handler = Handler(Looper.getMainLooper())
    private val timelineDp = 128
    private val panelBg = Color.parseColor("#F0000000")

    private val ticker = object : Runnable {
        override fun run() {
            if (!playing) return
            cv.setFrame(cv.currentFrame % project.frames + 1)
            refreshFrames(true)
            handler.postDelayed(this, 1000L / project.fps)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        val id = intent.getStringExtra("id")
        val p = if (id != null) Store.load(this, id) else null
        if (p == null) {
            Toast.makeText(this, "Proyek tidak bisa dibuka", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        project = p

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.WHITE)

        // ---- bar atas ----
        val top = LinearLayout(this)
        top.setBackgroundColor(Color.BLACK)
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(4), dp(4), dp(4), dp(4))
        fun topBtn(text: String, onClick: () -> Unit): TextView {
            val t = label(text, 14f)
            t.gravity = Gravity.CENTER
            t.setPadding(dp(14), dp(10), dp(14), dp(10))
            t.setOnClickListener { onClick() }
            return t
        }
        top.addView(topBtn("‹ Proyek") { finish() })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        undoBtn = topBtn("↶") { cv.undo() }
        redoBtn = topBtn("↷") { cv.redo() }
        top.addView(undoBtn)
        top.addView(redoBtn)
        top.addView(topBtn("Export foto") { showExportPhoto() })
        root.addView(top, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        // ---- area tengah: kanvas + panel yang menumpuk di atasnya ----
        val host = FrameLayout(this)
        cv = CanvasView(this)
        cv.onHistoryChanged = { refreshHistory(); if (cv.tool == Tool.ANIM) refreshFrames(false) }
        cv.onSelectionChanged = { refreshPanels() }
        cv.onLayersChanged = { if (layerOpen) buildLayerPanel() }
        cv.onRequestText = { x, y -> showTextDialog("") { t -> cv.addText(t, x, y) } }
        cv.onMessage = { m -> Toast.makeText(this, m, Toast.LENGTH_SHORT).show() }
        host.addView(cv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val overlay = LinearLayout(this)
        overlay.orientation = LinearLayout.VERTICAL

        opt = LinearLayout(this)
        opt.orientation = LinearLayout.VERTICAL
        opt.setPadding(dp(8), dp(6), dp(8), dp(4))
        optScroll = ScrollView(this)
        optScroll.setBackgroundColor(panelBg)
        optScroll.addView(opt)
        overlay.addView(optScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        layerPanel = LinearLayout(this)
        layerPanel.orientation = LinearLayout.VERTICAL
        layerPanel.setBackgroundColor(panelBg)
        layerPanel.setPadding(dp(8), dp(6), dp(8), dp(6))
        layerPanel.visibility = View.GONE
        overlay.addView(layerPanel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        buildTimeline()
        timeline.visibility = View.GONE
        overlay.addView(timeline, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(timelineDp)))

        host.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        root.addView(host, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // ---- toolbar bawah (bisa digeser ke samping) ----
        val toolScroll = HorizontalScrollView(this)
        toolScroll.setBackgroundColor(Color.BLACK)
        toolScroll.isHorizontalScrollBarEnabled = false
        val toolRow = LinearLayout(this)
        toolRow.setPadding(dp(4), dp(6), dp(4), dp(8))
        fun toolBtn(t: Tool, text: String) {
            val b = label(text, 13f)
            b.gravity = Gravity.CENTER
            b.setPadding(0, dp(12), 0, dp(12))
            b.setOnClickListener { selectTool(t) }
            toolButtons[t] = b
            val lp = LinearLayout.LayoutParams(dp(66), ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(dp(3), 0, dp(3), 0)
            toolRow.addView(b, lp)
        }
        toolBtn(Tool.BRUSH, "Brush")
        toolBtn(Tool.ERASER, "Hapus")
        toolBtn(Tool.SHAPE, "Shape")
        toolBtn(Tool.TEXT, "Teks")
        toolBtn(Tool.FILL, "Cat")
        toolBtn(Tool.SELECT, "Pilih")
        val lb = label("Layer", 13f)
        lb.gravity = Gravity.CENTER
        lb.setPadding(0, dp(12), 0, dp(12))
        lb.setOnClickListener { toggleLayer() }
        layerBtn = lb
        val llp = LinearLayout.LayoutParams(dp(66), ViewGroup.LayoutParams.WRAP_CONTENT)
        llp.setMargins(dp(3), 0, dp(3), 0)
        toolRow.addView(lb, llp)
        toolBtn(Tool.ANIM, "Animasi")
        toolScroll.addView(toolRow)
        root.addView(toolScroll, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        setContentView(root)

        cv.load(project)
        applyTool(Tool.BRUSH)
        refreshHistory()
    }

    override fun onPause() {
        super.onPause()
        if (!::project.isInitialized) return
        stopPlay()
        saveProject()
    }

    private fun saveProject() {
        if (!cv.dirty) return
        try {
            Store.save(this, project, Gfx.thumb(project))
            cv.dirty = false
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal menyimpan proyek", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- tools ----------
    private fun styleTool(b: TextView, active: Boolean) {
        b.setBackgroundColor(if (active) Color.WHITE else Color.parseColor("#222222"))
        b.setTextColor(if (active) Color.BLACK else Color.WHITE)
    }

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
        stopPlay()
        cv.tool = t
        layerOpen = false
        for ((tool, btn) in toolButtons) styleTool(btn, tool == t)
        layerBtn?.let { styleTool(it, false) }
        val anim = t == Tool.ANIM
        timeline.visibility = if (anim) View.VISIBLE else View.GONE
        // hanya timeline yang menggeser kanvas; panel lain menumpuk di atasnya
        val lp = cv.layoutParams as FrameLayout.LayoutParams
        lp.bottomMargin = if (anim) dp(timelineDp) else 0
        cv.layoutParams = lp
        if (anim) {
            buildFrames()
            refreshFrames(false)
        }
        refreshPanels()
    }

    private fun toggleLayer() {
        if (cv.tool == Tool.ANIM) applyTool(Tool.SELECT)
        layerOpen = !layerOpen
        layerBtn?.let { styleTool(it, layerOpen) }
        refreshPanels()
    }

    private fun refreshHistory() {
        undoBtn.alpha = if (cv.canUndo()) 1f else 0.35f
        redoBtn.alpha = if (cv.canRedo()) 1f else 0.35f
    }

    private fun refreshPanels() {
        val anim = cv.tool == Tool.ANIM
        layerPanel.visibility = if (layerOpen) View.VISIBLE else View.GONE
        optScroll.visibility = if (layerOpen || anim) View.GONE else View.VISIBLE
        if (layerOpen) buildLayerPanel() else if (!anim) buildOptions()
    }

    // ---------- panel opsi tool ----------
    private fun buildOptions() {
        opt.removeAllViews()
        val lp = optScroll.layoutParams
        val sel = cv.selected
        val objTool = cv.tool == Tool.SHAPE || cv.tool == Tool.TEXT || cv.tool == Tool.SELECT
        if (objTool && sel != null) {
            lp.height = dp(190)
            buildObjectPanel(sel)
        } else {
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            when (cv.tool) {
                Tool.BRUSH -> {
                    opt.addView(palette(false, cv.color) { cv.color = it })
                    opt.addView(slider("Brush", 1, 100, cv.brushSize.toInt(), " px", {}, { cv.brushSize = it.toFloat() }))
                }
                Tool.ERASER -> {
                    opt.addView(slider("Penghapus", 1, 200, cv.eraserSize.toInt(), " px", {}, { cv.eraserSize = it.toFloat() }))
                }
                Tool.FILL -> {
                    opt.addView(hint("Ketuk area di kanvas untuk mengisi warna"))
                    opt.addView(palette(false, cv.color) { cv.color = it })
                }
                Tool.SHAPE -> {
                    opt.addView(hint("Seret di kanvas untuk membuat shape, atau ketuk untuk ukuran standar"))
                    opt.addView(palette(false, cv.color) { cv.color = it })
                }
                Tool.TEXT -> {
                    opt.addView(hint("Ketuk kanvas untuk menambah teks"))
                    opt.addView(palette(false, cv.color) { cv.color = it })
                }
                Tool.SELECT -> opt.addView(hint("Ketuk shape atau teks untuk memilih dan mengeditnya"))
                else -> {}
            }
        }
        optScroll.layoutParams = lp
    }

    private fun shadowChip(o: Obj): TextView = chip("Bayangan", o.shadow) { t ->
        cv.editSelected(true) { it.shadow = !it.shadow }
        styleChip(t, cv.selected?.shadow == true)
    }

    private fun buildObjectPanel(o: Obj) {
        if (o.type == OType.TEXT) {
            opt.addView(labeled("Warna", palette(false, o.fill) { c -> cv.editSelected(true) { it.fill = c } }))
            opt.addView(labeled("Outline", palette(true, o.stroke) { c -> cv.editSelected(true) { it.stroke = c } }))
            opt.addView(slider("Tebal outline", 1, 40, o.strokeW.toInt().coerceIn(1, 40), " px",
                { cv.pushUndo() }, { v -> cv.editSelected(false) { it.strokeW = v.toFloat() } }))
            val r1 = hbox()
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
            opt.addView(r1)
        } else {
            if (o.type != OType.LINE) {
                opt.addView(labeled("Isi", palette(true, o.fill) { c -> cv.editSelected(true) { it.fill = c } }))
            }
            opt.addView(labeled("Garis", palette(o.type != OType.LINE, o.stroke) { c -> cv.editSelected(true) { it.stroke = c } }))
            opt.addView(slider("Tebal garis", 1, 60, o.strokeW.toInt().coerceIn(1, 60), " px",
                { cv.pushUndo() }, { v -> cv.editSelected(false) { it.strokeW = v.toFloat() } }))
            val r1 = hbox()
            addChip(r1, shadowChip(o))
            opt.addView(r1)
        }
        val r2 = hbox()
        addChip(r2, chip("Hapus", false) { _ -> cv.deleteSelected() })
        addChip(r2, chip("Selesai", true) { _ -> cv.deselect() })
        opt.addView(r2)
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

    // ---------- panel layer ----------
    private fun buildLayerPanel() {
        layerPanel.removeAllViews()
        val head = hbox()
        head.addView(label("Layer", 16f))
        head.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        addChip(head, chip("+", false) { _ -> cv.addLayer() })
        addChip(head, chip("Hapus", false) { _ -> cv.deleteActiveLayer() })
        layerPanel.addView(head)
        layerPanel.addView(labeled("Kanvas", palette(false, project.bg) { c -> cv.setBg(c) }))

        val sv = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        sv.addView(col)
        val layers = project.layers
        val rowH = dp(47)
        for (li in layers.indices.reversed()) {
            val l = layers[li]
            val active = li == project.active
            val rowV = LinearLayout(this)
            rowV.gravity = Gravity.CENTER_VERTICAL
            rowV.setPadding(dp(12), 0, 0, 0)
            rowV.setBackgroundColor(if (active) Color.WHITE else Color.parseColor("#2A2A2A"))
            val name = label(l.name, 14f, if (active) Color.BLACK else Color.WHITE)
            name.gravity = Gravity.CENTER_VERTICAL
            rowV.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            val handle = label("≡", 26f, if (active) Color.BLACK else Color.WHITE)
            handle.gravity = Gravity.CENTER
            rowV.addView(handle, LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.MATCH_PARENT))
            rowV.setOnClickListener { cv.setActiveLayer(li) }

            var startRaw = 0f
            handle.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startRaw = ev.rawY
                        v.parent.requestDisallowInterceptTouchEvent(true)
                        sv.requestDisallowInterceptTouchEvent(true)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        rowV.translationY = ev.rawY - startRaw
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        rowV.translationY = 0f
                        if (ev.actionMasked == MotionEvent.ACTION_UP) {
                            val shift = Math.round((ev.rawY - startRaw) / rowH)
                            if (shift != 0) cv.moveLayer(li, (li - shift).coerceIn(0, layers.size - 1))
                        }
                        true
                    }
                    else -> false
                }
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44))
            lp.setMargins(0, dp(3), 0, 0)
            col.addView(rowV, lp)
        }
        layerPanel.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(140)))
    }

    // ---------- timeline animasi ----------
    private fun buildTimeline() {
        timeline = LinearLayout(this)
        timeline.orientation = LinearLayout.VERTICAL
        timeline.setBackgroundColor(panelBg)
        timeline.setPadding(dp(8), dp(6), dp(8), dp(6))

        val controls = hbox()
        playBtn = chip("▶", false) { _ -> if (playing) stopPlay() else startPlay() }
        addChip(controls, playBtn)
        addChip(controls, chip("◆ Keyframe", false) { _ ->
            cv.toggleKeyframe()
            refreshFrames(false)
        })
        addChip(controls, chip("⚙", false) { _ -> showSettings() })
        addChip(controls, chip("Export video", true) { _ -> showExportVideo() })
        timeline.addView(controls)

        frameLabel = label("", 12f, Color.parseColor("#BBBBBB"))
        frameLabel.setPadding(dp(4), dp(2), 0, dp(4))
        timeline.addView(frameLabel)

        frameScroll = HorizontalScrollView(this)
        frameScroll.isHorizontalScrollBarEnabled = false
        frameBox = LinearLayout(this)
        frameScroll.addView(frameBox)
        timeline.addView(frameScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun buildFrames() {
        frameBox.removeAllViews()
        cells.clear()
        for (f in 1..project.frames) {
            val c = label("$f", 13f)
            c.gravity = Gravity.CENTER
            c.setOnClickListener {
                cv.setFrame(f)
                refreshFrames(false)
            }
            val lp = LinearLayout.LayoutParams(dp(44), dp(44))
            lp.setMargins(dp(2), dp(2), dp(2), dp(2))
            frameBox.addView(c, lp)
            cells.add(c)
        }
    }

    private fun refreshFrames(scroll: Boolean) {
        val cur = cv.currentFrame
        for ((i, c) in cells.withIndex()) {
            val f = i + 1
            val key = project.keyframes.contains(f)
            val isCur = f == cur
            val bg = GradientDrawable()
            bg.cornerRadius = dp(6).toFloat()
            bg.setColor(if (key) ACCENT_COLOR else if (isCur) Color.WHITE else Color.parseColor("#2A2A2A"))
            bg.setStroke(dp(2), if (isCur) Color.WHITE else Color.TRANSPARENT)
            c.background = bg
            c.setTextColor(if (isCur && !key) Color.BLACK else Color.WHITE)
        }
        frameLabel.text = "Frame $cur / ${project.frames}  •  ${project.fps} fps"
        if (scroll) frameScroll.scrollTo(max(0, (cur - 1) * dp(48) - frameScroll.width / 2 + dp(24)), 0)
    }

    private fun startPlay() {
        playing = true
        cv.locked = true
        playBtn.text = "⏸"
        handler.post(ticker)
    }

    private fun stopPlay() {
        if (!playing) return
        playing = false
        cv.locked = false
        handler.removeCallbacks(ticker)
        playBtn.text = "▶"
    }

    private fun showSettings() {
        stopPlay()
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(label("Pengaturan animasi", 16f))
        box.addView(slider("FPS", 1, 60, project.fps, " fps", {}, { v -> project.fps = v; cv.dirty = true }))
        box.addView(slider("Jumlah frame", 1, 240, project.frames, "", {}, { v -> project.frames = v; cv.dirty = true }))
        val d = sheet(box)
        d.setOnDismissListener {
            cv.setFrame(cv.currentFrame)
            buildFrames()
            refreshFrames(false)
        }
    }

    // ---------- export ----------
    private fun sizeChooser(initial: Int, onSel: (Int) -> Unit): View {
        val r = hbox()
        val chips = ArrayList<TextView>()
        val values = intArrayOf(1080, 720)
        for (v in values) {
            val c = chip("${v}p", v == initial) { _ ->
                onSel(v)
                for ((i, cc) in chips.withIndex()) styleChip(cc, values[i] == v)
            }
            chips.add(c)
            addChip(r, c)
        }
        return r
    }

    private fun showExportPhoto() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(label("Export foto", 18f))
        box.addView(label("Ukuran", 12f, Color.parseColor("#BBBBBB")))
        box.addView(sizeChooser(photoSize) { photoSize = it })
        var dlg: AlertDialog? = null
        val r = hbox()
        r.setPadding(0, dp(12), 0, 0)
        addChip(r, chip("Unduh transparan", true) { _ -> dlg?.dismiss(); exportPhoto(true) })
        addChip(r, chip("Unduh PNG", true) { _ -> dlg?.dismiss(); exportPhoto(false) })
        box.addView(r)
        dlg = sheet(box)
    }

    private fun exportPhoto(transparent: Boolean) {
        try {
            val sc = photoSize / min(project.w, project.h).toFloat()
            val b = Bitmap.createBitmap(
                max(1, (project.w * sc).toInt()), max(1, (project.h * sc).toInt()), Bitmap.Config.ARGB_8888
            )
            Gfx.render(b, project, cv.currentFrame, !transparent)
            val values = ContentValues()
            values.put(MediaStore.Images.Media.DISPLAY_NAME, "edit_${System.currentTimeMillis()}.png")
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= 29) values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/EditorFoto")
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw Exception("gagal membuat file")
            contentResolver.openOutputStream(uri)?.use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Toast.makeText(this, "Tersimpan di Pictures/EditorFoto", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal export: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showExportVideo() {
        stopPlay()
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(label("Export video", 18f))
        box.addView(label("Resolusi", 12f, Color.parseColor("#BBBBBB")))
        box.addView(sizeChooser(videoSize) { videoSize = it })
        var dlg: AlertDialog? = null
        val save = chip("Simpan ke perangkat", true) { _ -> dlg?.dismiss(); exportVideo() }
        save.gravity = Gravity.CENTER
        save.setPadding(dp(14), dp(14), dp(14), dp(14))
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(14)
        box.addView(save, lp)
        dlg = sheet(box)
    }

    private fun exportVideo() {
        val p = project
        val size = videoSize
        val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        pb.max = p.frames
        val msg = label("Merender frame 0/${p.frames}", 14f)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(msg)
        box.addView(pb, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val dlg = sheet(box)
        dlg.setCancelable(false)
        cv.locked = true
        Thread {
            try {
                val tmp = File(cacheDir, "anim.mp4")
                VideoExport.encode(p, size, tmp) { f, n ->
                    runOnUiThread {
                        pb.progress = f
                        msg.text = "Merender frame $f/$n"
                    }
                }
                val values = ContentValues()
                values.put(MediaStore.Video.Media.DISPLAY_NAME, "anim_${System.currentTimeMillis()}.mp4")
                values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= 29) values.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/EditorFoto")
                val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw Exception("gagal membuat file")
                contentResolver.openOutputStream(uri)?.use { o -> tmp.inputStream().use { it.copyTo(o) } }
                tmp.delete()
                runOnUiThread {
                    dlg.dismiss()
                    cv.locked = false
                    Toast.makeText(this, "Video tersimpan di Movies/EditorFoto", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    dlg.dismiss()
                    cv.locked = false
                    Toast.makeText(this, "Gagal export video: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }
}
