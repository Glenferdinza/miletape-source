Tag: v1.9.5
Judul rilis: Miletape 1.9.5: nama baru, lirik berjalan, tayangan ulang rute, dan grafik ketinggian
File lampiran: Miletape-1.9.5.apk

---- tempel mulai baris di bawah ini ke kolom deskripsi ----

Miletape adalah aplikasi pencatat lari untuk Android: jarak, pace, garis rute di peta, pemandu suara, dan musik, dengan semua data lari tersimpan di HP sendiri tanpa akun.

## Yang baru sejak 1.9.3

**Nama baru: Miletape**
- Jejak sekarang bernama Miletape. Aplikasinya sama, dan riwayat lari serta pengaturan tetap ada setelah diperbarui.

**Ketinggian rute**
- Total tanjakan, turunan, titik tertinggi, dan grafik ketinggian di tiap riwayat lari, termasuk lari lama.
- Dihitung di HP. Datanya sekitar 35 KB per daerah dan cukup diunduh sekali. Bisa dimatikan di Setelan, Peta.
- File GPX memakai ketinggian ini kalau datanya sudah ada di HP, karena ketinggian dari GPS sering meleset.

**Saat GPS hilang**
- Di terowongan atau di antara gedung tinggi, garis rute tetap berlanjut. Arahnya dari giroskop, jaraknya dari langkah, dan posisinya dibetulkan lokasi gabungan (Wi-Fi dan menara seluler) kalau ada.
- Bagian perkiraan digambar putus-putus. Begitu GPS kembali, garisnya disesuaikan supaya bertemu di posisi yang benar.
- Jarak perkiraan tetap tidak dihitung sebagai rekor.

**Peta berwarna dan tayangan ulang rute**
- Air biru, taman hijau, dan jalan besar berwarna hangat. Bisa dikembalikan ke satu warna di Setelan, Peta.
- Setelah lari, rutenya diputar dari awal sampai akhir dengan kamera miring, lengkap dengan jarak, waktu, dan pace. Bisa dibuka lagi dari tiap riwayat lewat Putar ulang rute.
- Jadikan video untuk dibagikan atau disimpan. Video memperlihatkan peta asli, jadi hati-hati kalau mulai dari rumah.

**Musik yang mengingat**
- Lagu, antrean, dan posisi terakhir tetap ada setelah aplikasi ditutup dari layar aplikasi terkini. Tinggal tekan putar.
- Bagian Untukmu dan putar otomatis mengikuti lagu yang sering kamu dengar. Hitungannya di HP dan bisa dimatikan di Setelan, Musik.
- Bagian bukan musik tidak lagi dilewati otomatis, jadi lagu tidak melompat. Bisa dinyalakan lagi di Setelan, Musik.

**Lirik**
- Yang sudah dan sedang dinyanyikan terang, yang belum pudar.
- Tombol Lirik di pemutar menggantikan sampul, dan tombol yang sama mengembalikannya.
- Lirik Korea, Jepang, dan Mandarin tampil dalam huruf Latin.
- Tombol lirik di notifikasi musik mengganti judul lagu dengan baris yang sedang dinyanyikan.

**Widget musik**
- Sampul, tombol putar, dan lirik di layar utama. Ukurannya bisa diubah, dan isinya menyesuaikan.
- Pasang dari Setelan, Musik, Pasang widget musik.

**Bagikan lari**
- Delapan desain: Malam, Transparan, Transparan gelap, Foto, Album, Struk, Kuning, dan Siang.
- Lagu yang diputar saat lari ikut tampil, mulai dari lari pertama setelah versi ini terpasang.
- Geser dan cubit elemennya untuk mengatur tata letak, sembunyikan yang tidak perlu, lalu bagikan, simpan, atau salin.

**Lainnya**
- Pengatur volume lebih ringkas dan ada di kiri, terjangkau ibu jari kiri.

Kalau kamu memakai 1.9.3, versi ini bisa dipasang langsung dari Setelan, Versi aplikasi.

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
- Unduh `Miletape-1.9.5.apk`, buka, lalu izinkan pemasangan dari sumber ini.
- Kalau sudah memasang versi Jejak sebelumnya dari halaman ini, versi baru langsung menimpa tanpa menghapus data.
- Pertama kali dipakai, GPS bisa butuh beberapa menit di langit terbuka. Pakai Siapkan GPS atau nyalakan internet sebentar supaya lebih cepat.

## Izin yang diminta
- Lokasi: mencatat rute. Dipakai hanya selama lari atau saat menyiapkan GPS, tidak di latar belakang.
- Aktivitas fisik: menghitung langkah.
- Notifikasi: menampilkan lari yang sedang berjalan.
- Internet: musik (YouTube Music dan katalog terbuka), lirik (LRCLIB), huruf Latin untuk lirik Jepang dan Mandarin (Google Terjemahan), penanda bagian bukan musik kalau dinyalakan (SponsorBlock), detail peta, data ketinggian (AWS), data orbit satelit, dan cek versi baru. Data lari tidak dikirim ke server mana pun. Data hanya keluar dari HP kalau kamu sendiri menekan Bagikan atau SOS.
- Memasang aplikasi: dipakai hanya untuk memperbarui Miletape, dan baru aktif kalau kamu izinkan.
- Tampil di atas aplikasi lain: panel kecil lari saat membuka aplikasi lain.

## Verifikasi file
SHA-256 `Miletape-1.9.5.apk`:
```
009901f624c394b0e27ff2f7860043cebb48b49849f84324c62ffb8a801031cb
```
Sidik jari sertifikat penanda tangan (SHA-256):
```
57c8e321a440932720ea9cc17b50d39d20a53d9fdc6dd2e8eb57eeed55970505
```
Cek checksum di Windows: `certutil -hashfile Miletape-1.9.5.apk SHA256`. Di Linux atau macOS: `sha256sum Miletape-1.9.5.apk`.

Kode sumber: https://github.com/Glenferdinza/miletape-source (GPL-3.0-only).

Bagian YouTube Music diturunkan dari [ytm-rs](https://github.com/grapedjuice/ytm-rs) (GPL-3.0).

Peta © OpenStreetMap contributors, OpenMapTiles, OpenFreeMap. Ketinggian dari Terrain Tiles (Mapzen, AWS), data SRTM dan GMTED2010 dari USGS, ETOPO1 dari NOAA. Huruf IBM Plex (SIL Open Font License).
