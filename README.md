# Jejak

Aplikasi Android pencatat lari: jarak, pace, garis rute di peta, pemandu suara, dan musik. Semua data lari tersimpan di HP, tanpa akun dan tanpa server.

Unduh APK terbaru di halaman [Releases](https://github.com/Glenferdinza/JejakApp/releases). Butuh Android 13 atau lebih baru dan HP dengan GPS.

## Fitur

**Mencatat lari**
- Jarak, waktu, pace kini, rata-rata, dan split per km.
- Jeda otomatis saat berhenti. Waktu berhenti tidak ikut dihitung.
- Pace di layar memakai kecepatan Doppler GPS, jadi angkanya menyusul perubahan dalam sekitar 8 detik.
- Selama GPS belum dapat atau hilang, jarak dihitung dari langkah kaki. Posisinya diperkirakan dari giroskop dan lokasi gabungan (Fused), digambar putus-putus, lalu dibetulkan begitu GPS kembali.
- Tanjakan, turunan, dan grafik ketinggian tiap lari, dihitung di HP.

**GPS**
- Status menghitung satelit yang benar-benar dipakai ("2 dari 4 satelit siap"), lengkap dengan saran kalau sinyal lemah.
- Siapkan GPS: satelit tetap dicari walau layar mati, lalu HP bergetar begitu siap. Bisa dibuka dari pil GPS di tab Lari atau dengan menekan lama ikon aplikasi.
- Kalau ada internet dan data orbit satelit sudah basi, Jejak meminta sistem mengunduhnya supaya posisi pertama keluar lebih cepat.

**Latihan**
- Target jarak, latihan interval, rencana latihan, dan misi mingguan.
- Lawan rekor sendiri, dengan selisih waktu disebut tiap km.
- Pemandu suara, peringatan pace terlalu cepat atau lambat, dan tombol SOS.

**Peta dan musik**
- Peta dasar Indonesia ada di dalam APK. Detail peta diunduh di tempat lari.
- Peta berwarna, atau satu warna lewat Setelan, Peta.
- Tayangan ulang tiap lari dengan kamera miring dari awal sampai akhir, dan bisa dijadikan video.
- Rute bisa dibuat dari lari lama.
- Musik online dari YouTube Music tanpa login: jelajah, cari, album, artis, playlist, radio, antrean, dan lirik yang menyala mengikuti lagu. Lirik Korea, Jepang, dan Mandarin bisa ditampilkan dalam huruf Latin.
- Antrean dan posisi lagu terakhir diingat, dan rekomendasi mengikuti lagu yang sering didengar. Hitungannya di HP.
- Lirik di notifikasi dan widget musik yang ukurannya bisa diatur.
- Satu lagu atau satu playlist penuh bisa diunduh untuk diputar tanpa internet. Playlist buatan sendiri dan favorit ada di Koleksi.
- Katalog terbuka: Audius, Internet Archive, dan Jamendo.
- Volume bisa diatur dari layar lari, pemutar, dan notifikasi musik.
- Widget jarak mingguan dan cadangan data.
- Gambar hasil lari dengan delapan desain, termasuk transparan, berisi rute, angka, dan lagu saat lari. Elemennya bisa digeser dan diubah ukurannya.
- Notifikasi kalau ada versi baru, lalu unduh dan pasang langsung dari aplikasi. Bisa dimatikan di Setelan, Versi aplikasi.

## Privasi

Data lari disimpan di database SQLite di HP. Jejak tidak punya server dan tidak mengirim data lari ke mana pun. Data hanya keluar dari HP kalau kamu sendiri menekan Bagikan, SOS, atau membuat cadangan.

Internet dipakai untuk musik (YouTube Music, katalog terbuka), lirik (LRCLIB), huruf Latin untuk lirik Jepang dan Mandarin (Google Terjemahan), penanda bagian bukan musik kalau dinyalakan (SponsorBlock), detail peta, data ketinggian (AWS), data orbit satelit, dan cek versi baru sekali sehari. Layanan itu melihat alamat IP dan lagu yang diminta, bukan data lari. Lokasi hanya dibaca selama lari atau saat menyiapkan GPS, tidak di latar belakang.

## Membangun dari source

Proyek ini sengaja tanpa Gradle dan tanpa library luar. Semua kode Java ada di `src/`, dan satu skrip `build.sh` menjalankan tes lalu merakit APK.

Yang dibutuhkan:
- Windows dengan Git Bash. `build.sh` membaca lokasi alat dari `%LOCALAPPDATA%`.
- JDK 17 di `%LOCALAPPDATA%\Programs\jdk-17`.
- Android SDK di `%LOCALAPPDATA%\Android\Sdk` dengan build-tools 35.0.0 dan platform android-35.

Di sistem lain, ubah variabel `W`, `BT`, `AJ`, dan `JAVA_HOME` di awal `build.sh`.

```bash
bash build.sh
```

Hasilnya `build/jejak.apk`. Kalau ada tes yang gagal, APK tidak dibuat dan baris yang gagal ditampilkan. Log lengkap tes ada di `build/test.log`.

Nomor versi diatur lewat `CODE` dan `NAME` di `build.sh`. Bisa juga ditimpa sekali jalan: `CODE=15 NAME=1.9 bash build.sh`.

### Kunci tanda tangan

Kalau `keystore/jejak.jks` belum ada, `build.sh` membuat kunci baru. APK yang ditandatangani kunci baru tidak bisa dipasang menimpa APK dari halaman Releases. Pengguna harus menghapus versi lama dulu, dan datanya ikut hilang. Folder `keystore/` tidak ikut di repo ini.

## Tes

Logika yang tidak bergantung pada Android (mesin jarak dan pace, split, jeda otomatis, interval, misi, rute, peta, status satelit) dites di JVM biasa lewat `test/EngineTest.java`. Tes berjalan otomatis setiap `build.sh` dijalankan.

Contoh yang dites:
- Selisih jarak simulasi lari 5 km dengan noise GPS.
- Loncatan GPS dibuang, dan diam lama tidak menambah jarak.
- Pace di layar menyusul perubahan kecepatan dalam 10 detik, dan 90% waktu berada dalam 20 detik/km dari pace asli.
- Pace langsung pas setelah jeda otomatis.

### Simulasi lari di emulator

`tools/sim_lari.py` mengirim GPS palsu (posisi dan kecepatan) ke emulator tiap detik, sambil merekam teks di layar ke `build/sim.tsv`. Skenarionya: berdiri, 6:00/km, 4:30/km, berhenti, lalu 5:30/km.

Skrip ini memakai emulator di port 5580 (`emulator -avd <nama> -port 5580`) dan token konsol di `~/.emulator_console_auth_token`. Pasang APK di emulator, tekan Mulai, lalu jalankan:

```bash
python tools/sim_lari.py
```

## Struktur

| Path | Isi |
|---|---|
| `src/id/jejak/lari/` | Seluruh kode aplikasi |
| `src/.../RunEngine.java` | Jarak, pace, split, dan jeda otomatis dari titik GPS (tanpa kelas Android) |
| `src/.../RunService.java` | Pencatat lari di latar depan: GPS, langkah, suara, notifikasi |
| `src/.../Prep.java` | Siapkan GPS saat layar mati |
| `src/.../Sky.java` | Status satelit dan saran untuk pelari |
| `src/.../MainActivity.java` | Semua layar, dibuat lewat kode tanpa XML layout |
| `src/.../Fly.java` | Tayangan ulang rute: kamera miring dan pembuat video |
| `src/.../Card.java` | Desain gambar untuk dibagikan |
| `src/.../Heading.java` | Arah gerak dari giroskop saat GPS hilang |
| `src/.../Dem.java`, `Climb.java` | Petak ketinggian dan hitungan tanjakan |
| `src/.../Latin.java` | Huruf Korea ke Latin |
| `src/.../Update.java` | Cek versi baru dari `web/rilis.json`, unduh APK dari GitHub, cocokkan SHA-256, lalu pasang |
| `res/` | Ikon, huruf, tema, widget |
| `assets/peta.bin` | Peta dasar Indonesia, dibuat oleh `tools/PetaDasar.java` |
| `test/` | Tes JVM dan petak peta contoh |
| `tools/` | Simulator GPS, perekam layar emulator, dan pembuat resource |
| `web/` | Situs unduhan statis untuk Vercel |

## Situs unduhan

Folder `web/` berisi halaman unduhan statis (HTML, CSS, sedikit JS, tanpa build). Data rilis di halaman (versi, ukuran, link APK, SHA-256, QR) tidak diambil saat halaman dibuka. Data itu dicetak ke `web/index.html` oleh `tools/web_rilis.py`:

- Otomatis: workflow `.github/workflows/web-rilis.yml` jalan setiap rilis diterbitkan atau diedit, mengunduh APK dari rilis terbaru, menghitung SHA-256 sendiri, lalu meng-commit halaman. Vercel membangun ulang dari commit itu.
- Manual dari APK lokal: `python tools/web_rilis.py --apk Jejak-1.9.2.apk --tag v1.9.2 --date 2026-12-24` (butuh `pip install segno`).

Di Vercel, buat project dari repo ini dengan **Root Directory** `web` dan Framework Preset **Other**. `web/vercel.json` melewati build kalau isi `web/` tidak berubah.

## Kredit

- Data peta © kontributor [OpenStreetMap](https://www.openstreetmap.org/copyright), petak dari OpenMapTiles dan OpenFreeMap.
- Ketinggian dari [Terrain Tiles](https://registry.opendata.aws/terrain-tiles) (Mapzen, AWS Open Data). Data SRTM dan GMTED2010 dari USGS, ETOPO1 dari NOAA.
- Huruf IBM Plex, lisensi SIL Open Font License (`licenses/IBM-Plex-OFL.txt`).
- Klien YouTube Music (`YtMusic.java`, `YtCache.java`) dan efek lirik (`SungText.java`) ditulis ulang di Java dari [ytm-rs](https://github.com/grapedjuice/ytm-rs), GPL-3.0. Jejak tidak berafiliasi dengan YouTube atau Google. Jalurnya tidak resmi dan bisa berhenti bekerja kapan saja.
- Musik dari Audius, Internet Archive, dan Jamendo mengikuti lisensi masing-masing lagu. Hak cipta lagu di YouTube Music tetap milik pemegang haknya.
- Lirik dari LRCLIB. Penanda bagian bukan musik dari [SponsorBlock](https://sponsor.ajay.app/).

## Lisensi

Hak cipta (C) 2026 Glenferdinza.

Kode Jejak dirilis di bawah [GNU General Public License versi 3](LICENSE) (GPL-3.0-only) sejak 1.9.2, karena memuat turunan ytm-rs. Versi 1.8.3 dan sebelumnya tetap GPL-3.0-or-later. Kamu boleh memakai, mengubah, dan menyebarkan ulang kodenya. Kalau versi ubahanmu disebarkan, kodenya juga harus dibuka dengan lisensi yang sama.

Lisensi ini hanya mencakup kode. Data peta mengikuti lisensi ODbL dari OpenStreetMap, dan huruf IBM Plex mengikuti SIL Open Font License.
