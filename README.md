# Nexora Engine

Logika murni (tanpa UI, tanpa dependensi runtime). Tidak mengubah kode Nexora yang ada.

## Yang harus disediakan aplikasi
1. `StorageAdapter` (src/types.ts) untuk tiap provider. **Belum termasuk di paket ini**: SAF (lokal/SD/OTG), TDLib, Drive, GitHub, WebDAV, FTP.
2. Penyimpanan manifest `BackupRecord` (dari `onRecord`). Telegram tidak punya folder asli, jadi struktur folder hanya bisa dipulihkan dari manifest.
3. Layar pratinjau dan konfirmasi sebelum `runBackup`, `deleteVerified`, `applyAlignments`.

## Contoh
```ts
const ctl = new TaskControl();               // ctl.pause() / ctl.resume() / ctl.abort()
const plan = await previewBackup(adapters, rules, ctl);
const { records, failures } = await runBackup(adapters, plan, ctl, { onRecord: simpan });

const results = await verifyBatch(adapters, records.map(r => ({ local: entryLokal(r), cloud: r.target })), ctl);
await deleteVerified(adapters, results.filter(r => !r.locked), ctl);
```
`abort()` bersifat permanen: buat `TaskControl` baru untuk proses berikutnya.

## Perilaku penting
- Safe Clean mengunduh ulang salinan cloud untuk menghitung SHA-256. Aman, tetapi memakai kuota; jalankan di Wi-Fi.
- Pause berlaku antar-chunk; koneksi panjang bisa timeout saat dijeda, jadi adapter sebaiknya memakai baca per rentang.
- Duplikat identik byte, jadi resolusinya pasti sama. Yang dipertahankan dipilih dari folder utama, nama asli, umur, lalu kedalaman folder.
- Foto yang di-resize atau dikompres ulang (mis. dikirim sebagai "foto" di Telegram) tidak dianggap duplikat dan gagal verifikasi. Unggah sebagai dokumen.
- Setelah `applyAlignments`, perbarui path di manifest.
- Ekstensi tanpa signature hanya diverifikasi lewat ukuran dan hash.

## Tes
`npm install && npm test` (memakai adapter memori, belum diuji terhadap layanan cloud asli).
