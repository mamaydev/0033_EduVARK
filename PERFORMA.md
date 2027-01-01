# Performa EduVARK untuk Android

## Stabilisasi setelah 1.1.0 · 1 Januari 2027

**Tiga daftar dosen kini hanya menyiapkan baris yang dibutuhkan layar.**
Pada POCO M6 Pro dengan data uji 500 baris, waktu tunggu median untuk
menampilkan Pengumpulan turun dari 6,75 detik menjadi 0,40 detik. Pengukuran
memakai dua build debug. APK resmi 1.1.0 tetap sama dengan rilis 29 Desember.

### Daftar dosen pada perangkat fisik

| Layar | Baris awal A → B | Median buka A → B (ms) | Alokasi saat buka A → B (MiB) | Dua guliran A → B (ms) |
|---|---:|---:|---:|---:|
| [Penilaian](app/src/main/java/com/mamay/eduvark_newrepo/view/lecturer/hub/LecturerHubScreen.kt) | 500 → 5 | 3.864,83 → 406,45 | 42,83 → 1,53 | 3.408,03 → 1.164,30 |
| [Pengumpulan](app/src/main/java/com/mamay/eduvark_newrepo/view/lecturer/assessments/LecturerSubmissionsScreen.kt) | 500 → 3 | 6.746,51 → 398,06 | 69,85 → 0,97 | 2.865,54 → 1.104,56 |
| [Analitik, daftar feedback](app/src/main/java/com/mamay/eduvark_newrepo/view/lecturer/analytics/LecturerAnalyticsScreen.kt) | 500 → 3 | 7.738,68 → 281,89 | 51,84 → 0,96 | 3.400,38 → 944,00 |

Metode pengukuran pada Android 15, 440 dpi, di perangkat yang sama

1. Gunakan kode debug `b99c2e7` (A) dan layar yang dioptimalkan (B).
   Jalankan paket uji identik dalam urutan A–B–B–A, lalu B–A–A–B.
   Tiap versi mendapat empat pengukuran per layar. Semua 24 uji selesai.
2. Berikan 500 topik, mahasiswa tanpa pengiriman atau feedback Visual 0%
   melalui repositori lokal. Pastikan model tetap memuat 500 ID. Hitung
   teks baris dalam pohon semantik Compose sebelum dan setelah menggulir.
3. Ukur sejak pemasangan layar atau ketukan untuk membuka daftar feedback
   sampai Compose selesai memproses perubahan. Alokasi merupakan selisih
   penghitung ART `art.gc.bytes-allocated` proses termasuk penguji.
   Angka tersebut mengukur byte yang dialokasikan selama interval itu.
   Memori yang masih digunakan sesudahnya perlu diukur terpisah.
4. Geser dari 78% ke 24% tinggi layar sebanyak dua kali dengan durasi input
   390 ms per gestur. Pastikan posisi berubah. Waktu mencakup injeksi
   gestur dan penantian hingga Compose kembali siap.

**Batas hasil.** Pada versi B, `FrameMetrics` masih mencatat 16 dari 24 frame
melewati tenggat selama gulir Penilaian, 24 dari 24 pada Pengumpulan dan 16
dari 24 pada Analitik. Pada versi A masing-masing 16 dari 16. Jumlah frame
yang teramati kecil dan waktu uji mencakup sinkronisasi Compose. Pengukuran
ini menunjukkan pengurangan kerja awal. Kelancaran gulir sehari-hari masih
perlu diuji di build rilis dengan data dan gestur pengguna yang representatif.

### Pemeriksaan gulir dengan gerakan bertahap

Pengukuran lanjutan pada build debug `e3b5e53` menggunakan 500 baris per
layar. **Pengumpulan memiliki proporsi frame terlambat tertinggi** dalam
sembilan pengujian terpisah. Dahulukan layar ini saat memeriksa build rilis.

| Layar | Frame mencapai atau melampaui tenggat | Proporsi | Rentang p50 (ms) | Rentang p95 (ms) |
|---|---:|---:|---:|---:|
| Penilaian | 56/278 | 20,14% | 15,11–17,10 | 39,63–42,63 |
| Pengumpulan | 68/266 | 25,56% | 17,92–18,69 | 46,91–51,17 |
| Analitik, daftar feedback | 58/288 | 20,14% | 15,62–16,89 | 39,63–43,52 |

Setiap layar diuji tiga kali melalui `ActivityScenario`. Posisi tiap layar
dalam urutan pengujian bergantian. Setiap pengujian memakai satu geseran
pemanasan lalu tiga geseran terukur dari 78% ke 24% tinggi layar. Penguji
mengirim gerakan bertahap ke activity uji dengan target 650 ms mengikuti
jam perangkat. Waktu dari sentuhan awal hingga pelepasan tercatat
670,12–716,58 ms. Perubahan posisi dan kelengkapan data diperiksa di luar
interval pengukuran.

`FrameMetrics` mengukur durasi total frame dengan waktu sinkronisasi yang
dijadwalkan antara sentuhan awal dan pelepasan. Setiap frame dibandingkan
dengan tenggatnya sendiri. Median tenggat 20 ms. Semua 832 laporan frame
valid, tanpa kehilangan laporan yang terdeteksi. Rentang p50 dan p95
menunjukkan hasil terendah dan tertinggi dari tiga pengujian per layar.
Durasi, penjadwalan dan metode input berbeda dari uji A/B di atas.
Pisahkan kedua hasil saat menarik kesimpulan.

Untuk memeriksa keterbacaan, empat skenario daftar juga dijalankan pada
800 × 360 dp dengan teks 130% serta 320 × 570 dp dengan teks 150%.
Kedelapan tes tambahan lulus, termasuk akses ke baris terakhir, filter,
status, waktu pengiriman dan nilai 0. Ukuran disimulasikan melalui Compose
di POCO yang sama.

### Perilaku yang dipertahankan

- [Antrean Penilaian](app/src/main/java/com/mamay/eduvark_newrepo/view/lecturer/hub/LecturerHubViewModel.kt)
  memakai paling banyak tiga pekerja untuk 20, 100 atau 500 topik. Dulu
  masing-masing membuat 20, 100 dan 500 tugas. Ketukan memprioritaskan kartu,
  hasil hanya memperbarui kartu terkait, dan dua ketukan saat menunggu hanya
  menghasilkan satu tujuan. Kegagalan satu kartu tetap bisa dicoba ulang.
  [Tes fisik](app/src/androidTest/java/com/mamay/eduvark_newrepo/view/lecturer/hub/LecturerListsInstrumentedTest.kt)
  juga memeriksa empat status pengumpulan, waktu kirim, nilai 0 dan filter.
- [Persiapan mahasiswa](app/src/main/java/com/mamay/eduvark_newrepo/domain/usecase/PrepareSessionUseCase.kt)
  mengikuti dua topik terbit pertama yang dipilih Beranda. Bila keduanya
  tanpa kasus, dua permintaan ke topik berikutnya kini tidak diperlukan.
  Persiapan dosen tetap memiliki empat pekerja dan batas 20 detik terpisah
  dari antrean layar Penilaian.
- [Materi](app/src/main/java/com/mamay/eduvark_newrepo/view/student/materials/StudentMaterialsViewModel.kt)
  yang telah diizinkan bisa dibuka sambil menunggu feedback. Jika pembacaan
  gagal, pengguna harus mencoba membaca kembali sebelum menyimpan. Nilai 0%
  tetap sah. [Materi dan studi kasus](app/src/main/java/com/mamay/eduvark_newrepo/view/student/materials/StudentMaterialOpen.kt)
  meminta izin setiap kali pengguna membuka berkas atau tautan. Penolakan
  akses kelas membatalkan pekerjaan yang tertunda dan mengosongkan tampilan
  terkait tanpa memaksa pengguna keluar.
- [Daftar topik](app/src/main/java/com/mamay/eduvark_newrepo/data/repository/TopicRepositoryImpl.kt)
  menolak halaman tidak lengkap, metadata hilang, perubahan total dan ID
  ganda. Pengaman 100 halaman × 100 baris kini melaporkan kegagalan bila
  data melampaui batas. Urutan yang ditolak server memicu pembacaan ulang.
- [Cache sesi](app/src/main/java/com/mamay/eduvark_newrepo/core/session/SessionDataCache.kt)
  menyimpan maksimal 32 halaman pencarian Admin yang paling baru dipakai.
  Kunci permintaan dilepas setelah pemuat dan semua penunggu selesai.
  [Berkas privat](app/src/main/java/com/mamay/eduvark_newrepo/core/files/AndroidMaterialFileStore.kt)
  dibersihkan setelah unduhan berhasil dengan target sepuluh berkas selesai
  dan masa simpan 24 jam. Berkas yang sedang ditulis dikecualikan. Ini batas
  jumlah berkas, sehingga total byte bergantung pada ukuran materi.

### Bukti regresi dan jaringan

Sebanyak **314 tes unit dan 91 tes perangkat** lulus tanpa ada yang dilewati.
Build aplikasi debug dan APK penguji berhasil. Lint offline tidak menemukan
galat. Tersisa 29 peringatan debug
dan 19 peringatan rilis terkait versi, ikon, bentuk jamak dan sumber daya.
Perbedaan hasil lint juga dipengaruhi informasi versi yang tersedia offline.
Tidak ada pembaruan dependensi selama stabilisasi ini.

Satu pengujian tambahan di POCO memakai Express dan PostgreSQL terisolasi
melalui HTTPS lokal. Klien menjalankan 46 metode Retrofit. Dari 100
permintaan, empat penolakan 403 dan satu 428 sesuai prasyarat bisnis.
Tiga peran berhasil logout dan tidak ada sesi aktif tersisa. Penguji
menggunakan layar Compose dan ViewModel aplikasi, mengatur perpindahan
layar serta menyimpan sesi di memori. Navigasi diuji terpisah dalam
[tes tab](app/src/androidTest/java/com/mamay/eduvark_newrepo/view/navigation/RootTabNavigationInstrumentedTest.kt)
dan [kepemilikan sesi](app/src/androidTest/java/com/mamay/eduvark_newrepo/view/navigation/SessionOwnershipInstrumentedTest.kt).

Pada POCO, tiga pasang GET publik dengan OkHttp dan TLS 1.3 memperoleh
HTTP 200. Waktu `/api/v1/health` adalah 7.369, 52 dan 65 ms. Waktu
`/api/v1/health/ready` adalah 179, 176 dan 235 ms. Sampel pertama mencakup
pembentukan koneksi. Tes ini belum mengukur autentikasi, membuktikan
penyebab jeda, atau mengidentifikasi commit server yang sedang aktif.

## Catatan rilis 1.1.0 · 29 Desember 2026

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

## Prioritas yang dicatat pada 29 Desember

Daftar ini mendasari pengujian 1 Januari di atas. Angka dan risiko berikut
menggambarkan versi 1.1.0 saat dirilis.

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

Angka tersebut berasal dari build debug. Pada 29 Desember, saat audit
ditutup, sesi uji belum mencakup peluncuran APK resmi 1.1.0, login langsung
atau pemeriksaan perangkat sesudah pembaruan dari 1.0.0.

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
