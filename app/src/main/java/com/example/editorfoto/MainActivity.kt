package com.example.editorfoto

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewOutlineProvider
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.max
import kotlin.math.min

// ikon kotak sesuai rasio (9:16, 16:9, dst)
class RatioBox(ctx: Context, private val rw: Int, private val rh: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * resources.displayMetrics.density
        p.color = ACCENT_COLOR
        val box = min(width, height) * 0.9f
        val k = box / max(rw, rh)
        val w = rw * k
        val h = rh * k
        val l = (width - w) / 2f
        val t = (height - h) / 2f
        c.drawRoundRect(l, t, l + w, t + h, 8f, 8f, p)
    }
}

class MainActivity : AppCompatActivity() {

    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private val REQ_PICK = 201
    private var query = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Fonts.init(this)
        window.statusBarColor = C_BG
        window.navigationBarColor = C_BG

        val root = FrameLayout(this)
        root.setBackgroundColor(C_BG)

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL

        // judul + ikon cari
        val header = LinearLayout(this)
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(20), dp(26), dp(20), dp(10))
        val bar = label("Proyek Saya", 30f)
        bar.setTypeface(null, Typeface.BOLD)
        header.addView(bar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sIcon = IconView(this, Ic.SEARCH, Color.WHITE)
        sIcon.setPadding(dp(6), dp(6), dp(6), dp(6))
        header.addView(sIcon, LinearLayout.LayoutParams(dp(40), dp(40)))
        col.addView(header, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        // kolom pencarian
        val sbox = LinearLayout(this)
        sbox.gravity = Gravity.CENTER_VERTICAL
        sbox.background = rounded(C_PANEL, 30f, C_BORDER, 1f)
        sbox.setPadding(dp(16), 0, dp(16), 0)
        sbox.addView(IconView(this, Ic.SEARCH, C_DIM), LinearLayout.LayoutParams(dp(22), dp(22)))
        search = EditText(this)
        search.hint = "Cari proyek ..."
        search.setHintTextColor(C_DIM)
        search.setTextColor(Color.WHITE)
        search.textSize = 15f
        search.background = null
        search.setSingleLine(true)
        search.setPadding(dp(12), dp(14), 0, dp(14))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim() ?: ""
                refresh()
            }
        })
        sbox.addView(search, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sblp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        sblp.setMargins(dp(16), 0, dp(16), dp(8))
        col.addView(sbox, sblp)
        sIcon.setOnClickListener { search.requestFocus() }

        val sv = ScrollView(this)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(10), dp(8), dp(10), dp(190))
        sv.addView(list)
        col.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // tombol + biru
        val fab = IconView(this, Ic.PLUS, Color.WHITE)
        fab.setPadding(dp(18), dp(18), dp(18), dp(18))
        fab.background = rounded(ACCENT_COLOR, 40f)
        fab.elevation = dp(6).toFloat()
        fab.setOnClickListener { showNewProject() }
        val lp = FrameLayout.LayoutParams(dp(64), dp(64), Gravity.BOTTOM or Gravity.END)
        lp.setMargins(0, 0, dp(18), dp(104))
        root.addView(fab, lp)

        // navigasi bawah
        val nav = LinearLayout(this)
        nav.gravity = Gravity.CENTER
        nav.orientation = LinearLayout.VERTICAL
        nav.background = rounded(C_PANEL, 34f, C_BORDER, 1f)
        nav.setPadding(0, dp(10), 0, dp(8))
        nav.addView(IconView(this, Ic.HOME, ACCENT_COLOR), LinearLayout.LayoutParams(dp(30), dp(30)))
        nav.addView(label("Beranda", 13f, ACCENT_COLOR))
        val ul = View(this)
        ul.setBackgroundColor(ACCENT_COLOR)
        nav.addView(ul, LinearLayout.LayoutParams(dp(56), dp(2)).also { it.topMargin = dp(4) })
        val nlp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        nlp.setMargins(dp(8), 0, dp(8), dp(10))
        root.addView(nav, nlp)

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        list.removeAllViews()
        val all = Store.list(this)
        val metas = if (query.isEmpty()) all else all.filter { it.name.contains(query, true) }
        if (metas.isEmpty()) {
            val msg = if (all.isEmpty()) "Belum ada proyek.\nKetuk tombol + untuk membuat proyek baru." else "Proyek tidak ditemukan."
            val t = label(msg, 15f, C_DIM)
            t.gravity = Gravity.CENTER
            t.setPadding(dp(20), dp(80), dp(20), 0)
            list.addView(t, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            return
        }
        var i = 0
        while (i < metas.size) {
            val r = LinearLayout(this)
            for (k in 0..1) {
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                lp.setMargins(dp(6), dp(6), dp(6), dp(6))
                if (i + k < metas.size) r.addView(card(metas[i + k]), lp) else r.addView(View(this), lp)
            }
            list.addView(r)
            i += 2
        }
    }

    private fun card(m: Store.Meta): View {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = rounded(C_PANEL, 22f, Color.parseColor("#5A7BAE"), 1.5f)
        c.setPadding(dp(8), dp(8), dp(8), dp(10))

        val thumbBox = FrameLayout(this)
        thumbBox.background = rounded(Color.parseColor("#808080"), 16f)
        thumbBox.clipToOutline = true
        thumbBox.outlineProvider = ViewOutlineProvider.BACKGROUND
        val iv = ImageView(this)
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        if (m.thumb.exists()) iv.setImageBitmap(BitmapFactory.decodeFile(m.thumb.absolutePath))
        thumbBox.addView(iv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val more = IconView(this, Ic.MORE, Color.WHITE)
        more.setPadding(dp(6), dp(6), dp(6), dp(6))
        more.background = rounded(Color.parseColor("#CC1E2531"), 12f)
        more.setOnClickListener { showOptions(m) }
        val mlp = FrameLayout.LayoutParams(dp(34), dp(34), Gravity.TOP or Gravity.END)
        mlp.setMargins(0, dp(8), dp(8), 0)
        thumbBox.addView(more, mlp)
        c.addView(thumbBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(165)))

        val foot = LinearLayout(this)
        foot.gravity = Gravity.CENTER_VERTICAL
        foot.setPadding(dp(4), dp(8), 0, 0)
        val txt = LinearLayout(this)
        txt.orientation = LinearLayout.VERTICAL
        val name = label(m.name, 16f)
        name.setTypeface(null, Typeface.BOLD)
        name.maxLines = 1
        name.ellipsize = android.text.TextUtils.TruncateAt.END
        txt.addView(name)
        txt.addView(label("${m.w} × ${m.h}", 12.5f, C_DIM))
        foot.addView(txt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val play = IconView(this, Ic.PLAY, Color.WHITE)
        play.setPadding(dp(9), dp(9), dp(9), dp(9))
        play.background = rounded(Color.TRANSPARENT, 30f, C_BORDER, 1.5f)
        play.setOnClickListener { openProject(m.id, true) }
        foot.addView(play, LinearLayout.LayoutParams(dp(38), dp(38)))
        val dv = View(this)
        dv.setBackgroundColor(C_BORDER)
        foot.addView(dv, LinearLayout.LayoutParams(dp(1), dp(26)).also { it.setMargins(dp(6), 0, dp(6), 0) })
        val edit = IconView(this, Ic.EDIT, Color.WHITE)
        edit.setPadding(dp(9), dp(9), dp(9), dp(9))
        edit.background = rounded(Color.TRANSPARENT, 30f, C_BORDER, 1.5f)
        edit.setOnClickListener { openProject(m.id, false) }
        foot.addView(edit, LinearLayout.LayoutParams(dp(38), dp(38)))
        c.addView(foot)

        c.setOnClickListener { openProject(m.id, false) }
        c.setOnLongClickListener { showOptions(m); true }
        return c
    }

    private fun openProject(id: String, play: Boolean = false) {
        val i = Intent(this, EditorActivity::class.java)
        i.putExtra("id", id)
        i.putExtra("play", play)
        startActivity(i)
    }

    private fun showOptions(m: Store.Meta) {
        menuSheet(m.name, listOf("Ganti nama", "Hapus")) { which ->
            if (which == 0) rename(m) else confirmDelete(m)
        }
    }

    private fun rename(m: Store.Meta) {
        inputSheet("Ganti nama", m.name, "Nama proyek", false) { t ->
            val n = t.trim()
            if (n.isNotEmpty()) { Store.rename(this, m.id, n); refresh() }
        }
    }

    private fun confirmDelete(m: Store.Meta) {
        confirmSheet("Hapus proyek?", "\"${m.name}\" akan dihapus permanen.", "Hapus") {
            Store.delete(this, m.id)
            refresh()
        }
    }

    // ---------- proyek baru ----------
    private fun showNewProject() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(label("Proyek baru", 18f))
        val ratios = listOf(
            Triple("9:16", 1080, 1920), Triple("16:9", 1920, 1080),
            Triple("4:5", 1080, 1350), Triple("1:1", 1080, 1080)
        )
        val row = LinearLayout(this)
        row.setPadding(0, dp(14), 0, dp(10))
        var dlg: AlertDialog? = null
        for ((name, w, h) in ratios) {
            val item = LinearLayout(this)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER
            item.addView(RatioBox(this, w, h), LinearLayout.LayoutParams(dp(60), dp(60)))
            val tv = label(name, 13f)
            tv.gravity = Gravity.CENTER
            item.addView(tv)
            item.setOnClickListener {
                dlg?.dismiss()
                val p = Store.create(this, "Proyek ${Store.list(this).size + 1}", w, h, null)
                openProject(p.id)
            }
            row.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        box.addView(row)
        val pick = chip("Tambah gambar dari galeri", true) { _ ->
            dlg?.dismiss()
            val i = Intent(Intent.ACTION_GET_CONTENT)
            i.type = "image/*"
            startActivityForResult(Intent.createChooser(i, "Pilih gambar"), REQ_PICK)
        }
        pick.setPadding(dp(14), dp(14), dp(14), dp(14))
        box.addView(pick, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        dlg = sheet(box)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK || resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        Toast.makeText(this, "Memuat gambar…", Toast.LENGTH_SHORT).show()
        Thread {
            val bmp = loadImage(uri)
            if (bmp == null) {
                runOnUiThread { Toast.makeText(this, "Gambar tidak bisa dibuka", Toast.LENGTH_LONG).show() }
            } else {
                val p = Store.create(this, "Proyek ${Store.list(this).size + 1}", bmp.width, bmp.height, bmp)
                runOnUiThread { openProject(p.id) }
            }
        }.start()
    }

    private fun loadImage(uri: Uri): Bitmap? {
        try {
            val bounds = BitmapFactory.Options()
            bounds.inJustDecodeBounds = true
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > 2600) sample *= 2
            val opts = BitmapFactory.Options()
            opts.inSampleSize = sample
            val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
            var rot = 0
            try {
                contentResolver.openInputStream(uri)?.use {
                    val ex = ExifInterface(it)
                    when (ex.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                        6 -> rot = 90
                        3 -> rot = 180
                        8 -> rot = 270
                    }
                }
            } catch (e: Exception) {
            }
            var out = bmp
            if (rot != 0) {
                val m = Matrix()
                m.postRotate(rot.toFloat())
                out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            }
            val s = min(1f, 2048f / max(out.width, out.height))
            if (s < 1f) out = Bitmap.createScaledBitmap(out, (out.width * s).toInt(), (out.height * s).toInt(), true)
            return out
        } catch (e: Exception) {
            return null
        }
    }
}
