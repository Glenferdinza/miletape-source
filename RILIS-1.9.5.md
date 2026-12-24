Tag: v1.9.5
Judul rilis: Jejak 1.9.5: grafik ketinggian dan rute yang tetap berlanjut saat GPS hilang
File lampiran: Jejak-1.9.5.apk

---- tempel mulai baris di bawah ini ke kolom deskripsi ----

Jejak adalah aplikasi pencatat lari untuk Android: jarak, pace, garis rute di peta, pemandu suara, dan musik, dengan semua data lari tersimpan di HP sendiri tanpa akun.

## Yang baru sejak 1.9.4

**Ketinggian rute**
- Total tanjakan, turunan, titik tertinggi, dan grafik ketinggian di tiap riwayat lari, termasuk lari lama.
- Dihitung di HP. Datanya sekitar 35 KB per daerah dan cukup diunduh sekali. Bisa dimatikan di Setelan, Peta.
- File GPX memakai ketinggian ini kalau datanya sudah ada di HP, karena ketinggian dari GPS sering meleset.

**Saat GPS hilang**
- Di terowongan atau di antara gedung tinggi, garis rute tetap berlanjut. Arahnya dari giroskop, jaraknya dari langkah, dan posisinya dibetulkan lokasi gabungan (Wi-Fi dan menara seluler) kalau ada.
- Bagian perkiraan digambar putus-putus. Begitu GPS kembali, garisnya disesuaikan supaya bertemu di posisi yang benar.
- Jarak perkiraan tetap tidak dihitung sebagai rekor.

Kalau kamu memakai 1.9.3 atau 1.9.4, versi ini bisa dipasang langsung dari Setelan, Versi aplikasi.

## Fitur utama
- Jarak, waktu, pace kini, rata-rata, dan split per km, dengan jeda otomatis saat berhenti.
- Tanjakan dan grafik ketinggian tiap lari.
- Peta dasar Indonesia sudah ada di dalam APK. Detail peta diunduh di tempat lari.
- Jarak tetap dihitung dari langkah kaki selama GPS belum dapat.
- Target jarak, latihan interval, rencana latihan, misi mingguan, dan lawan rekor sendiri.
- Pemandu suara tiap km dan tombol SOS.
- Musik dari YouTube Music dan katalog terbuka (Audius, Internet Archive, Jamendo), unduhan untuk diputar offline, dan lirik.
- Widget jarak mingguan dan widget musik, cadangan data, dan bagikan hasil lari.

## Pemasangan
- Butuh Android 13 atau lebih baru dan HP dengan GPS.
- Unduh `Jejak-1.9.5.apk`, buka, lalu izinkan pemasangan dari sumber ini.
- Kalau sudah memasang versi Jejak sebelumnya dari halaman ini, versi baru langsung menimpa tanpa menghapus data.
- Pertama kali dipakai, GPS bisa butuh beberapa menit di langit terbuka. Pakai Siapkan GPS atau nyalakan internet sebentar supaya lebih cepat.

## Izin yang diminta
- Lokasi: mencatat rute. Dipakai hanya selama lari atau saat menyiapkan GPS, tidak di latar belakang.
- Aktivitas fisik: menghitung langkah.
- Notifikasi: menampilkan lari yang sedang berjalan.
- Internet: musik (YouTube Music dan katalog terbuka), lirik (LRCLIB), huruf Latin untuk lirik Jepang dan Mandarin (Google Terjemahan), penanda bagian bukan musik kalau dinyalakan (SponsorBlock), detail peta, data ketinggian (AWS), data orbit satelit, dan cek versi baru. Data lari tidak dikirim ke server mana pun. Data hanya keluar dari HP kalau kamu sendiri menekan Bagikan atau SOS.
- Memasang aplikasi: dipakai hanya untuk memperbarui Jejak, dan baru aktif kalau kamu izinkan.
- Tampil di atas aplikasi lain: panel kecil lari saat membuka aplikasi lain.

## Verifikasi file
SHA-256 `Jejak-1.9.5.apk`:
```
a7edc5c4680a902ac4f14f60eec7eac80f151b3a0f7fe3f2f4865fb52d7634df
```
Sidik jari sertifikat penanda tangan (SHA-256):
```
57c8e321a440932720ea9cc17b50d39d20a53d9fdc6dd2e8eb57eeed55970505
```
Cek checksum di Windows: `certutil -hashfile Jejak-1.9.5.apk SHA256`. Di Linux atau macOS: `sha256sum Jejak-1.9.5.apk`.

Kode sumber: https://github.com/Glenferdinza/JejakApp (GPL-3.0-only).

Bagian YouTube Music diturunkan dari [ytm-rs](https://github.com/grapedjuice/ytm-rs) (GPL-3.0).

Peta © OpenStreetMap contributors, OpenMapTiles, OpenFreeMap. Ketinggian dari Terrain Tiles (Mapzen, AWS), data SRTM dan GMTED2010 dari USGS, ETOPO1 dari NOAA. Huruf IBM Plex (SIL Open Font License).
