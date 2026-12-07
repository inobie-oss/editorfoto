package com.example.editorfoto

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.provider.OpenableColumns
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import kotlin.math.max
import kotlin.math.min

class EditorActivity : AppCompatActivity() {

    private lateinit var project: Project
    private lateinit var cv: CanvasView
    private lateinit var undoBtn: View
    private lateinit var redoBtn: View
    private lateinit var optScroll: ScrollView
    private lateinit var opt: LinearLayout
    private lateinit var layerPanel: LinearLayout
    private lateinit var gridPanel: LinearLayout
    private lateinit var timeline: LinearLayout
    private lateinit var frameBox: LinearLayout
    private lateinit var frameScroll: HorizontalScrollView
    private lateinit var playIcon: IconView
    private lateinit var frameLabel: TextView
    private var layerBtn: TabBtn? = null
    private var gridBtn: TabBtn? = null
    private val toolButtons = HashMap<Tool, TabBtn>()
    private val cells = ArrayList<TextView>()
    private var layerOpen = false
    private var gridPanelOpen = false
    private var playing = false
    private lateinit var numRow: LinearLayout     // slider Angka di panel animasi
    private lateinit var numTv: TextView
    private lateinit var numSb: android.widget.SeekBar
    private var numRowOn = false
    private var numDragging = false
    private var numLo = 0
    private var dragFrom = -1      // keyframe yang sedang diseret (-1 = tidak ada)
    private var dragTo = -1
    private var dragRawX = 0f
    private var pressX = 0f
    private var pressRun: Runnable? = null
    private var photoSize = 1080
    private var videoSize = 1080
    private val handler = Handler(Looper.getMainLooper())
    private val timelineDp = 150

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
        Fonts.init(this)
        window.statusBarColor = C_BG
        window.navigationBarColor = C_BG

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
        root.setBackgroundColor(C_BG)

        // ---- bar atas ----
        val top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        top.background = rounded(C_PANEL, 30f, C_BORDER, 1f)
        top.setPadding(dp(6), dp(6), dp(6), dp(6))
        top.addView(circleBtn(Ic.BACK) { finish() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        val title = label(project.name, 17f)
        title.setTypeface(null, Typeface.BOLD)
        title.maxLines = 1
        title.ellipsize = TextUtils.TruncateAt.END
        title.setPadding(dp(14), 0, dp(6), 0)
        top.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        undoBtn = circleBtn(Ic.UNDO) { cv.undo() }
        redoBtn = circleBtn(Ic.REDO) { cv.redo() }
        val ulp = LinearLayout.LayoutParams(dp(42), dp(42))
        ulp.setMargins(dp(3), 0, dp(3), 0)
        top.addView(undoBtn, ulp)
        top.addView(redoBtn, LinearLayout.LayoutParams(dp(42), dp(42)).also { it.setMargins(dp(3), 0, dp(6), 0) })
        val exp = LinearLayout(this)
        exp.gravity = Gravity.CENTER
        exp.background = rounded(ACCENT_COLOR, 30f)
        exp.setPadding(dp(14), 0, dp(16), 0)
        exp.addView(IconView(this, Ic.EXPORT, Color.WHITE), LinearLayout.LayoutParams(dp(22), dp(22)))
        val et = label("Export", 15f)
        et.setTypeface(null, Typeface.BOLD)
        et.setPadding(dp(6), 0, 0, 0)
        exp.addView(et)
        exp.setOnClickListener { showExportPhoto() }
        top.addView(exp, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)))
        val tlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        tlp.setMargins(dp(8), dp(8), dp(8), dp(6))
        root.addView(top, tlp)

        // ---- area tengah: kanvas + panel yang menumpuk di atasnya ----
        val host = FrameLayout(this)
        cv = CanvasView(this)
        cv.onHistoryChanged = { refreshHistory(); if (cv.tool == Tool.ANIM) refreshFrames(false) }
        cv.onSelectionChanged = { refreshPanels(); if (cv.tool == Tool.ANIM) refreshFrames(false) }
        cv.onLayersChanged = { if (layerOpen && !cv.hasFloat()) buildLayerPanel() }
        cv.onRequestText = { x, y -> showTextDialog("") { t -> cv.addText(t, x, y) } }
        cv.onMessage = { m -> Toast.makeText(this, m, Toast.LENGTH_SHORT).show() }
        host.addView(cv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val overlay = LinearLayout(this)
        overlay.orientation = LinearLayout.VERTICAL

        opt = LinearLayout(this)
        opt.orientation = LinearLayout.VERTICAL
        opt.setPadding(dp(12), dp(10), dp(12), dp(8))
        optScroll = ScrollView(this)
        optScroll.background = rounded(C_PANEL_A, 20f, C_BORDER, 1f)
        optScroll.addView(opt)
        overlay.addView(optScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        layerPanel = LinearLayout(this)
        layerPanel.orientation = LinearLayout.VERTICAL
        layerPanel.background = rounded(C_PANEL_A, 20f, C_BORDER, 1f)
        layerPanel.setPadding(dp(12), dp(8), dp(12), dp(10))
        layerPanel.visibility = View.GONE
        overlay.addView(layerPanel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        gridPanel = LinearLayout(this)
        gridPanel.orientation = LinearLayout.VERTICAL
        gridPanel.background = rounded(C_PANEL_A, 20f, C_BORDER, 1f)
        gridPanel.setPadding(dp(12), dp(8), dp(12), dp(10))
        gridPanel.visibility = View.GONE
        overlay.addView(gridPanel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        buildTimeline()
        timeline.visibility = View.GONE
        overlay.addView(timeline, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(timelineDp)))

        val olp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        olp.setMargins(dp(8), 0, dp(8), dp(6))
        host.addView(overlay, olp)
        root.addView(host, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // ---- toolbar bawah (bisa digeser ke samping) ----
        val toolScroll = HorizontalScrollView(this)
        toolScroll.isHorizontalScrollBarEnabled = false
        toolScroll.background = rounded(C_PANEL, 26f, C_BORDER, 1f)
        val toolRow = LinearLayout(this)
        toolRow.setPadding(dp(6), dp(5), dp(6), dp(5))
        fun addTab(tb: TabBtn) {
            val lp = LinearLayout.LayoutParams(dp(66), ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(dp(2), 0, dp(2), 0)
            toolRow.addView(tb.box, lp)
        }
        fun toolBtn(t: Tool, ic: Ic, text: String) {
            val tb = tabBtn(ic, text)
            tb.box.setOnClickListener { selectTool(t) }
            toolButtons[t] = tb
            addTab(tb)
        }
        toolBtn(Tool.BRUSH, Ic.BRUSH, "Brush")
        toolBtn(Tool.ERASER, Ic.ERASER, "Hapus")
        toolBtn(Tool.VECTOR, Ic.VECTOR, "Garis")
        toolBtn(Tool.SHAPE, Ic.SHAPE, "Shape")
        toolBtn(Tool.TEXT, Ic.TEXT, "Teks")
        toolBtn(Tool.FILL, Ic.BUCKET, "Cat")
        toolBtn(Tool.SELECT, Ic.SELECT, "Pilih")
        val lb = tabBtn(Ic.LAYERS, "Layer")
        lb.box.setOnClickListener { toggleLayer() }
        layerBtn = lb
        addTab(lb)
        val gb = tabBtn(Ic.GRID, "Kisi-kisi")
        gb.box.setOnClickListener { toggleGrid() }
        gridBtn = gb
        addTab(gb)
        toolBtn(Tool.ANIM, Ic.ANIM, "Animasi")
        toolScroll.addView(toolRow)
        val blp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        blp.setMargins(dp(8), dp(2), dp(8), dp(8))
        root.addView(toolScroll, blp)

        setContentView(root)

        cv.load(project)
        applyTool(Tool.BRUSH)
        refreshHistory()
        if (intent.getBooleanExtra("play", false)) {
            applyTool(Tool.ANIM)
            startPlay()
        }
    }

    override fun onPause() {
        super.onPause()
        if (!::project.isInitialized) return
        stopPlay()
        saveProject()
    }

    private fun saveProject() {
        cv.prepareSave()
        if (!cv.dirty) return
        try {
            Store.save(this, project, Gfx.thumb(project))
            cv.dirty = false
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal menyimpan proyek", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- tools ----------
    private fun selectTool(t: Tool) {
        if (t == Tool.SHAPE) {
            val types = arrayOf(OType.RECT, OType.CIRCLE, OType.LINE)
            menuSheet("Pilih shape", listOf("Persegi", "Lingkaran", "Garis")) { i ->
                cv.shapeType = types[i]
                applyTool(Tool.SHAPE)
            }
        } else {
            applyTool(t)
        }
    }

    private fun applyTool(t: Tool) {
        stopPlay()
        cv.tool = t
        layerOpen = false
        gridPanelOpen = false
        for ((tool, btn) in toolButtons) btn.style(tool == t)
        layerBtn?.style(false)
        gridBtn?.style(cv.gridOn)
        val anim = t == Tool.ANIM
        timeline.visibility = if (anim) View.VISIBLE else View.GONE
        // hanya timeline yang menggeser kanvas; panel lain menumpuk di atasnya
        val lp = cv.layoutParams as FrameLayout.LayoutParams
        lp.bottomMargin = if (anim) dp(timelineDp + 8) + (if (numRowOn) dp(44) else 0) else 0
        cv.layoutParams = lp
        if (anim) {
            buildFrames()
            refreshFrames(false)
        }
        refreshPanels()
        refreshHistory()
    }

    private fun toggleLayer() {
        if (cv.tool == Tool.ANIM) applyTool(Tool.SELECT)
        layerOpen = !layerOpen
        if (layerOpen) gridPanelOpen = false
        layerBtn?.style(layerOpen)
        refreshPanels()
    }

    // tombol Kisi-kisi: pertama kali = garis muncul di kanvas + panel slider; berikutnya buka/tutup panel
    private fun toggleGrid() {
        if (cv.tool == Tool.ANIM) applyTool(Tool.SELECT)
        if (!cv.gridOn) {
            cv.gridOn = true
            gridPanelOpen = true
        } else {
            gridPanelOpen = !gridPanelOpen
        }
        if (gridPanelOpen) {
            layerOpen = false
            layerBtn?.style(false)
        }
        gridBtn?.style(cv.gridOn)
        refreshPanels()
    }

    private fun refreshHistory() {
        undoBtn.alpha = if (cv.canUndo()) 1f else 0.35f
        redoBtn.alpha = if (cv.canRedo()) 1f else 0.35f
    }

    private fun refreshPanels() {
        val anim = cv.tool == Tool.ANIM
        val fl = cv.hasFloat()
        val showLayers = layerOpen && !fl
        val showGrid = gridPanelOpen && cv.gridOn && !showLayers && !fl
        layerPanel.visibility = if (showLayers) View.VISIBLE else View.GONE
        gridPanel.visibility = if (showGrid) View.VISIBLE else View.GONE
        optScroll.visibility = if (showLayers || showGrid || (anim && !fl)) View.GONE else View.VISIBLE
        if (showLayers) buildLayerPanel() else if (showGrid) buildGridPanel() else if (!anim || fl) buildOptions()
        syncNumRow()
        refreshHistory()
    }

    // ---------- panel opsi tool ----------
    private fun pickInto(layerOnly: Boolean, onColor: (Int) -> Unit) {
        cv.startPick(layerOnly) { c ->
            onColor(c)
            buildOptions()
        }
    }

    private fun buildOptions() {
        opt.removeAllViews()
        val lp = optScroll.layoutParams
        val sel = cv.selected
        val objTool = cv.tool == Tool.SHAPE || cv.tool == Tool.TEXT || (cv.tool == Tool.SELECT && !cv.lassoMode)
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
        if (cv.hasFloat()) {
            buildFloatPanel()
        } else if (objTool && sel != null) {
            lp.height = if (sel.isNumber()) dp(250) else dp(215)
            buildObjectPanel(sel)
        } else {
            when (cv.tool) {
                Tool.BRUSH -> {
                    opt.addView(palette(false, cv.color, { pickInto(false) { c -> cv.color = c } }) { cv.color = it })
                    opt.addView(slider("Brush", 1, 100, cv.brushSize.toInt(), " px", {}, { cv.brushSize = it.toFloat() }))
                }
                Tool.ERASER -> buildEraserPanel()
                Tool.VECTOR -> buildVectorPanel()
                Tool.FILL -> {
                    opt.addView(hint("Ketuk area di kanvas untuk mengisi warna (dibatasi area seleksi jika ada)"))
                    opt.addView(palette(false, cv.color, { pickInto(false) { c -> cv.color = c } }) { cv.color = it })
                }
                Tool.SHAPE -> {
                    opt.addView(hint("Seret di kanvas untuk membuat shape, atau ketuk untuk ukuran standar"))
                    opt.addView(palette(false, cv.color, { pickInto(false) { c -> cv.color = c } }) { cv.color = it })
                    val rm = hbox()
                    addChip(rm, chip("Gabungkan shape", false) { _ -> cv.mergeShapes() })
                    opt.addView(rm)
                }
                Tool.TEXT -> {
                    opt.addView(hint("Ketuk kanvas untuk menambah teks"))
                    opt.addView(palette(false, cv.color, { pickInto(false) { c -> cv.color = c } }) { cv.color = it })
                    val rf = hbox()
                    addChip(rf, chip("Font: " + (if (cv.textFont.isEmpty()) "Bawaan" else Fonts.label(cv.textFont)), false) { _ -> showFontMenu() })
                    opt.addView(rf)
                }
                Tool.SELECT -> buildSelectPanel()
                else -> {}
            }
        }
        optScroll.layoutParams = lp
    }

    private fun modeChips(a: String, b: String, aActive: Boolean, onA: () -> Unit, onB: () -> Unit): View {
        val r = hbox()
        addChip(r, chip(a, aActive) { onA() })
        addChip(r, chip(b, !aActive) { onB() })
        return r
    }

    private fun buildSelectPanel() {
        opt.addView(modeChips("Lasso", "Objek", cv.lassoMode, {
            cv.lassoMode = true
            buildOptions()
        }, {
            cv.lassoMode = false
            buildOptions()
        }))
        if (!cv.lassoMode) {
            opt.addView(hint("Ketuk shape atau teks untuk memilih dan mengeditnya"))
            return
        }
        val has = cv.hasSelection()
        opt.addView(hint(
            if (!has) "Coret kanvas untuk membuat seleksi (garis putus-putus)"
            else if (cv.selInv) "Seleksi dibalik: yang aktif area di LUAR garis"
            else "Yang aktif area di DALAM garis putus-putus"
        ))
        val row = hbox()
        row.gravity = Gravity.CENTER
        addChip(row, actionBtn(Ic.MOVE, "Pindahkan", false, has) { cv.beginSelMove() })
        addChip(row, actionBtn(Ic.INVERT, "Balikkan", cv.selInv, has) { cv.invertSelection() })
        addChip(row, actionBtn(Ic.TRASH, "Hapus", false, has) { cv.deleteSelection() })
        addChip(row, actionBtn(Ic.CLOSE, "Lepas", false, has) { cv.clearSelection() })
        opt.addView(row)
    }

    private fun buildFloatPanel() {
        opt.addView(hint("Seret handle untuk memindah atau membesarkan, lalu tekan Selesai"))
        val r = hbox()
        r.gravity = Gravity.END
        addChip(r, chip("Selesai", true) { cv.commitFloat() })
        opt.addView(r)
    }

    private fun buildEraserPanel() {
        opt.addView(modeChips("Bebas", "Warna", !cv.eraseColorMode, {
            cv.eraseColorMode = false
            buildOptions()
        }, {
            cv.eraseColorMode = true
            buildOptions()
        }))
        if (!cv.eraseColorMode) {
            opt.addView(slider("Penghapus", 1, 200, cv.eraserSize.toInt(), " px", {}, { cv.eraserSize = it.toFloat() }))
            return
        }
        opt.addView(hint("Pick warna di kanvas, lalu Hapus. Shape di layer otomatis digabung (atau tekan Gabung di tool Shape)"))
        val r = hbox()
        val sw = TextView(this)
        val ec = cv.eraseColor
        sw.background = rounded(if (ec == null) C_PANEL2 else ec, 20f, Color.WHITE, 2f)
        sw.gravity = Gravity.CENTER
        sw.setTextColor(Color.WHITE)
        if (ec == null) sw.text = "?"
        addChip(r, sw)
        sw.layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).also { it.setMargins(dp(3), 0, dp(8), 0) }
        addChip(r, chip("Pick warna", false) { pickInto(true) { c -> cv.eraseColor = c } })
        addChip(r, chip("Hapus", true) { cv.eraseByColor() })
        opt.addView(r)
        opt.addView(slider("Toleransi", 0, 120, cv.eraseTol, "", {}, { cv.eraseTol = it }))
    }

    private fun buildVectorPanel() {
        opt.addView(palette(false, cv.color, { pickInto(false) { c -> cv.color = c; cv.invalidate() } }) { cv.color = it; cv.invalidate() })
        opt.addView(slider("Tebal", 1, 100, cv.brushSize.toInt(), " px", {}, { cv.brushSize = it.toFloat(); cv.invalidate() }))
        opt.addView(hint(
            if (cv.vecCount == 0) "Ketuk kanvas untuk titik pertama, ketuk lagi untuk menyambung garis"
            else "${cv.vecCount} titik. Seret titik untuk menggeser, centang untuk selesai"
        ))
        val r = hbox()
        r.gravity = Gravity.CENTER
        val has = cv.vecCount > 0
        addChip(r, actionBtn(Ic.CLOSEPATH, "Tutup", cv.vecClosed, cv.vecCount >= 3) {
            cv.vecClosed = !cv.vecClosed
            cv.invalidate()
            buildOptions()
        })
        addChip(r, actionBtn(Ic.TRASH, "Hapus titik", false, has) { cv.vecDeleteSel() })
        addChip(r, actionBtn(Ic.CLOSE, "Batal", false, has) { cv.vecClear() })
        addChip(r, actionBtn(Ic.CHECK, "Selesai", has, has) { cv.commitVector() })
        opt.addView(r)
    }

    private fun shadowChip(o: Obj): TextView = chip("Bayangan", o.shadow) { t ->
        cv.editSelected(true) { it.shadow = !it.shadow }
        styleChip(t, cv.selected?.shadow == true)
    }

    private fun buildObjectPanel(o: Obj) {
        if (o.type == OType.TEXT) {
            if (o.isNumber()) {
                // slider Angka: geser untuk menaikkan / menurunkan nilai angka di kanvas
                val v = o.text.trim().toInt()
                val r = numRange(v)
                opt.addView(slider("Angka", r.first, r.second, v, "", { cv.pushUndo() }, { n -> cv.setSelectedNumber(n) }))
            }
            opt.addView(labeled("Warna", palette(false, o.fill, { pickInto(false) { c -> cv.editSelected(true) { it.fill = c } } }) { c -> cv.editSelected(true) { it.fill = c } }))
            opt.addView(labeled("Outline", palette(true, o.stroke, { pickInto(false) { c -> cv.editSelected(true) { it.stroke = c } } }) { c -> cv.editSelected(true) { it.stroke = c } }))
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
                showTextDialog(o.text) { t ->
                    cv.editSelected(true) { it.text = t }
                    // teks angka yang sudah beranimasi: nilai baru disimpan ke keyframe frame ini
                    val ns = cv.selected
                    if (ns != null && ns.isNumber()) cv.setSelectedNumber(ns.text.trim().toInt())
                    buildOptions()
                }
            })
            opt.addView(r1)
            val rf = hbox()
            addChip(rf, chip("Font: " + (if (o.font.isEmpty()) "Bawaan" else Fonts.label(o.font)), false) { _ -> showFontMenu() })
            opt.addView(rf)
        } else {
            if (o.type != OType.LINE) {
                opt.addView(labeled("Isi", palette(true, o.fill, { pickInto(false) { c -> cv.editSelected(true) { it.fill = c } } }) { c -> cv.editSelected(true) { it.fill = c } }))
            }
            opt.addView(labeled("Garis", palette(o.type != OType.LINE, o.stroke, { pickInto(false) { c -> cv.editSelected(true) { it.stroke = c } } }) { c -> cv.editSelected(true) { it.stroke = c } }))
            opt.addView(slider("Tebal garis", 1, 60, o.strokeW.toInt().coerceIn(1, 60), " px",
                { cv.pushUndo() }, { v -> cv.editSelected(false) { it.strokeW = v.toFloat() } }))
            if (o.type == OType.RECT) {
                opt.addView(slider("Radius", 0, 100, (o.corner * 100f).toInt().coerceIn(0, 100), "%",
                    { cv.pushUndo() }, { v -> cv.editSelected(false) { it.corner = v / 100f } }))
            }
            val r1 = hbox()
            addChip(r1, shadowChip(o))
            opt.addView(r1)
        }
        val r2 = hbox()
        addChip(r2, chip("Hapus", false) { _ -> cv.deleteSelected() })
        addChip(r2, chip("Gabung", false) { _ -> cv.mergeShapes() })
        addChip(r2, chip("Selesai", true) { _ -> cv.deselect() })
        opt.addView(r2)
    }

    // ---------- font (import .ttf dari file manager) ----------
    private val REQ_FONT = 301

    private fun showFontMenu() {
        val fonts = Fonts.list()
        val items = ArrayList<String>()
        items.add("Bawaan")
        for (f in fonts) items.add(Fonts.label(f))
        items.add("+ Import font (.ttf / .zip)")
        menuSheet("Pilih font", items) { i ->
            when {
                i == 0 -> applyFont("")
                i == items.size - 1 -> {
                    val it = Intent(Intent.ACTION_OPEN_DOCUMENT)
                    it.addCategory(Intent.CATEGORY_OPENABLE)
                    it.type = "*/*"
                    @Suppress("DEPRECATION")
                    startActivityForResult(it, REQ_FONT)
                }
                else -> applyFont(fonts[i - 1])
            }
        }
    }

    private fun applyFont(name: String) {
        val sel = cv.selected
        if (sel != null && sel.type == OType.TEXT) cv.editSelected(true) { it.font = name }
        else cv.textFont = name
        buildOptions()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_FONT || resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        var name = "font.ttf"
        try {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0 && c.moveToFirst()) name = c.getString(i) ?: name
            }
        } catch (e: Exception) {
        }
        val ln = name.lowercase()
        if (!(ln.endsWith(".ttf") || ln.endsWith(".otf") || ln.endsWith(".zip"))) {
            Toast.makeText(this, "Pilih file .ttf, .otf, atau .zip dari dafont", Toast.LENGTH_LONG).show()
            return
        }
        Thread {
            val res = try { Fonts.import(this, uri, name) } catch (e: Exception) { emptyList() }
            runOnUiThread {
                if (res.isEmpty()) {
                    Toast.makeText(this, "Font tidak bisa dibaca", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "Font diimport: " + Fonts.label(res[0]), Toast.LENGTH_SHORT).show()
                    applyFont(res[0])
                    cv.invalidate()
                }
            }
        }.start()
    }

    private fun showTextDialog(initial: String, onOk: (String) -> Unit) {
        inputSheet("Teks", initial, "Ketik teks", true) { t ->
            if (t.isNotBlank()) onOk(t)
        }
    }

    // ---------- panel kisi-kisi ----------
    private fun buildGridPanel() {
        gridPanel.removeAllViews()
        val head = hbox()
        head.addView(label("Kisi-kisi", 16f).also { it.setTypeface(null, Typeface.BOLD) })
        val chips = hbox()
        chips.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        addChip(chips, actionBtn(Ic.CLOSE, "Matikan") {
            cv.gridOn = false
            gridPanelOpen = false
            gridBtn?.style(false)
            refreshPanels()
        })
        addChip(chips, actionBtn(Ic.CHECK, "Selesai") {
            gridPanelOpen = false
            refreshPanels()
        })
        head.addView(chips, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        gridPanel.addView(head)
        gridPanel.addView(slider("Vertikal", 0, 30, cv.gridV, "", {}, { v -> cv.gridV = v }))
        gridPanel.addView(slider("Horizontal", 0, 30, cv.gridH, "", {}, { v -> cv.gridH = v }))
        gridPanel.addView(hint("Makin banyak garis, jaraknya makin rapat. Kisi-kisi hanya garis bantu, tidak ikut ter-export"))
    }

    // ---------- panel layer ----------
    private fun buildLayerPanel() {
        layerPanel.removeAllViews()
        val head = hbox()
        head.addView(label("Layer", 16f).also { it.setTypeface(null, Typeface.BOLD) })
        val chips = hbox()
        chips.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        addChip(chips, actionBtn(Ic.PLUS, "Tambah") {
            menuSheet("Tambah", listOf("Layer", "Folder")) { i -> if (i == 0) cv.addLayer() else cv.addFolder() }
        })
        addChip(chips, actionBtn(Ic.COPY, "Duplikat") { cv.duplicateActive() })
        addChip(chips, actionBtn(Ic.MERGE, "Gabung") { cv.mergeActive() })
        addChip(chips, actionBtn(Ic.MOVE, "Pindahkan") { cv.beginLayerMove() })
        addChip(chips, actionBtn(Ic.TRASH, "Hapus") { cv.deleteActiveLayer() })
        // dibungkus HorizontalScrollView agar lima tombol tetap muat di layar sempit
        val chipScroll = HorizontalScrollView(this)
        chipScroll.isHorizontalScrollBarEnabled = false
        chipScroll.isFillViewport = true
        chipScroll.addView(chips, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        head.addView(chipScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        layerPanel.addView(head)
        layerPanel.addView(labeled("Kanvas", palette(false, project.bg) { c -> cv.setBg(c) }))
        layerPanel.addView(hint("Geser ≡ naik/turun untuk mengurutkan, ke kanan masuk folder, ke kiri keluar folder. Ketuk mata untuk sembunyikan/tampilkan layer"))

        val sv = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        sv.addView(col)
        val rows = project.visibleRows()
        val rowH = dp(47)
        for (l in rows) {
            val active = project.layers.indexOf(l) == project.active
            val shown = project.isShown(l)
            val rowV = LinearLayout(this)
            rowV.gravity = Gravity.CENTER_VERTICAL
            rowV.setPadding(dp(10 + project.depth(l) * 18), 0, 0, 0)
            rowV.background = rounded(if (active) C_ACCENT_BG else C_PANEL2, 12f, if (active) ACCENT_COLOR else C_BORDER, 1f)
            val txtCol = if (active) Color.WHITE else Color.parseColor("#D8DEE9")
            if (l.folder) {
                val fic = IconView(this, Ic.FOLDER, ACCENT_COLOR)
                fic.alpha = if (shown) 1f else 0.45f
                rowV.addView(fic, LinearLayout.LayoutParams(dp(20), dp(20)).also { it.rightMargin = dp(8) })
            }
            val name = label(l.name, 14f, txtCol)
            name.gravity = Gravity.CENTER_VERTICAL
            name.maxLines = 1
            name.ellipsize = TextUtils.TruncateAt.END
            name.alpha = if (shown) 1f else 0.45f
            rowV.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            if (l.folder) {
                val tri = IconView(this, if (l.open) Ic.TRI_DOWN else Ic.TRI_RIGHT, Color.WHITE)
                tri.setPadding(dp(6), dp(6), dp(6), dp(6))
                tri.setOnClickListener { cv.toggleOpen(l) }
                rowV.addView(tri, LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT))
            }
            val handle = label("≡", 26f, txtCol)
            handle.gravity = Gravity.CENTER
            rowV.addView(handle, LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.MATCH_PARENT))
            // mata di ujung kanan: ketuk untuk sembunyikan / tampilkan layer beserta isinya
            val eye = IconView(this, if (l.visible) Ic.EYE else Ic.EYE_OFF, if (l.visible) txtCol else Color.parseColor("#7C8594"))
            eye.setPadding(dp(11), dp(11), dp(11), dp(11))
            eye.alpha = if (shown) 1f else 0.55f
            eye.setOnClickListener { cv.toggleVisible(l) }
            rowV.addView(eye, LinearLayout.LayoutParams(dp(46), ViewGroup.LayoutParams.MATCH_PARENT))
            rowV.setOnClickListener { cv.setActiveLayer(project.layers.indexOf(l)) }

            var startX = 0f
            var startY = 0f
            handle.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = ev.rawX
                        startY = ev.rawY
                        v.parent.requestDisallowInterceptTouchEvent(true)
                        sv.requestDisallowInterceptTouchEvent(true)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        rowV.translationY = ev.rawY - startY
                        rowV.translationX = (ev.rawX - startX).coerceIn(-dp(60).toFloat(), dp(60).toFloat())
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        rowV.translationY = 0f
                        rowV.translationX = 0f
                        if (ev.actionMasked == MotionEvent.ACTION_UP) {
                            val shift = Math.round((ev.rawY - startY) / rowH)
                            val dx = ev.rawX - startX
                            val dir = if (dx > dp(40)) 1 else if (dx < -dp(40)) -1 else 0
                            cv.moveRow(l, shift, dir)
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
        layerPanel.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150)))
    }

    // ---------- timeline animasi ----------
    private fun buildTimeline() {
        timeline = LinearLayout(this)
        timeline.orientation = LinearLayout.VERTICAL
        timeline.background = rounded(C_PANEL_A, 20f, C_BORDER, 1f)
        timeline.setPadding(dp(10), dp(8), dp(10), dp(8))

        val controls = LinearLayout(this)
        controls.gravity = Gravity.CENTER_VERTICAL
        playIcon = IconView(this, Ic.PLAY, ACCENT_COLOR)
        playIcon.setPadding(dp(12), dp(12), dp(12), dp(12))
        playIcon.background = rounded(C_PANEL2, 40f, C_BORDER, 1f)
        playIcon.setOnClickListener { if (playing) stopPlay() else startPlay() }
        controls.addView(playIcon, LinearLayout.LayoutParams(dp(46), dp(46)))
        frameLabel = label("", 13f, Color.parseColor("#C8CFDB"))
        frameLabel.setPadding(dp(12), 0, 0, 0)
        controls.addView(frameLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addChip(controls, actionBtn(Ic.GEAR, "Pengaturan") { showSettings() })
        val ev = LinearLayout(this)
        ev.gravity = Gravity.CENTER
        ev.background = rounded(ACCENT_COLOR, 14f)
        ev.setPadding(dp(12), dp(8), dp(12), dp(8))
        ev.orientation = LinearLayout.VERTICAL
        ev.addView(IconView(this, Ic.EXPORT, Color.WHITE), LinearLayout.LayoutParams(dp(20), dp(20)))
        ev.addView(label("Export Video", 10.5f))
        ev.setOnClickListener { showExportVideo() }
        addChip(controls, ev)
        timeline.addView(controls)

        // slider Angka: muncul di panel animasi kalau yang dipilih teks berisi angka
        numRow = LinearLayout(this)
        numRow.gravity = Gravity.CENTER_VERTICAL
        numRow.visibility = View.GONE
        numTv = label("Angka", 12.5f)
        numSb = android.widget.SeekBar(this)
        numSb.progressTintList = android.content.res.ColorStateList.valueOf(ACCENT_COLOR)
        numSb.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#3A4254"))
        numSb.thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        numSb.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                if (!fromUser) return
                val v = p + numLo
                numTv.text = "Angka • $v"
                cv.setSelectedNumber(v)
                refreshFrames(false)
            }
            override fun onStartTrackingTouch(s: android.widget.SeekBar?) {
                numDragging = true
                cv.pushUndo()
            }
            override fun onStopTrackingTouch(s: android.widget.SeekBar?) { numDragging = false }
        })
        numRow.addView(numTv, LinearLayout.LayoutParams(dp(110), ViewGroup.LayoutParams.WRAP_CONTENT))
        numRow.addView(numSb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val nlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        nlp.topMargin = dp(6)
        timeline.addView(numRow, nlp)

        val second = LinearLayout(this)
        second.gravity = Gravity.CENTER_VERTICAL
        frameScroll = HorizontalScrollView(this)
        frameScroll.isHorizontalScrollBarEnabled = false
        frameBox = LinearLayout(this)
        frameScroll.addView(frameBox)
        second.addView(frameScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val kf = LinearLayout(this)
        kf.orientation = LinearLayout.VERTICAL
        kf.gravity = Gravity.CENTER
        kf.background = rounded(C_PANEL2, 14f, C_BORDER, 1f)
        kf.setPadding(dp(10), dp(6), dp(10), dp(5))
        kf.addView(IconView(this, Ic.DIAMOND, ACCENT_COLOR), LinearLayout.LayoutParams(dp(22), dp(22)))
        kf.addView(label("keyframe", 10.5f))
        kf.setOnClickListener {
            cv.toggleKeyframe()
            refreshFrames(false)
        }
        val klp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        klp.leftMargin = dp(8)
        second.addView(kf, klp)
        val slp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        slp.topMargin = dp(8)
        timeline.addView(second, slp)
    }

    private fun buildFrames() {
        frameBox.removeAllViews()
        cells.clear()
        for (f in 1..project.frames) {
            val c = label("$f", 16f)
            c.setTypeface(null, Typeface.BOLD)
            c.gravity = Gravity.CENTER
            c.setOnClickListener {
                cv.setFrame(f)
                refreshFrames(false)
            }
            // tekan lama frame biru lalu seret ke frame lain = pindahkan keyframe
            c.setOnTouchListener { v, ev -> cellTouch(v, f, ev) }
            val lp = LinearLayout.LayoutParams(dp(46), dp(50))
            lp.setMargins(dp(2), dp(2), dp(2), dp(2))
            frameBox.addView(c, lp)
            cells.add(c)
        }
    }

    // rentang slider Angka: 0..100 (atau kelipatan 100 kalau angkanya lebih besar), negatif = simetris
    private fun numRange(v: Int): Pair<Int, Int> {
        val hi = max(100, ((Math.abs(v) + 99) / 100) * 100)
        return Pair(if (v < 0) -hi else 0, hi)
    }

    // tampilkan / sembunyikan slider Angka di panel animasi, dan samakan nilainya dengan angka terpilih
    private fun syncNumRow() {
        val sel = cv.selected
        val want = cv.tool == Tool.ANIM && sel != null && sel.isNumber()
        if (want != numRowOn) {
            numRowOn = want
            numRow.visibility = if (want) View.VISIBLE else View.GONE
            val extra = if (want) dp(44) else 0
            val tl = timeline.layoutParams
            tl.height = dp(timelineDp) + extra
            timeline.layoutParams = tl
            val clp = cv.layoutParams as FrameLayout.LayoutParams
            clp.bottomMargin = if (cv.tool == Tool.ANIM) dp(timelineDp + 8) + extra else 0
            cv.layoutParams = clp
        }
        if (want && sel != null && !numDragging) {
            val v = sel.text.trim().toInt()
            val r = numRange(v)
            numLo = r.first
            numSb.max = r.second - r.first
            numSb.progress = v - r.first
            numTv.text = "Angka • $v"
        }
    }

    private fun cancelPress() {
        pressRun?.let { handler.removeCallbacks(it) }
        pressRun = null
    }

    private fun cellTouch(v: View, f: Int, ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelPress()
                if (!playing && cv.selectedKeys().contains(f)) {
                    pressX = ev.rawX
                    val r = Runnable {
                        pressRun = null
                        dragFrom = f
                        dragTo = f
                        dragRawX = pressX
                        v.parent.requestDisallowInterceptTouchEvent(true)
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        refreshFrames(false)
                        handler.post(edgeScroll)
                    }
                    pressRun = r
                    handler.postDelayed(r, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragFrom >= 0) {
                    dragRawX = ev.rawX
                    updateDragTarget()
                    return true
                }
                if (pressRun != null && Math.abs(ev.rawX - pressX) > dp(10)) cancelPress()
                return false
            }
            MotionEvent.ACTION_UP -> {
                cancelPress()
                if (dragFrom >= 0) {
                    v.isPressed = false
                    finishDrag(true)
                    return true
                }
                return false
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelPress()
                if (dragFrom >= 0) finishDrag(false)
                return false
            }
        }
        return false
    }

    // frame di bawah jari saat menyeret
    private fun updateDragTarget() {
        val loc = IntArray(2)
        frameBox.getLocationOnScreen(loc)
        val idx = ((dragRawX - loc[0]) / dp(50)).toInt()
        val to = (idx + 1).coerceIn(1, max(1, project.frames))
        if (to != dragTo) {
            dragTo = to
            refreshFrames(false)
        }
    }

    // jari dekat tepi daftar frame: daftar ikut bergeser supaya bisa menyeret jauh
    private val edgeScroll = object : Runnable {
        override fun run() {
            if (dragFrom < 0) return
            val loc = IntArray(2)
            frameScroll.getLocationOnScreen(loc)
            val edge = dp(44)
            val dir = if (dragRawX < loc[0] + edge) -1 else if (dragRawX > loc[0] + frameScroll.width - edge) 1 else 0
            if (dir != 0) {
                frameScroll.scrollBy(dir * dp(14), 0)
                updateDragTarget()
            }
            handler.postDelayed(this, 30)
        }
    }

    private fun finishDrag(apply: Boolean) {
        val from = dragFrom
        val to = dragTo
        dragFrom = -1
        dragTo = -1
        handler.removeCallbacks(edgeScroll)
        if (apply && to != from) cv.moveKeyframe(from, to)
        refreshFrames(false)
    }

    // frame berwarna biru = keyframe milik objek yang sedang dipilih
    private fun refreshFrames(scroll: Boolean) {
        syncNumRow()
        val cur = cv.currentFrame
        val keys = cv.selectedKeys()
        val dragging = dragFrom >= 0
        for ((i, c) in cells.withIndex()) {
            val f = i + 1
            val key = keys.contains(f)
            val isCur = f == cur
            val isTarget = dragging && f == dragTo
            c.background = rounded(
                if (key || isTarget) ACCENT_COLOR else C_PANEL2, 12f,
                if (isTarget) Color.parseColor("#FFD54F") else if (isCur) Color.WHITE else C_BORDER,
                if (isTarget) 3f else if (isCur) 2f else 1f
            )
            c.alpha = if (dragging && f == dragFrom) 0.4f else 1f
            c.setTextColor(Color.WHITE)
        }
        frameLabel.text = if (dragging) "memindah keyframe $dragFrom → $dragTo"
        else "frame ${project.frames}  |  fps ${project.fps}\nposisi $cur"
        if (scroll) frameScroll.scrollTo(max(0, (cur - 1) * dp(50) - frameScroll.width / 2 + dp(25)), 0)
    }

    private fun startPlay() {
        playing = true
        cv.locked = true
        playIcon.set(Ic.PAUSE, ACCENT_COLOR)
        handler.post(ticker)
    }

    private fun stopPlay() {
        if (!playing) return
        playing = false
        cv.locked = false
        handler.removeCallbacks(ticker)
        playIcon.set(Ic.PLAY, ACCENT_COLOR)
    }

    private fun showSettings() {
        stopPlay()
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(label("Pengaturan animasi", 18f))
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
        box.addView(label("Ukuran", 12f, C_DIM))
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
            cv.prepareSave()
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
        box.addView(label("Resolusi", 12f, C_DIM))
        box.addView(sizeChooser(videoSize) { videoSize = it })
        var dlg: AlertDialog? = null
        val save = chip("Simpan ke perangkat", true) { _ -> dlg?.dismiss(); exportVideo() }
        save.setPadding(dp(14), dp(14), dp(14), dp(14))
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(14)
        box.addView(save, lp)
        dlg = sheet(box)
    }

    private fun exportVideo() {
        cv.prepareSave()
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
