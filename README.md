# Nexora Cloud ID (`v30.0.0`)

Aplikasi galeri & pengelola penyimpanan multi-cloud native untuk Android berbasis **Kotlin + Jetpack Compose + Material Design 3** dengan antarmuka **Glass UI**, dukungan 8 sumber penyimpanan, Brankas Aman terenkripsi, Smart Gallery AI offline, dan Mode Performa adaptif.

> 📖 **Dokumentasi Lengkap:** Lihat [**FITUR.md**](./FITUR.md) untuk penjelasan detail, tabel perbandingan, dan panduan penggunaan seluruh fitur Nexora Cloud ID.

---

## Ringkasan Fitur Utama

- **8 Sumber Penyimpanan Terpadu + Unified Cloud**: Beralih mulus antara **Lokal**, **Google Drive**, **GitHub**, **Telegram (TDLib)**, **WebDAV**, **FTP/SFTP**, **S3/R2**, dan **Dropbox** — atau gabungkan seluruhnya dalam tampilan **Semua Cloud** dengan 4 tab konsisten (*Foto*, *Aman*, *Album*, *Cari*).
- **Cosmic Storage Orbit**: Menu radial interaktif (tahan tab **Foto**) dengan node cincin dalam & luar, partikel bintang, serta pengaturan geometri, efek visual, dan target FPS (30/45/60).
- **Keamanan Sesi & Enkripsi Berlapis**: *Session Vault* terenkripsi **AndroidKeyStore (AES-256-GCM)** dengan opsi **RAM-only** per layanan, kustomisasi modular **Scope API**, Brankas **Aman** 9 partisi (`.nxenc` / ZIP berpassword), Kunci Biometrik, dan sensor **Flip-to-Lock**.
- **Smart Gallery AI Offline**: Pelabelan objek dwibahasa (Inggris–Indonesia) dan pengelompokan wajah secara lokal via **Google ML Kit**, ditambah ekstraksi koordinat GPS & geokoding metadata **EXIF**.
- **Mesin Transfer Anti-Kill, Turbo & Smart Archive**: Hybrid Foreground Service + WorkManager dengan kontrol notifikasi, **Turbo Download** multi-segmen (`.nxpart`), dukungan folder unduhan **SAF / SD Card / USB OTG**, serta gabung & ekstrak otomatis arsip terpecah (`.zip.001`, `.part1`, dll.).
- **Pemeliharaan Cloud & Media**: **Scan Sinkronisasi & Aman Dihapus**, **Deteksi Duplikat SHA-256**, **Sampah 30 hari**, **Riwayat Aktivitas**, **Magic Bytes Inspector**, **Auto-Backup** `.json` terenkripsi, **Mode Jernih (4K/HD)**, dan **Quick Share Cerdas**.
- **Mode Performa & Kustomisasi Penuh**: Deteksi RAM otomatis saat pertama kali dibuka, 4 preset (**Lite**, **Standar**, **Ekstra**, **Premium**) + **14 sakelar manual**, **8 paket tema Glass UI**, **16 kombinasi ikon & nama launcher**, serta **Debug Center & Mini RAM HUD**.

---

## Cara Build APK

1. **Siapkan TDLib prebuilt** (otomatis dijalankan oleh task Gradle `preBuild` / `fetchTdlib`):
   ```bash
   ./scripts/fetch-tdlib.sh
   ```
2. **Build APK Release (R8 Minified & Shrunk) atau Debug**:
   ```bash
   ./gradlew assembleRelease
   # atau untuk versi debug:
   ./gradlew assembleDebug
   ```
   Output APK berada di `app/build/outputs/apk/release/app-release.apk` atau `app/build/outputs/apk/debug/app-debug.apk`.
3. **CI / GitHub Actions**: Workflow build otomatis (Debug & Release + ringkasan ukuran APK) tersedia di [`.github/workflows/build.yml`](./.github/workflows/build.yml).

---

## Catatan Penting
- Beberapa penyedia cloud (seperti Google Drive & Dropbox) menggunakan token akses sementara; pastikan **Auto-Refresh OAuth** tetap aktif atau gunakan fitur *Custom OAuth* untuk penyegaran sesi otomatis.
- GitHub Contents API membatasi ukuran unggahan langsung berkas tunggal di repo standar (±25 MB).
- Pemulihan file lokal dari Brankas Aman kembali ke galeri perangkat membutuhkan Android 10 (API 29) ke atas.
- Efek blur latar belakang penuh membutuhkan Android 12 (API 31+); pada perangkat versi lebih lama, aplikasi otomatis memakai peredupan ringan.

---

© 2026 Nexora Cloud ID (`v30.0.0`) • Lihat detail seluruh fitur di [FITUR.md](./FITUR.md) dan catatan modul aplikasi di [app/README.md](./app/README.md).
