# LimFunk TV (Android TV / STB) — v1.0.1

Aplikasi pemutar IPTV dasar untuk **Android TV / STB** dengan tampilan *single-activity* bergaya **Aura TV** (layar penuh + *drawer* kategori & saluran di sisi kiri) serta pembaca playlist **#EXTM3U** berbasis `OkHttp` + `DoH` + *streaming parser* (pola arsitektur standar seperti OTT Navigator).

## Fitur v1.0 (Basic)
- Pemutar layar penuh **Media3 / ExoPlayer** (HLS `.m3u8`, DASH `.mpd`, progressive) dengan `OkHttpDataSource`.
- **Drawer Daftar Saluran Dual-Pane** di kiri (Kategori di kiri, daftar saluran + logo + nomor di kanan).
- Navigasi remote TV (**D-Pad**):
  - `OK` / `Enter` / `Kiri` / `Menu`: Buka daftar saluran
  - `Atas` / `Bawah` atau `CH+` / `CH-`: Ganti saluran
  - `Kanan`: Tampilkan info OSD saluran
  - `Play/Pause`: Jeda / lanjutkan siaran
  - `Kembali`: Tutup drawer/OSD, tekan 2× untuk keluar
- **Cache lokal atomik** (`cached_playlist.m3u.tmp` → `cached_playlist.m3u`) dan mengingat saluran terakhir yang ditonton.
- **DNS-over-HTTPS (DoH) fallback** otomatis (`cloudflare-dns.com` & `dns.google`).
- Ikon aplikasi (`mdpi`–`xxxhdpi`) dan banner **Android TV Leanback** (`1280×720`) menggunakan logo LimFunk TV.
- Tanpa SDK iklan, analitik, atau pelacak pihak ketiga.

## Konfigurasi Playlist Statis
Secara bawaan, aplikasi memuat playlist lokal bersih berisi siaran TV publik/FTA Indonesia & radio streaming (tanpa DRM, tanpa token akun, tanpa kanal berbayar) dari [`app/src/main/assets/playlist_fta.m3u`](app/src/main/assets/playlist_fta.m3u).

Jika Anda ingin menghubungkan aplikasi ke 1 URL `#EXTM3U` statis jarak jauh milik Anda sendiri (yang sah dan tidak dapat diganti dari UI), isi nilai `STATIC_PLAYLIST_URL` di [`app/build.gradle.kts`](app/build.gradle.kts) lalu *build* ulang APK:

```kotlin
buildConfigField("String", "STATIC_PLAYLIST_URL", "\"https://contoh-domain-anda.com/playlist.m3u\"")
```

> **Catatan**: Aplikasi menggunakan `OkHttp` standar (`followRedirects`, `followSslRedirects`, kompresi `gzip`, DoH fallback) dengan identitas `User-Agent` asli `LimFunkTV/1.0 (Android TV)`. Aplikasi **tidak** menyertakan pembacaan kunci DRM (`ClearKey`/`Widevine` `license_key`), *proxy* lisensi pihak ketiga, penyisipan token sesi bocor, maupun *bypass* Cloudflare/CAPTCHA.

## Cara Upload ke GitHub & Build APK Otomatis

### Opsi 1 — GitHub Actions (Tanpa Instal Android Studio)
1. Buat repository baru di GitHub (disarankan **Private** jika proyek pribadi), tanpa mencentang *README/.gitignore*.
2. Jalankan perintah berikut di dalam folder `d:\GPS_TV`:
   ```bash
   git init
   git add .
   git commit -m "LimFunk TV v1.0.1"
   git branch -M main
   git remote add origin https://github.com/USERNAME/NAMA-REPO.git
   git push -u origin main
   ```
   *(Pastikan file tersembunyi `.github/workflows/build-apk.yml` dan `.gitignore` ikut terunggah.)*
3. Buka tab **Actions** di repository GitHub Anda → tunggu workflow **Build LimFunk TV APK** selesai (biasanya 2–5 menit).
4. Klik run yang hijau lalu unduh **`LimFunk-TV-debug-apk`** di bagian **Artifacts** (ekstrak `.zip`-nya untuk mendapatkan `app-debug.apk`).

### Opsi 2 — Lokal dengan Android Studio
1. Pastikan **JDK 17** dan **Android SDK 34** terpasang.
2. Buka folder `d:\GPS_TV` di **Android Studio** (biarkan Gradle Sync mengunduh dependensi).
3. Jalankan **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. Hasil APK berada di `app/build/outputs/apk/debug/app-debug.apk`.

## Membuat Keystore Sendiri (untuk SHA-1 / SHA-256 & Rilis)
Untuk merilis APK versi *release* dengan tanda tangan milik Anda sendiri, jalankan di terminal lokal:

```bash
keytool -genkeypair -v -keystore limfunk-tv-release.jks -alias limfunktv -keyalg RSA -keysize 2048 -validity 10000
```

Simpan file `.jks` dan kata sandinya di tempat aman (**jangan** diunggah ke Git atau dibagikan di chat). Untuk melihat SHA-1 / SHA-256 publik sertifikat:

```bash
keytool -list -v -keystore limfunk-tv-release.jks -alias limfunktv
```
