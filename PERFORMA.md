# Performa EduVARK 1.1.0 dan rencana perbaikan

29 Desember 2026 · Android 7.0 ke atas · [Catatan versi](CHANGELOG.md) ·
[Hasil pengukuran API dan data mentah](https://github.com/mamaydev/0033_API_EduVARK/blob/d4c2f7c74687e916f6063550430f724908502c85/docs/PERFORMA.md)

**Prioritas pertama adalah layar Penilaian dosen dan waktu tunggu persiapan
Beranda.** Pada simulasi 500 topik, Penilaian membuat 500 tugas meskipun
hanya tiga pemeriksaan berjalan bersamaan. Persiapan Beranda memiliki
mekanisme antrean yang lebih hemat. Polanya bisa dipakai pada Penilaian
sambil mempertahankan urutan dan kesempatan mencoba ulang setiap kartu.

## Apa yang sudah berubah

| Bagian | Perilaku di 1.1.0 | Bukti |
|---|---|---|
| Persiapan sesi | Maksimal empat pekerjaan jaringan bersamaan. Pekerja yang selesai langsung mengambil topik berikutnya. Daftar admin tanpa filter dapat dipakai untuk ringkasan bila terbukti lengkap. | [Persiapan](app/src/main/java/com/mamay/eduvark_newrepo/domain/usecase/PrepareSessionUseCase.kt) dan [tes penggunaan ulang](app/src/test/java/com/mamay/eduvark_newrepo/view/preparation/PrefetchedTabsUseCacheTest.kt) |
| Materi | Topik dan daftar materi mahasiswa diminta paralel. Berkas dosen disalin lewat penyangga 16 KiB ke penyimpanan privat lalu dikirim bertahap. Sesudah server menyimpan materi, kegagalan memuat daftar dapat dicoba ulang tanpa mengirim ulang materi. | [Materi mahasiswa](app/src/main/java/com/mamay/eduvark_newrepo/view/student/materials/StudentMaterialsViewModel.kt), [salinan berkas](app/src/main/java/com/mamay/eduvark_newrepo/view/lecturer/materials/PickedMaterialFile.kt), [pengiriman](app/src/main/java/com/mamay/eduvark_newrepo/data/repository/MaterialUpload.kt) |
| Studi kasus | Respons kosong yang sah dibedakan dari data rusak. Ketika akses dicabut atau tenggat terkunci, pembacaan lama tidak boleh mengisi kembali cache kasus yang dibatalkan. | [Repositori kasus](app/src/main/java/com/mamay/eduvark_newrepo/data/repository/CaseRepositoryImpl.kt) dan [tes cache](app/src/test/java/com/mamay/eduvark_newrepo/core/session/SessionDataCacheTest.kt) |
| Antarmuka | Login berada di tengah area aman dan dapat digulir pada layar pendek. Ikon disiapkan sesuai kebutuhan. Gambar PNG memakai aksi **Lihat gambar**. | [Tes login](app/src/androidTest/java/com/mamay/eduvark_newrepo/view/auth/LoginScreenInstrumentedTest.kt) dan [tes kartu materi](app/src/androidTest/java/com/mamay/eduvark_newrepo/view/student/materials/StudentMaterialCardInstrumentedTest.kt) |

### Ukuran aplikasi resmi

| Metrik | 1.0.0 | 1.1.0 | Selisih |
|---|---:|---:|---:|
| APK bertanda tangan | 11.149.105 byte | 11.201.445 byte | +52.340 byte (+0,47%) |
| Tiga berkas DEX terkompresi | 9.634.310 byte | 9.676.096 byte | +41.786 byte |
| Profil ART bawaan | Ada | Ada | Tetap tersedia |

Perbandingan memakai APK 1.0.0 dari GitHub dan APK rilis 1.1.0. Keduanya
memakai paket `com.mamay.eduvark` dan sertifikat yang sama. Kode versi naik
dari 10000 ke 10100. Ukuran unduhan tidak menunjukkan besar RAM saat aplikasi
berjalan. Paket debug `com.mamay.eduvark.debug` disimpan terpisah.

## Pengukuran Android

### Persiapan sesi dosen

Simulasi JVM memakai kode aplikasi 1.1.0, repositori uji dan waktu virtual
Kotlin Coroutines. Setiap pemeriksaan kasus diberi jeda tetap 200 ms. Data
profil dan daftar topik tersedia langsung. Angka ini mengisolasi pengaruh
jumlah topik terhadap antrean. Jaringan, render Compose, dan waktu masuk
akun tidak ikut diukur.

| Topik | Pemeriksaan dimulai | Selesai dan tersimpan | Durasi virtual | Batas 20 detik tercapai |
|---:|---:|---:|---:|---|
| 0 | 0 | 0 | 0 detik | Tidak |
| 20 | 20 | 20 | 1 detik | Tidak |
| 100 | 100 | 100 | 5 detik | Tidak |
| 101 | 101 | 101 | 5,2 detik | Tidak |
| 500 | 400 | 396 | 20 detik | Ya |

Saat 500 topik diuji, empat pekerjaan masih berjalan ketika batas tercapai
dan 100 belum dimulai. Data yang sudah selesai tetap tersedia. [Koordinator
persiapan](app/src/main/java/com/mamay/eduvark_newrepo/view/preparation/SessionPreparationViewModel.kt)
mengakhiri persiapan agar pengguna dapat melanjutkan. Pertahankan durasi
tampilan minimum satu detik, pembatalan saat pemilik sesi berubah, dan
perilaku pemuatan kembali pada tab terkait.

### Penilaian, admin, dan Beranda mahasiswa

- **Penilaian dosen.** Dengan respons kasus ditahan sementara, layar membuat
  20, 100, dan 500 tugas untuk daftar dengan jumlah topik yang sama. Tiga
  aktif pada setiap uji. Semua kartu selesai sesudah respons dilepas.
  [Pembaruan status](app/src/main/java/com/mamay/eduvark_newrepo/view/lecturer/hub/LecturerHubViewModel.kt)
  memetakan seluruh daftar per hasil. Pada 500 hasil, mekanisme itu dapat
  mengunjungi 250.000 elemen. Ini perhitungan dari kode, bukan hitungan
  render layar.
- **Admin.** Untuk 20 akun, satu halaman berisi 20 baris sudah cukup.
  Sebanyak 21, 101, dan 1.000 akun menghasilkan 2, 3, dan 11 permintaan
  halaman dengan total 41, 121, dan 1.020 baris. Dua puluh akun pertama
  turut dimuat saat membuat ringkasan lengkap. Angka mengecualikan profil.
  Jangan menjadikan halaman parsial sebagai ringkasan seluruh akun.
- **Mahasiswa Kinesthetic.** Ketika dua topik pertama tidak memiliki kasus
  dan dua berikutnya memiliki kasus, persiapan mengambil kasus topik ketiga
  dan keempat. [Beranda](app/src/main/java/com/mamay/eduvark_newrepo/view/home/HomeViewModel.kt)
  hanya memilih dua topik terbit pertama. Dalam skenario ini ada dua
  permintaan yang tidak langsung terpakai.

### Reproduksi simulasi

Gunakan salinan uji sementara. Di [tes persiapan](app/src/test/java/com/mamay/eduvark_newrepo/domain/usecase/PrepareSessionUseCaseTest.kt),
isi `topicsResponse` dengan ID unik dan setel `lecturerCaseDelayMs = 200L`.
Jalankan `useCase(UserRole.LECTURER, null)` di dalam `runTest`. Catat selisih
`testScheduler.currentTime`, jumlah `lecturerCaseTopics`, hasil
`lookupLecturerCase` yang tersedia, dan `timedOut`. Untuk admin, kembalikan
irisan ID sesuai `page` dan `pageSize` dengan total tetap, lalu jumlahkan
baris dari setiap panggilan. Untuk mahasiswa, buat empat topik berurutan
dengan `caseAvailable` bernilai salah, salah, benar, benar.

Di [tes Penilaian](app/src/test/java/com/mamay/eduvark_newrepo/view/lecturer/hub/LecturerHubViewModelTest.kt),
tahan repositori kasus dengan `CompletableDeferred`, panggil
`start(LecturerHubMode.GRADING)` dan `runCurrent()`. Periksa jumlah tugas di
`caseJobs` dan panggilan aktif sebelum melepas penahan. Setelah
`runCurrent()` berikutnya, cocokkan hasil dengan seluruh ID topik.
Simulasi tambahan ini dijalankan terpisah dari 267 tes unit standar.

## Prioritas perbaikan berikutnya

Pekerjaan berikut merupakan usulan untuk iterasi berikutnya. Kriteria uji
menjaga urutan navigasi, hak akses, dan perilaku yang sudah digunakan.

| Urutan | Tindakan | Cara memeriksa hasil |
|---|---|---|
| 1 · Penilaian | Gunakan maksimal tiga pekerja dan simpan hasil per ID. Hindari pembuatan semua tugas sekaligus dan penyalinan seluruh daftar per hasil. | Ulangi 20/100/500 topik. Jumlah pekerja tetap, tiap topik hanya punya satu permintaan aktif. Satu kasus lambat atau gagal tetap membiarkan kartu lain selesai. Uji ketuk, coba ulang, pembaruan daftar dan pindah sesi. FR-055, BR-23, AC-008/009. |
| 2 · Daftar panjang | Gunakan komponen daftar malas di [Penilaian](app/src/main/java/com/mamay/eduvark_newrepo/view/lecturer/hub/LecturerHubScreen.kt), [pengumpulan](app/src/main/java/com/mamay/eduvark_newrepo/view/lecturer/assessments/LecturerSubmissionsScreen.kt), dan [analitik](app/src/main/java/com/mamay/eduvark_newrepo/view/lecturer/analytics/LecturerAnalyticsScreen.kt) dengan ID topik atau mahasiswa sebagai kunci. | Bandingkan frame terlambat dan alokasi selama gulir 500 baris. Uji font besar, lanskap, filter, mahasiswa tanpa pengumpulan, nilai 0 dan nilai kosong. FR-029–033/057, AC-010/011/015. |
| 3 · Waktu tunggu mahasiswa | Selaraskan pemilihan pramuat dengan dua kartu pertama. Pisahkan kesiapan konten yang sudah diizinkan dari kesiapan feedback atau materi pendukung pada [studi kasus](app/src/main/java/com/mamay/eduvark_newrepo/view/student/cases/StudentCaseViewModel.kt). | Uji dua topik tanpa kasus, ketersediaan belum diketahui, feedback lambat dan sesi berakhir. Pertahankan pemeriksaan akses, prioritas galat topik, pengiriman final, dan nilai tersimpan sebelum slider aktif. FR-015/017/040/056, BR-03, AC-004/005/007/008. |
| 4 · Kelengkapan topik | [Daftar topik](app/src/main/java/com/mamay/eduvark_newrepo/data/repository/TopicRepositoryImpl.kt) bisa berhenti pada batas 100 halaman, metadata hilang atau halaman kosong. Deteksi hasil parsial dan duplikasi. Setelah penolakan urutan, muat ulang dari server agar cache usang tidak dikirim ulang. | Uji 101 topik, total berubah, penambahan oleh dosen lain dan batas 10.000 topik. Urutan hanya dikirim saat daftar lengkap. FR-017/056, AC-004/015. |
| 5 · Sesi dan penyimpanan | Ukur retensi kunci per pencarian pada [cache sesi](app/src/main/java/com/mamay/eduvark_newrepo/core/session/SessionDataCache.kt) serta total byte pada [penyimpanan materi](app/src/main/java/com/mamay/eduvark_newrepo/core/files/AndroidMaterialFileStore.kt). | Coba banyak pencarian, pergantian akun dan unduhan berulang. Pembersihan sebelum penambahan dapat menyisakan 10 berkas lama dan satu baru, secara teoretis 1.100 MiB bila semua berukuran maksimum. Jangan melepas kunci aktif, merusak berkas yang sedang dibuka, atau melewati pemeriksaan izin. FR-012/015/034, BR-03, AC-005/012/014. |

## Verifikasi sebelum dan setelah rilis

Perintah berikut menguji kode debug dan memeriksa varian resmi.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
./gradlew :app:lintDebug :app:lintRelease
```

Hasil pemeriksaan lokal menunjukkan **267 dari 267 tes unit lulus**. Lint
menemukan 0 galat, 76 peringatan debug dan 59 peringatan rilis. Pada rilis
ada 33 saran terkait bentuk jamak dan 18 sumber daya yang diduga tidak
terpakai. Periksa pemakaian dinamis dan terjemahan sebelum menghapus aset.

### Hasil perangkat dan batas pengukuran

Pada sesi debug sebelumnya, 83 tes lulus di POCO M6 Pro. Satu peluncuran
dingin mencatat `TotalTime` 1.895 ms dan empat dari enam frame awal
terlambat. Sampel tunggal ini belum mengukur kelancaran selama penggunaan.

Dalam statistik gabungan Android untuk paket uji, `dumpsys graphicsstats`
mencatat **1.400 dari 11.470 frame terlambat (12,21%)**. Median durasi frame
10 ms, p95 44 ms, dan p99 129 ms. Android juga mencatat 1.337 kejadian
ketika thread antarmuka lambat. Beberapa penyebab dapat terjadi bersamaan.
Data gabungan tidak mengidentifikasi layar, urutan interaksi, atau penyebab
tunggal. Gunakan rekaman per layar untuk memeriksa daftar Penilaian dan
analitik terlebih dahulu.

Angka tersebut berasal dari build debug. Kecepatan APK resmi 1.1.0,
login langsung, dan pembaruan fisik dari 1.0.0 belum diuji.

Untuk membandingkan rilis, gunakan perangkat, data, jaringan, dan kondisi
suhu yang sama. Lakukan sedikitnya 20 peluncuran dingin per versi sebagai
pengukuran awal. Pisahkan waktu menuju frame pertama, durasi splash terlihat,
persiapan sesi, dan waktu sampai Beranda bisa dipakai. Laporkan median, p95,
jumlah kegagalan, dan frame terlambat. Target satu detik pada NFR-005 dan
AC-015 berlaku untuk splash. Periksa juga bahwa splash tidak muncul kembali
saat aplikasi dilanjutkan atau layar diputar.

Jika koneksi gagal, ukur resolusi DNS, TLS, dan respons API secara terpisah.
Koneksi Wi-Fi dapat aktif saat DNS Pribadi gagal. Respons pemeriksaan
kesiapan server dari komputer belum membuktikan akses dari HP. Pertahankan
HTTPS dan validasi sertifikat. Gunakan akun uji terpisah untuk setiap peran.
