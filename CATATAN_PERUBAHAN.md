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
