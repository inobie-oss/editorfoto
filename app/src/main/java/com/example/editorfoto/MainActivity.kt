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
        p.color = Color.WHITE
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
    private val REQ_PICK = 201

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.WHITE)

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val bar = label("Proyek Saya", 20f)
        bar.setTypeface(null, Typeface.BOLD)
        bar.setBackgroundColor(Color.BLACK)
        bar.setPadding(dp(18), dp(14), dp(18), dp(14))
        col.addView(bar, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        val sv = ScrollView(this)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(10), dp(10), dp(10), dp(100))
        sv.addView(list)
        col.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val fab = TextView(this)
        fab.text = "+"
        fab.textSize = 32f
        fab.setTextColor(Color.WHITE)
        fab.gravity = Gravity.CENTER
        val bg = GradientDrawable()
        bg.shape = GradientDrawable.OVAL
        bg.setColor(Color.BLACK)
        fab.background = bg
        fab.elevation = dp(6).toFloat()
        fab.setOnClickListener { showNewProject() }
        val lp = FrameLayout.LayoutParams(dp(62), dp(62), Gravity.BOTTOM or Gravity.END)
        lp.setMargins(0, 0, dp(22), dp(26))
        root.addView(fab, lp)

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        list.removeAllViews()
        val metas = Store.list(this)
        if (metas.isEmpty()) {
            val t = label("Belum ada proyek.\nKetuk tombol + untuk membuat proyek baru.", 15f, Color.parseColor("#555555"))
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
        c.setBackgroundColor(Color.parseColor("#F0F0F0"))
        val iv = ImageView(this)
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        iv.setPadding(dp(8), dp(8), dp(8), dp(8))
        if (m.thumb.exists()) iv.setImageBitmap(BitmapFactory.decodeFile(m.thumb.absolutePath))
        c.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(180)))
        val name = label(m.name, 14f, Color.BLACK)
        name.setTypeface(null, Typeface.BOLD)
        name.setPadding(dp(10), dp(4), dp(10), 0)
        c.addView(name)
        val sub = label("${m.w} × ${m.h}", 12f, Color.parseColor("#777777"))
        sub.setPadding(dp(10), 0, dp(10), dp(8))
        c.addView(sub)
        c.setOnClickListener { openProject(m.id) }
        c.setOnLongClickListener { showOptions(m); true }
        return c
    }

    private fun openProject(id: String) {
        val i = Intent(this, EditorActivity::class.java)
        i.putExtra("id", id)
        startActivity(i)
    }

    private fun showOptions(m: Store.Meta) {
        AlertDialog.Builder(this).setTitle(m.name)
            .setItems(arrayOf("Ganti nama", "Hapus")) { _, which ->
                if (which == 0) rename(m) else confirmDelete(m)
            }.show()
    }

    private fun rename(m: Store.Meta) {
        val input = EditText(this)
        input.inputType = InputType.TYPE_CLASS_TEXT
        input.setText(m.name)
        input.setSelection(input.text.length)
        AlertDialog.Builder(this).setTitle("Ganti nama").setView(input)
            .setPositiveButton("OK") { _, _ ->
                val n = input.text.toString().trim()
                if (n.isNotEmpty()) { Store.rename(this, m.id, n); refresh() }
            }
            .setNegativeButton("Batal", null).show()
    }

    private fun confirmDelete(m: Store.Meta) {
        AlertDialog.Builder(this).setTitle("Hapus proyek?")
            .setMessage("\"${m.name}\" akan dihapus permanen.")
            .setPositiveButton("Hapus") { _, _ -> Store.delete(this, m.id); refresh() }
            .setNegativeButton("Batal", null).show()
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
