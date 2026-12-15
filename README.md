## Nama: Fannandya Sutan Sakti Pratama
## NIM: 20240140033
## Kelas: D

### Judul: EduVARK

EduVARK adalah aplikasi pembelajaran IBD berbasis preferensi VARK (Visual, Auditory, Read/Write, Kinesthetic) untuk mahasiswa, dosen, dan admin. Repositori ini berisi aplikasi Android (Kotlin + Jetpack Compose) hasil migrasi penuh dari proyek EduVARK sebelumnya; backend berjalan sebagai layanan terpisah dan tidak termasuk dalam repositori ini.


## Struktur Paket

```text
app/src/main/java/com/mamay/eduvark_newrepo/
├── MainActivity.kt / EduVarkApplication.kt
├── core/        common, datastore, di, files, network, text
├── data/        remote (DTO, ApiExecutor, SafeApiCall), repository
├── domain/      error, model, repository (kontrak), usecase
├── ui/          components, format, theme
└── view/        account, admin/users, auth, home, lecturer/*, student/*, vark, navigation
```


## Fitur

- **Autentikasi & akun:** login, logout, refresh sesi, ganti password, profil.
- **VARK:** pengisian preferensi VARK sekali (write-once).
- **Mahasiswa:** home/dashboard, daftar topik, materi (unduh & buka via FileProvider), feedback V/A/R, studi kasus + pengumpulan jawaban.
- **Dosen:** hub, topik, materi, daftar submission, penilaian + komentar, analitik feedback.
- **Admin:** daftar/filter pengguna, tambah pengguna, detail, ubah role, reset password, nonaktifkan akun.
- **Navigasi:** satu NavHost dengan rute per peran (student/lecturer/admin).



## Teknologi

| Komponen | Versi |
|---|---|
| Kotlin / Compose BOM | 2.2.10 / 2026.02.01 |
| AGP / Gradle | 9.4.1 / 9.6.0 |
| Hilt / KSP | 2.60.1 / 2.2.10-2.0.2 |
| Navigation Compose | 2.10.2 |
| Retrofit / OkHttp | 2.11.0 / 4.12.0 |
| kotlinx.serialization / coroutines | 1.9.0 |
| DataStore Preferences | 1.3.0 |


### Laporan Progress Mingguan
##### Minggu Pertama
- 23 November 2026: inisialisasi projek dan package
- 25 November 2026: membuat seluruh file jetpack compose dan integrasi Gradle/manifest/resource; `assembleDebug` + `lintDebug` lulus

##### Minggu Kedua
- 29 November 2026: memperbaiki bug yang masih ada di frontend
- 2 Desember 2026: memperbaiki aplikasi agar lebih responsif dengan menghilangkan fetch data setiap kali berpindah tab
- 4 Desember 2026: memperbaiki alur aplikasi setelah revisi

##### Minggu Ketiga
- 5 Desember 2026: menyederhanakan tampilan analitik dosen; definisi agregasi dan kategori asal feedback tidak lagi ditampilkan, sedangkan jumlah responden dan nilai per kategori tetap tampil.
- 5 Desember 2026: mengganti copy status akun nonaktif di sisi Admin menjadi netral dan menambahkan UX adaptif kartu topik Kinesthetic (buka materi/studi kasus sesuai ketersediaan).
- 8 Desember 2026: merapikan riwayat perubahan frontend secara bertahap dan memperbarui laporan progress mingguan.

##### Minggu Keempat

- 11 Desember 2026 — Mengunggah perubahan navigasi adaptif kartu topik Kinesthetic ke branch `fix/kinesthetic-topic-navigation`. Kartu membuka studi kasus jika tersedia, membuka materi jika hanya materi yang tersedia, atau membuka detail topik dengan pemberitahuan jika keduanya belum tersedia. Label kartu menyesuaikan tujuan dalam bahasa Indonesia dan Inggris. [Commit `8a1676e`](https://github.com/mamaydev/0033_EduVARK/commit/8a1676e5352ec51e7a1bd840c65c896a6e5965b3)
- 11 Desember 2026 — Memverifikasi commit dengan 202 unit test yang lulus, termasuk 7 tes pemilihan tujuan kartu topik. Build debug berhasil dan lint melaporkan 0 error serta 59 peringatan.
- 15 Desember 2026 - Menutup semua issues list yang ada di appendix C pada dokumen SRS

#### Catatan: repo saya yang asli "Fannandya" terkena flagged oleh github, yang mengakibatkan repo tersebut unvisible untuk orang lain, jadi saya menggunakan repo ini untuk pengganti tugas akhir agar bisa dilihat progressnya
