# Catatan perubahan EditorFoto

Tampilan: tema gelap, panel membulat, ikon digambar lewat Canvas (Icons.kt), layar Proyek Saya baru (cari, kartu proyek dengan tombol play/edit/titik tiga, tombol + biru, navigasi Beranda).

1. Seleksi (tool "Pilih" > mode Lasso): coret kanvas = garis putus-putus. Tombol Pindahkan (handle seperti shape, bisa digeser dan dibesarkan), Balikkan, Hapus, Lepas.
   Brush, Hapus, Cat hanya bekerja di dalam area seleksi; setelah Balikkan hanya di luar. Cat mengisi area terseleksi.
2. Hapus warna: tool Hapus > Warna > Pick warna (seret jari) > Hapus. Shape/teks di layer otomatis digabung ke layer.
3. Radius sudut: slider "Radius" muncul saat persegi dipilih.
4. Garis vektor: tool "Garis". Ketuk untuk titik, seret titik, Tutup, Hapus titik, Batal, Selesai.
5. Keyframe per objek: pilih objek, atur posisi, tekan keyframe. Warna biru di timeline hanya untuk objek yang dipilih; export video menggabungkan semuanya.
6. Layer: Tambah (Layer/Folder), Duplikat, Pindahkan (handle, ikut isi layer), Hapus. Folder: segitiga buka/tutup, seret ≡ ke kanan untuk masuk folder, ke kiri untuk keluar. Memindahkan folder memindahkan semua isinya.

Catatan: kode belum sempat dikompilasi di lingkungan ini (tidak ada Kotlin/Android SDK). Build lewat GitHub Actions yang sudah ada; kirim pesan error jika ada.

7. Gabungkan shape: tombol "Gabungkan shape" (tool Shape) dan "Gabung" (panel shape terpilih) menjadikan semua shape/teks di layer aktif satu gambar. Setelah itu Hapus > Warna > Pick warna > Hapus hanya menghapus warna yang dipilih (mis. lingkaran biru), persegi merah tetap. Bisa di-undo. Keyframe shape yang digabung hilang.

8. Import font: tool Teks (atau teks terpilih) > tombol "Font: ..." > "+ Import font". Pilih file .ttf/.otf dari file manager, atau .zip langsung dari dafont (semua .ttf/.otf di dalamnya ikut diimport). Font disimpan di aplikasi, dipakai per teks, ikut tersimpan di proyek dan export video.

9. Palet warna (Brush, Cat, Shape, Teks, Garis vektor, dan warna isi/garis/outline objek terpilih): tombol + membuka pemilih warna lengkap (slider warna/kepekatan/kecerahan + kode hex). "Simpan ke palet" menyimpan warna ke "warna saya" (tekan lama untuk menghapus), tersedia di semua palet. Warna standar bertambah jadi 20, dan tombol pipet ada di semua palet.

10. Mata layer: ikon mata di ujung kanan tiap baris layer/folder. Ketuk = layer (beserta bitmap, shape, dan teks di dalamnya) hilang dari kanvas; ketuk lagi = muncul kembali. Pada folder, semua isinya ikut hilang/muncul (mata masing-masing layer di dalamnya tetap diingat). Layer tersembunyi tidak ikut thumbnail, export video/gambar, ember cat, dan tidak bisa dipilih/digambar (muncul pesan). Status mata tersimpan di proyek dan bisa di-undo.

11. Gabungkan layer: tombol "Gabung" di panel Layer (baris tombol bisa digeser ke samping di layar sempit).
   - Layer aktif = layer biasa: digabung ke layer tepat di bawahnya (nama layer bawah dipakai).
   - Layer aktif = folder: semua layer di dalam folder digabung jadi satu layer bernama folder tersebut.
   Syarat: layer yang digabung harus terlihat (mata terbuka). Shape/teks ikut digambar ke bitmap hasil gabungan (keyframe-nya hilang, seperti "Gabung shape"). Bisa di-undo.

Catatan: seperti sebelumnya, kode belum dikompilasi di lingkungan ini; kirim pesan error dari GitHub Actions jika ada.

12. Kisi-kisi: tombol "Kisi-kisi" di toolbar bawah (setelah Layer). Ketuk = garis bantu muncul di kanvas (awal 3 garis vertikal + 4 garis horizontal, dibagi rata) dan panel dengan 2 slider terbuka: Vertikal dan Horizontal (0-30 garis). Makin banyak garis, jarak makin rapat. "Selesai" menutup panel (garis tetap tampil saat memakai tool lain), "Matikan" menghilangkan garis. Ketuk tombol Kisi-kisi lagi untuk membuka/menutup panel. Hanya garis bantu: tidak tersimpan di proyek dan tidak ikut export foto/video.

13. Handle shape: bulatan putih atas (kiri atas) hanya mengubah tinggi (sisi bawah tetap, lebar tidak berubah). Bulatan putih bawah (kanan bawah) hanya mengubah lebar (sisi kiri tetap, tinggi tidak berubah). Bulatan biru solid tetap membesarkan/mengecilkan seragam, ikon panah tetap memindah. Berlaku juga untuk kotak handle saat memindahkan layer/seleksi. Teks tetap diskalakan seragam oleh kedua bulatan putih karena ukurannya ditentukan ukuran huruf.

14. Pindahkan keyframe: pilih objek, di timeline tekan lama frame berwarna biru (keyframe), lalu seret jari ke frame tujuan dan lepas. Keyframe pindah ke frame itu (isi posisi/ukurannya sama) dan frame tujuan jadi biru; posisi timeline ikut ke frame tujuan. Frame tujuan disorot kuning saat menyeret, frame asal memudar, dan daftar frame ikut bergeser kalau jari dekat tepi. Kalau frame tujuan sudah punya keyframe, tidak dipindah (muncul pesan). Bisa di-undo.

15. Slider Angka (teks berisi angka): buat teks yang isinya angka bulat saja (mis. 1), pilih teks itu, lalu di panel teks muncul slider "Angka" (0-100, otomatis lebih besar kalau angkanya lebih besar). Geser slider = angka di kanvas ikut naik/turun (1, 2, 3 ... 5). Untuk angka yang lebih besar atau presisi tetap bisa lewat "Edit teks".
   Animasi berhitung: pilih angka > tool Animasi > frame 1 tekan keyframe > pindah ke frame 5 > geser slider Angka (tampil di panel animasi) ke 5. Karena objek sudah punya keyframe, frame 5 otomatis jadi keyframe (biru) dengan angka 5. Saat diputar/diexport angkanya berhitung 1, 2, 3, 4, 5 (nilai antar keyframe dibulatkan). Jangan tekan tombol keyframe lagi di frame itu, karena tombolnya menghapus keyframe yang sudah ada.
   Nilai angka tiap keyframe tersimpan di proyek (proyek lama tetap bisa dibuka).
