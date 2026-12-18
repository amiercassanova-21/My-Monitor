# Amier Monitor

Aplikasi Android untuk memantau pemakaian data dan kecepatan jaringan.

- Pemakaian **hari ini** dan **bulan ini** (mengikuti tanggal reset paket), dipisah **seluler** dan **WiFi**
- Angka **kecepatan live** di status bar + notifikasi menetap berisi ringkasan pemakaian
- Estimasi **biaya seluler** (opsional, isi harga per GB)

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
