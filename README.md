# Amier Monitor

Aplikasi Android untuk memantau pemakaian data dan kecepatan jaringan.

- Pemakaian **hari ini** dan **bulan ini** (mengikuti tanggal reset paket), dipisah **seluler** dan **WiFi**
- Angka **kecepatan live** di status bar + notifikasi menetap berisi ringkasan pemakaian
- **Riwayat** per tanggal dan per aplikasi (Siklus ini / 30 hari / Siklus lalu)
- **Batas kuota paket** dengan peringatan 50%, 75%, 90%, dan 100%
- **Widget** layar utama dan **tombol cepat** (Quick Settings)
- Tab **Jaringan**: kekuatan sinyal, **grafik kecepatan live**, **riwayat sinyal per jam**, VPN, ping, IP publik, dan **kunci jaringan** (Info radio)
- **Ping live** di notifikasi, **tes kecepatan**, **speed meter melayang**
- Peringatan **aplikasi boros** di latar belakang & **ringkasan mingguan**
- **Bagikan ringkasan** pemakaian sebagai gambar
- Cek update langsung dari aplikasi
- Tema gelap pekat (hitam AMOLED)
- Setiap fitur bisa dinyalakan/dimatikan di Pengaturan

Angka pemakaian diambil dari `NetworkStatsManager`, sumber yang sama dengan Setelan → Penggunaan data.

## Izin

| Izin | Gunanya |
|---|---|
| Akses penggunaan | Membaca pemakaian seluler & WiFi (diaktifkan manual dari tombol di aplikasi) |
| Notifikasi | Notifikasi menetap & angka kecepatan di status bar |
| Abaikan optimasi baterai (opsional) | Supaya pemantau tidak dihentikan sistem |

Android 10 ke atas.

## Build

Setiap push ke `main` dibangun otomatis oleh GitHub Actions (`.github/workflows/build.yml`):
unit test → APK rilis → rilis GitHub `build-N` → kiriman ke channel Telegram `#AmierMonitor`.
Rilis & Telegram berjalan bila secret `KEYSTORE_BASE64` / `KEYSTORE_PASSWORD` (dan `TELEGRAM_BOT_TOKEN` / `TELEGRAM_CHAT_ID`) sudah diisi.

---

By: **Amier Cassanova**
