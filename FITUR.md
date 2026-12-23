# Daftar Lengkap Fitur — Nexora Cloud ID (`v30.0.0`)

Dokumentasi ini merangkum seluruh fitur yang tersedia di **Nexora Cloud ID** versi **30.0.0** (aplikasi Android native berbasis Kotlin, Jetpack Compose, dan Material Design 3). Seluruh nama menu, tombol, dan preset ditulis sesuai antarmuka di dalam aplikasi agar mudah diikuti.

---

## Daftar Isi

1. [Galeri Terpadu & 8 Sumber Penyimpanan](#1-galeri-terpadu--8-sumber-penyimpanan)
2. [Cosmic Storage Orbit (Menu Radial Long-Press)](#2-cosmic-storage-orbit-menu-radial-long-press)
3. [Autentikasi Multi-Provider, Session Vault & Scope API](#3-autentikasi-multi-provider-session-vault--scope-api)
4. [Smart Gallery AI (Indeks Pintar Offline)](#4-smart-gallery-ai-indeks-pintar-offline)
5. [Mesin Transfer Anti-Kill, Turbo Download & Smart Archive](#5-mesin-transfer-anti-kill-turbo-download--smart-archive)
6. [Brankas "Aman" Multi-Partisi & Enkripsi Portabel](#6-brankas-aman-multi-partisi--enkripsi-portabel)
7. [Sinkronisasi Lintas Cloud, Duplikat, Sampah & Auto-Backup](#7-sinkronisasi-lintas-cloud-duplikat-sampah--auto-backup)
8. [Pemutar Media, Mode Jernih (HD/4K) & Quick Share Cerdas](#8-pemutar-media-mode-jernih-hd4k--quick-share-cerdas)
9. [Mode Performa & Pengaturan Sakelar Fitur](#9-mode-performa--pengaturan-sakelar-fitur)
10. [Tampilan Glass UI, Identitas Aplikasi & Debug Center](#10-tampilan-glass-ui-identitas-aplikasi--debug-center)

---

## 1. Galeri Terpadu & 8 Sumber Penyimpanan

Nexora Cloud ID menyatukan penyimpanan lokal perangkat dan berbagai layanan cloud dalam satu tata letak **4 tab konsisten** (**Foto**, **Aman**, **Album**, dan **Cari**), plus mode **Semua Cloud (Unified Cloud)** untuk melihat gabungan media cloud secara serentak.

### Daftar Sumber Penyimpanan

| Sumber | Label di Aplikasi | Fungsi Utama | Placeholder Pencarian |
| :--- | :--- | :--- | :--- |
| **Perangkat Lokal** | Lokal | Galeri foto, video, dan folder penyimpanan internal / SD Card / USB OTG | `Cari di Nexora Cloud` |
| **Google Drive** | Google Drive | Jelajah folder, pratinjau, unggah, unduh, salin/pindah lintas cloud | `Cari di Google Drive` |
| **GitHub** | GitHub | Penyimpanan berkas langsung ke repositori & branch pilihan | `Cari di GitHub` |
| **Telegram** | Telegram | Akses cloud Telegram (Saved Messages / Channel) via TDLib native | `Cari di Telegram Cloud` |
| **WebDAV** | WebDAV | Koneksi server Nextcloud, ownCloud, Synology, atau server WebDAV standar | `Cari di WebDAV` |
| **FTP / SFTP** | FTP / SFTP | Klien native FTP, FTPS, dan SFTP modern (JSch) ke server jarak jauh | `Cari di Server FTP/SFTP` |
| **S3 / R2** | S3 / R2 | Penyimpanan objek kompatibel Amazon S3, Cloudflare R2, MinIO, Wasabi, dll. | `Cari di Bucket S3 / R2` |
| **Dropbox** | Dropbox | Jelajah folder, pratinjau, unggah, unduh, dan manajemen media Dropbox | `Cari di Dropbox` |

### Kemampuan Galeri & Navigasi
- **Unified Cloud View (Semua Cloud)**: Menggabungkan indeks media dari seluruh penyedia cloud yang sedang terhubung dalam satu tampilan Foto, Aman, Album, dan Cari terpadu.
- **Seleksi Batch & Aksi Masal**: Tekan lama item di grid untuk memilih banyak file sekaligus (unduh, salin, pindah ke cloud lain, masukkan ke Brankas Aman, atau hapus).
- **Konfirmasi Geser (Slide-to-Delete)**: Penghapusan permanen dilindungi dialog konfirmasi geser dari kiri ke kanan untuk mencegah ketukan tidak disengaja.
- **Filter Media Lengkap**: Saring isi galeri berdasarkan **Foto**, **Video**, **Audio**, atau **Dokumen** (disertai badge durasi video, lencana channel asal Telegram, dan status cache offline).
- **Skeleton Shimmer Bertema**: Indikator pemuatan bergaya *shimmer* bertuliskan **NEXORA CLOUD** yang warnanya otomatis mengikuti tema aktif.
- **Kolom Grid Fleksibel**: Ubah kerapatan grid galeri antara **2 hingga 5 kolom** melalui **Setelan > Tampilan & Nuansa**.

> **Cara Pakai:** Ketuk ikon sumber di bilah pencarian atau tahan tombol tab **Foto** untuk berpindah cepat antara Lokal, Cloud tertentu, atau Semua Cloud.

---

## 2. Cosmic Storage Orbit (Menu Radial Long-Press)

**Cosmic Storage Orbit** adalah menu radial melingkar bergaya kosmik yang muncul saat pengguna menahan (*long-press*) tab navigasi **Foto** atau memicu menu orbit cepat.

### Pembagian Node Orbit
- **Cincin Dalam (Core Storage)**: Cloud (Semua Cloud), Lokal, Telegram, Google Drive, dan GitHub.
- **Cincin Luar (Extended & Utilitas)**: WebDAV, FTP / SFTP, S3 / R2, Dropbox, Cache / Indeks DB, dan Brankas Aman.

### Parameter Kustomisasi Orbit
Melalui menu **Setelan > Cosmic Storage Orbit**, seluruh detail visual dan interaksi dapat diatur:
- **Umum**: Aktif/nonaktif Orbit, ikuti tema aplikasi atau pakai tema *Deep Space Purple*, tutup otomatis setelah memilih node, durasi *long-press*.
- **Geometri & Cincin**: Radius orbit, ukuran orb pusat, ukuran node, jarak node, rotasi awal, jumlah cincin (1–5), ketebalan, kecepatan putar, dan intensitas pendar (*glow*).
- **Partikel & Efek Visual**: Jumlah partikel bintang (0–65+), kecepatan, ukuran, opasitas, intensitas *bloom*, opasitas kaca, peredupan latar, serta blur latar belakang (Android 12+).
- **Animasi & Performa**: Durasi buka/tutup, jeda muncul bertahap (*stagger*), kekakuan pegas (*spring*), umpan balik getar (*haptic*), dan batas **Target FPS** (30 / 45 / 60 FPS) yang otomatis ikut menyesuaikan saat **Mode Performa** diganti.

> **Cara Pakai:** Tahan tombol **Foto** di navigasi bawah selama ~0,45 detik, lalu geser jari langsung ke node penyimpanan tujuan dan lepaskan.

---

## 3. Autentikasi Multi-Provider, Session Vault & Scope API

Setiap penyedia cloud dikelola secara terisolasi agar kredensial tidak saling bercampur, lengkap dengan perlindungan enkripsi tingkat perangkat keras.

### Metode Login Tiap Layanan
- **Telegram Cloud (TDLib Native)**:
  - **Zero Pre-Auth Leak**: Rilis bersih tanpa sesi atau kredensial bawaan developer.
  - Mendukung login via **Nomor Telepon + Kode OTP + 2FA (Password)** maupun **Scan QR Code**.
  - Pengaturan **Proxy Telegram** (SOCKS5 / HTTP / MTProto) dan pemilihan **multi-channel** untuk membaca beberapa channel sekaligus serta menentukan channel tujuan unggahan (*Tulis*).
- **Google Drive**:
  - **Google Account Picker** resmi Android untuk login instan, auto-refresh token (`oauth_auto_refresh`), dukungan **Custom OAuth Client ID / Secret / Redirect URI** melalui Chrome Custom Tabs, serta input token manual.
- **GitHub Storage**:
  - Mendukung **GitHub OAuth Browser**, **GitHub Device Flow** (cukup masukkan kode perangkat), dan **Personal Access Token (PAT)**; mendukung pembuatan repositori baru langsung dari aplikasi.
- **Dropbox**:
  - Autentikasi **OAuth 2.0 PKCE** otomatis dengan pembaruan refresh token maupun input token manual.
- **WebDAV, FTP/SFTP, dan S3/R2**:
  - Pengisian endpoint/host, port, mode protokol (FTP / FTPS / SFTP), wilayah (*region*), nama bucket, dan kredensial akses masing-masing.

### Session Vault & Kustomisasi Scope API
- **Sakelar "Simpan Sesi" Global & Per-Layanan**:
  - **Aktif (ON)**: Token dan kredensial dienkripsi menggunakan **AndroidKeyStore (AES-256-GCM)** agar tetap login saat aplikasi dibuka kembali.
  - **Nonaktif (OFF)**: Kredensial hanya disimpan sementara di memori aktif (**RAM-only**) dan residu disk otomatis dibersihkan saat aplikasi ditutup atau saat cold start.
- **Kustomisasi Izin & Scope API (`Setelan > Kustomisasi Izin & Scope API`)**: Pengguna dapat mencentang secara modular izin/scope OAuth Google dan GitHub yang boleh diminta saat login.
- **Logout Eksplisit per Layanan**: Memutus sesi satu layanan dengan tombol dinamis (misalnya *"Logout Akun [Nama / +62xxx]"*) tanpa mengganggu layanan cloud lainnya.

---

## 4. Smart Gallery AI (Indeks Pintar Offline)

Nexora Cloud ID memproses pengenalan foto secara **100% lokal di perangkat** menggunakan **Google ML Kit** dan metadata **EXIF**, tanpa mengirim foto Anda ke server pihak ketiga.

### Kemampuan Utama
- **Deteksi Objek Dwibahasa (Inggris–Indonesia)**: Mengklasifikasikan isi foto otomatis (misalnya pemandangan, makanan, dokumen, kendaraan, hewan, dll.) menggunakan kamus label dwibahasa sehingga dapat dicari dengan kata kunci bahasa Indonesia maupun Inggris.
- **Pengelompokan Wajah (*Face Clustering*)**: Mendeteksi wajah di foto dan mengelompokkannya secara offline berdasarkan kesamaan vektor fitur (*cosine similarity*), lengkap dengan pratinjau avatar wajah di halaman **Indeks DB & Smart Gallery**.
- **Ekstraksi Lokasi GPS & Geokoding EXIF**: Membaca koordinat lintang/bujur dan tanggal asli dari header EXIF foto serta mengubahnya menjadi nama lokasi/kota secara otomatis.
- **Pembaruan Terjadwal & Kontrol Manual**: Pengindeksan latar berjalan melalui WorkManager dan dapat dijeda atau dimatikan lewat Mode Performa maupun Sakelar Fitur.

> **Cara Pakai:** Buka **Tab Cari** untuk mencari foto berdasarkan objek, wajah, atau nama kota, atau buka menu **Indeks DB** dari Cosmic Storage Orbit untuk melihat hasil pengelompokan wajah dan status indeks.

---

## 5. Mesin Transfer Anti-Kill, Turbo Download & Smart Archive

Sistem transfer file dirancang agar tahan terhadap penghentian paksa sistem Android dan mendukung pengunduhan cepat serta penanganan berkas arsip terpecah.

### Transfer Latar Belakang Anti-Kill
- **Hybrid Foreground Service + WorkManager**: Proses unggah, unduh, dan salin/pindah lintas cloud tetap berjalan meskipun layar mati atau aplikasi disapu dari *Recent Apps*.
- **Kontrol Langsung di Notifikasi**: Menampilkan bilah progres, persentase, kecepatan transfer, serta tombol **Jeda / Lanjutkan / Batal** yang selalu sinkron dengan layar **Transfer & Antrean**.
- **Auto-Retry 3x**: Kegagalan koneksi HTTP sementara otomatis dicoba ulang dengan jeda bertahap (*exponential backoff*).
- **Banner Pengecualian Baterai**: Membantu pengguna menonaktifkan pembatasan hemat baterai Android serta panduan Autostart khusus perangkat **MIUI / HyperOS**.

### Turbo Download Dual-Lane & Storage SAF
- **Unduhan Multi-Segmen**: Memecah file besar menjadi beberapa jalur unduhan paralel (`.nxpart`) untuk memaksimalkan kecepatan serta mendukung lanjutkan unduhan (*resume*) jika terputus.
- **Adaptive Wi-Fi vs Seluler**: Konfigurasi jumlah koneksi dan batas transfer dapat dibedakan atau disesuaikan dengan jaringan aktif.
- **Folder Unduhan Kustom (SAF / SD Card / USB OTG)**: Pengguna bisa memilih lokasi simpan di kartu SD, penyimpanan USB OTG, atau folder khusus lewat *Storage Access Framework* serta mengaktifkan opsi **"Selalu tanya lokasi simpan"**.

### Smart Archive Manager
- **Pemindai Arsip Terpecah Otomatis**: Mendeteksi berkas multi-bagian di folder unduhan (seperti `.zip.001`, `.7z.001`, `.part1.rar`, `.r00`, dll.) dan memverifikasi kelengkapan urutan part serta header Magic Bytes.
- **Gabung & Ekstrak Sekali Ketuk**: Menggabungkan seluruh bagian arsip secara berurutan dan mengekstraknya langsung ke folder tujuan tanpa memerlukan aplikasi pihak ketiga.

---

## 6. Brankas "Aman" Multi-Partisi & Enkripsi Portabel

Brankas **Aman** memisahkan berkas privat dari galeri utama dan menyimpannya di dalam ruang terenkripsi.

### Struktur & Pengamanan
- **9 Partisi Terpisah**: Partisi khusus untuk **Lokal**, **Google Drive**, **GitHub**, **Telegram**, **WebDAV**, **FTP / SFTP**, **S3 / R2**, **Dropbox**, dan **Lainnya**.
- **Master PIN atau Sandi per Partisi**: Pengguna bebas memakai satu Master PIN untuk semua partisi atau mengatur kata sandi berbeda untuk tiap penyedia cloud.
- **Isolasi Galeri Utama**: Media cloud yang dipindahkan ke Brankas Aman langsung disembunyikan dari daftar galeri publik lewat *Safe Registry* terenkripsi tanpa perlu mengunduh atau mengunggah ulang file aslinya.
- **Enkripsi Portabel untuk Berkas Lokal**:
  - **XOR Header Obfuscation (`.nxenc`)**: Proses sangat cepat dengan overhead memori minimal, mudah didekripsi secara portabel.
  - **ZIP Store Berpassword**: Membungkus file aman dalam format ZIP terproteksi sandi yang kompatibel dengan pengelola arsip standar.
- **Kunci Aplikasi, Biometrik & Flip-to-Lock**:
  - Kunci seluruh aplikasi saat dibuka menggunakan **Sidik Jari / Pengenalan Wajah (BiometricPrompt)** atau PIN.
  - **Flip-to-Lock**: Putar layar ponsel menghadap ke bawah untuk mengunci aplikasi seketika menggunakan sensor akselerometer.
- **Pemulihan Aman**: Berkas lokal dari Brankas Aman dapat dipulihkan kembali ke galeri perangkat (MediaStore Android 10+) kapan saja.

---

## 7. Sinkronisasi Lintas Cloud, Duplikat, Sampah & Auto-Backup

Rangkaian alat pemeliharaan untuk menjaga kebersihan ruang penyimpanan dan keamanan konfigurasi akun.

| Fitur | Lokasi Menu | Fungsi Utama |
| :--- | :--- | :--- |
| **Scan Sinkronisasi & Aman Dihapus** | `Setelan > Scan Sinkronisasi & Aman Dihapus` | Mencocokkan file lokal terhadap seluruh cloud yang terhubung untuk menandai file mana yang sudah aman dicadangkan dan boleh dihapus dari memori HP |
| **Deteksi Duplikat** | `Setelan > Deteksi Duplikat` | Memindai dan mengelompokkan file ganda di perangkat maupun cloud menggunakan pencocokan sidik jari **SHA-256** |
| **Sampah (30 Hari)** | `Setelan > Sampah` | Menampung sementara berkas yang dihapus agar masih bisa dipulihkan dalam jangka waktu **30 hari** sebelum terhapus permanen |
| **Riwayat Aktivitas** | `Setelan > Riwayat Aktivitas` | Mencatat kronologi seluruh aksi pengguna (unggah, unduh, pindah, hapus, backup, sinkronisasi) |
| **Storage & Analitik** | `Setelan > Storage & Analitik` | Grafik/ringkasan pemakaian ruang multi-cloud, inspeksi **Magic Bytes** keaslian tipe file, dan pembersih cache |
| **Backup & Pemulihan `.json`** | `Setelan > Cadangkan & Pulihkan` | Ekspor & impor seluruh pengaturan, koneksi, dan konfigurasi ke berkas JSON standar atau **terenkripsi kata sandi**, plus jadwal **Auto-Backup** otomatis |

---

## 8. Pemutar Media, Mode Jernih (HD/4K) & Quick Share Cerdas

### Pemutar Video/Audio & Penampil Foto
- **Media3 ExoPlayer Terintegrasi**: Memutar video dan audio langsung dari penyimpanan lokal maupun *streaming* cloud tanpa keluar aplikasi, lengkap dengan kontrol pemutaran.
- **Mode Jernih Foto (`Setelan > Tampilan & Nuansa`)**: 4 pilihan kualitas decode gambar dengan perlindungan anti-kehabisan memori (anti-OOM):

| Mode Kualitas | Batas Resolusi Maksimal | Cocok Untuk |
| :--- | :--- | :--- |
| **Hemat RAM & Kuota** | 1280 px | Perangkat RAM kecil & menghemat kuota internet cloud |
| **Mode Standar** | 2048 px | Keseimbangan antara kecepatan buka foto dan ketajaman layar |
| **Mode Jernih (HD)** | 4096 px (4K) | Zoom foto sangat tajam dan detail tinggi tanpa lag |
| **Original (Asli)** | Penuh sesuai berkas asli | Inspeksi detail asli (tetap dibatasi aman sesuai kapabilitas GPU) |

### Quick Share Cerdas (Penerima Bagikan Sistem)
- Aplikasi muncul di menu **Bagikan (Share)** Android sebagai target *Quick NexoraCloud Share* (ikonnya otomatis mengikuti ikon aplikasi yang sedang aktif agar tidak memunculkan entri ganda).
- **Klasifikasi Otomatis**: Mengenali apakah kiriman berupa foto, video, dokumen, tautan, atau **cuplikan kode/teks** (misalnya Kotlin, Java, JSON, HTML, catatan teks) dan otomatis menyusun nama serta ekstensi file yang tepat sebelum diunggah ke cloud tujuan.
- **Pelindung Arsip Tersamar (*Disguised Archive Guard*)**: Mendeteksi file yang berekstensi palsu atau disamarkan sebelum disimpan/dikirim.

---

## 9. Mode Performa & Pengaturan Sakelar Fitur

Seluruh efek visual dan proses latar berat dapat diatur secara fleksibel melalui **Setelan > Mode Performa**—tanpa menghapus satu pun fitur aplikasi.

### Deteksi Otomatis & 4 Preset + Kustom
Saat aplikasi pertama kali dibuka, sistem mendeteksi total RAM perangkat, status *low-RAM device*, versi Android, dan jumlah inti CPU untuk langsung memilihkan preset paling optimal.

| Preset | Target Perangkat | Ringkasan Perilaku |
| :--- | :--- | :--- |
| **Lite** | HP spek rendah / RAM 2–3 GB | Mematikan latar animasi, efek kaca/blur, transisi, stagger, spring, animasi warna tema, fade thumbnail, dan menurunkan resolusi thumbnail grid serta sensor latar |
| **Standar** | HP kelas menengah / penggunaan harian | Tampilan kaca bersih dengan transisi seimbang, tanpa latar animasi atau blur berat |
| **Ekstra** | HP RAM lega (6 GB+) | Efek visual halus, animasi warna tema, thumbnail HD, dan efek Cosmic Orbit lebih kaya dengan tetap hemat daya |
| **Premium** | Perangkat flagship | Seluruh efek penuh: latar cair beranimasi, blur latar belakang (Android 12+), stagger, spring, orbit 60 FPS penuh |
| **Kustom** | Semua perangkat | Aktif otomatis ketika salah satu dari 14 sakelar manual diubah |

### 14 Sakelar Manual (Switch Kustom)
1. **Kelompok Visual**: Latar cair beranimasi; Kilau, tepi gradien & bayangan kaca; Efek blur latar belakang (Android 12+).
2. **Kelompok Animasi**: Transisi layar & dialog halus; Animasi muncul berurutan (*stagger*); Efek tekan membal & spring navigasi; Animasi warna saat ganti tema; Fade-in & skala thumbnail.
3. **Kelompok Media**: Resolusi thumbnail grid tinggi; Filter skala gambar tinggi (`FilterQuality.High`); Inspeksi Magic Bytes saat scroll.
4. **Kelompok Proses Latar & Fitur Berat**: Indeks pintar galeri otomatis (AI); Efek penuh Cosmic Storage Orbit; Sensor akselerometer Flip-to-Lock.

### 10 Sakelar Fitur Global (`Setelan > Perilaku & Sakelar Fitur`)
Pengguna juga dapat mengaktifkan/mematikan modul inti secara terpisah: transfer latar anti-kill, tombol kontrol di notifikasi transfer, auto-retry HTTP, auto-refresh OAuth, banner optimasi baterai, monitor RAM Debug, Mini RAM HUD mengambang, animasi kaca halus, tombol debug mengambang, serta pengindeksan Smart Gallery AI.

> **Optimasi Permanen:** Cache pengaturan terpusat, *memoization* format tanggal/jam di grid, batas ukuran cache adaptif, dan *lazy loading* selalu aktif di seluruh preset (termasuk Premium) sehingga aplikasi tetap ringan.

---

## 10. Tampilan Glass UI, Identitas Aplikasi & Debug Center

### 8 Paket Tema Glass UI (`Setelan > Tampilan & Nuansa`)
Seluruh tema mendukung mode **Ikuti Sistem**, **Terang**, dan **Gelap**:
1. **Liquid Glass** — Kaca perak berkilau (default)
2. **Google Foto** — Bersih, putih, lavender
3. **Material 3** — Warna dinamis ala Android
4. **Aurora** — Hijau-ungu langit utara
5. **Sakura** — Pink lembut & hangat
6. **Midnight OLED** — Hitam pekat hemat baterai
7. **Forest** — Hijau zamrud tenang
8. **Sunset** — Jingga senja menyala

### Kustomisasi Identitas Aplikasi (16 Kombinasi Launcher)
Di menu **Setelan > Tampilan & Nuansa > Ikon & Nama Aplikasi**, pengguna dapat mengganti ikon dan nama aplikasi di layar utama HP tanpa menginstal ulang:
- **4 Pilihan Ikon**: *Lavender Default*, *Dark Cosmic*, *Neon Aurora*, dan *Minimalis Putih* (tersedia juga opsi sinkronisasi otomatis ikon dengan tema).
- **4 Preset Nama Launcher**: *Nexora Cloud*, *Nexora*, *Cloud Vault*, dan *Galeri Awan* (membentuk **16 `activity-alias`** launcher, hanya 1 yang aktif pada satu waktu).
- **Judul & Tagline Dalam Aplikasi**: Dapat dikustomisasi bebas hingga 30 karakter (nama) dan 48 karakter (tagline).
- **Pintasan Layar Utama (*App Shortcuts*)**: Tahan ikon aplikasi di launcher untuk melompat cepat ke **Scan Sinkronisasi**, **Cari di Cloud**, atau **Antrean Transfer**.

### Debug & Diagnostik Center (`Setelan > Debug & Diagnostik Center`)
- **Pemantau RAM Real-Time & Mini RAM HUD**: Menampilkan Java Heap, Native PSS, memori sistem tersedia, dan tombol *Force GC*, serta HUD melayang opsional yang bisa digeser di layar.
- **Log Terkategori & Crash Capture**: Filter log berdasarkan kategori **HTTP**, **Auth**, **TDLib**, **Aman**, **Transfer**, **Sistem**, dan **Crash** beserta tombol salin/ekspor laporan diagnostik.
- **Tokeninfo Live & Info Penandatanganan APK**: Memeriksa validitas token OAuth secara langsung dan menampilkan hash **SHA-1 / SHA-256** penandatanganan APK untuk memudahkan konfigurasi Google Cloud Console.
- **Tentang Aplikasi (`Setelan > Tentang`)**: Kartu profil pengembang **GANDZAR** bergaya *frosted glass*, informasi versi native (`v30.0.0`), dan ringkasan izin aplikasi.
