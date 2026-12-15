# Changelog

Semua perubahan penting pada aplikasi Android EduVARK dicatat di berkas ini.
Format mengikuti [Keep a Changelog](https://keepachangelog.com/en/1.1.0/)
dan versi mengikuti [Semantic Versioning](https://semver.org/).

## [Unreleased]

## [1.0.0] - 2026-12-15

### Added

- Rilis publik pertama EduVARK dengan aplikasi Android untuk mahasiswa, dosen,
  dan admin.
- Autentikasi dan akun: login, logout, refresh sesi, ganti password, dan profil.
- Preferensi VARK (Visual, Aural, Read/Write, Kinesthetic) yang dipilih sekali
  dan dapat diubah dari layar Akun.
- Mahasiswa: dashboard, daftar topik, materi (unduh dan buka melalui
  FileProvider), feedback V/A/R, studi kasus, pengumpulan jawaban, dan riwayat
  topik terarsip.
- Dosen: hub, pengelolaan topik dan materi, daftar submission, penilaian dan
  komentar, analitik feedback, serta riwayat topik terarsip.
- Admin: daftar dan filter pengguna, tambah pengguna, detail, ubah role, reset
  password, nonaktifkan, dan reaktivasi akun.
- Navigasi berbasis peran dalam satu NavHost untuk mahasiswa, dosen, dan admin.
- Dukungan splash screen, navigasi adaptif kartu topik Kinesthetic, dan
  prefetch setelah login.

### Changed

- Application ID rilis menjadi `com.mamay.eduvark`.
- Release build memakai `https://eduvark-backend.fly.dev/api/v1/` dan menolak
  override base URL.

### Security

- Sesi disimpan di DataStore dan dikecualikan dari cloud backup serta device
  transfer.
- Release build memakai HTTPS dan tidak mengaktifkan logging HTTP.
- Klien mengirim `X-EduVARK-Client-Version: 2`; backend produksi menolak versi
  klien yang tidak didukung.

### Notes

- Persyaratan minimum: Android 7.0 (API 24).
- Pengguna yang memiliki build debug lama harus melakukan uninstall sekali
  karena application ID dan sertifikat signing release berbeda.
- Rilis pertama ini belum memiliki versi publik sebelumnya; pengujian upgrade
  in-place dijadwalkan pada rilis berikutnya.
