# Modul Aplikasi Nexora Cloud ID (`v30.0.0`)

Modul `:app` adalah inti aplikasi Android **Nexora Cloud ID** yang dibangun menggunakan **Kotlin 2.0**, **Jetpack Compose**, dan **Material Design 3** dengan arsitektur modern yang ringan, responsif, dan aman.

> 📖 **Katalog & Panduan Fitur Lengkap:** Baca [**../FITUR.md**](../FITUR.md) untuk daftar menyeluruh seluruh fitur pengguna, tabel preset Mode Performa, dan cara penggunaan tiap layar.

---

## Ringkasan Kapabilitas Modul `:app`

1. **8 Penyedia Penyimpanan & Unified Cloud**
   - Mendukung **Lokal**, **Google Drive**, **GitHub**, **Telegram (TDLib JNI)**, **WebDAV** (OkHttp), **FTP / FTPS** (Apache Commons Net), **SFTP** (JSch), **S3 / R2**, dan **Dropbox** (PKCE OAuth), serta tampilan gabungan **Semua Cloud**.
2. **UI Kosmik & Mode Performa Adaptif**
   - Antarmuka **Glass UI** dengan 8 tema, **Cosmic Storage Orbit** (menu radial *long-press* dengan kontrol FPS & partikel), **16 alias ikon/nama launcher**, serta **Mode Performa** (deteksi spesifikasi RAM otomatis + preset *Lite / Standar / Ekstra / Premium* + 14 sakelar manual).
3. **Smart Gallery AI & Inspeksi Berkas**
   - Pengindeksan foto offline menggunakan **ML Kit Image Labeling & Face Detection**, kamus label dwibahasa (EN–ID), ekstraksi koordinat GPS/tanggal **EXIF**, dan validasi header berkas via **Magic Bytes Inspector**.
4. **Keamanan Sesi & Brankas Multi-Partisi**
   - Enkripsi token **AndroidKeyStore (AES-256-GCM)** dengan pilihan mode **RAM-only**, **Safe Folder** 9 partisi (`.nxenc` / ZIP berpassword), **BiometricPrompt**, serta kunci sensor **Flip-to-Lock**.
5. **Transfer Anti-Kill, Turbo & Arsip**
   - Eksekusi latar belakang **Foreground Service + WorkManager**, pengunduh paralel multi-segmen **Turbo Download** (`.nxpart`), dukungan **SAF / SD Card / USB OTG**, serta penggabung & pengekstrak arsip terpecah (**Smart Archive**).
6. **Diagnostik & Pemeliharaan**
   - **Scan Sinkronisasi & Aman Dihapus**, **Deteksi Duplikat SHA-256**, **Sampah 30 hari**, **Auto-Backup `.json` terenkripsi**, pemutar media **Media3 ExoPlayer**, **Mode Jernih (4K/HD)**, **Quick Share Classifier**, dan **Debug Center + Mini RAM HUD**.

---

## Spesifikasi Teknis & Pustaka Utama

| Komponen | Spesifikasi / Pustaka |
| :--- | :--- |
| **Paket & Versi** | `com.nexoracloud.app` • `versionCode = 30` • `versionName = "30.0.0"` |
| **SDK Android** | `minSdk = 26` (Android 8.0) • `compileSdk = 35` • `targetSdk = 35` |
| **ABI Native** | `arm64-v8a` (`libtdjni.so` + `classes3.jar`) |
| **UI & Navigasi** | Jetpack Compose BOM (`2024.12.01`), Material 3, Glass & Motion Engine |
| **Jaringan & Cloud** | OkHttp 4.12, Apache Commons Net 3.11.1, JSch 0.2.21, Play Services Auth 21.3, Browser Custom Tabs |
| **Media & AI Lokal** | Media3 ExoPlayer 1.5, ML Kit Image Labeling 17.0.9 & Face Detection 16.1.7, ExifInterface 1.4.2, ZXing 3.5.3 |
| **Latar & Storage** | WorkManager 2.10, Biometric 1.1, DocumentFile 1.0.1 |

---

## Panduan Build Singkat

1. Unduh pustaka TDLib prebuilt jika belum tersedia (`./scripts/fetch-tdlib.sh` — otomatis dijalankan oleh task `fetchTdlib` saat `preBuild`).
2. Jalankan `./gradlew assembleDebug` untuk build cepat atau `./gradlew assembleRelease` untuk build rilis teroptimasi (R8 + Resource Shrinking).

---
© 2026 Nexora Cloud ID (`v30.0.0`)
