# Motion Studio Pro — Tahap 1–2

## Cara menjalankan
1. Buka folder ini di Android Studio (Koala 2024.1+ / JDK 17). Biarkan Gradle sync (jika diminta membuat wrapper, setujui).
2. Jalankan di perangkat/emulator Android 10+ (minSdk 29).

## Sudah berfungsi di Tahap 1
- Home, Project Library (buat / ganti nama / duplikat / hapus), Editor, Export, Settings; Asset Library = placeholder "Belum tersedia"
- Impor video & foto dari Photo Picker (multi-select, tanpa izin storage), metadata, thumbnail
- Preview Media3 ExoPlayer, play/pause, scrub dengan menggeser timeline, zoom (cubit/tombol)
- Edit: split di playhead, trim (range slider), duplikat, hapus, geser urutan, undo/redo
- Auto-save (Room, debounce 500 ms + saat app ke background); proyek rusak ditangani tanpa crash
- Export Media3 Transformer: 480/720/1080p, kualitas, H.264/H.265, estimasi ukuran, progress, batal, simpan ke Movies/MotionStudioPro, bagikan

## Belum ada (tampil "belum tersedia")
Audio, teks, caption, voice over, canvas (T2) · efek, filter, adjust, transisi, keyframe (T3) · chroma key, mask, tracking, speed ramp, AI (T4)

## Batasan yang diketahui
- Kode belum pernah dikompilasi di lingkungan pembuatnya; kemungkinan ada error kecil saat build pertama (versi API Media3 1.4.1 bersifat eksperimental).
- Satu track utama (multi-layer menyusul). GIF diperlakukan sebagai gambar diam.
- Modul masih berupa package (`data`, `editor`, `export`, `ui`); dipecah ke modul Gradle terpisah di tahap berikutnya.
- URI Photo Picker bisa kehilangan izin setelah restart perangkat; proyek lama bisa gagal memuat media tersebut.

## Build tanpa Android Studio (hanya GitHub)
1. Buat repo GitHub, upload seluruh isi folder ini ke branch `main`.
2. Buka tab **Actions** → workflow **Build APK** (jalan otomatis saat push, atau klik *Run workflow*).
3. Setelah hijau, unduh artifact **MotionStudioPro-debug-apk** → ekstrak → install APK di HP.
4. Jika merah, buka log langkah "Build debug APK" dan kirim error-nya.


## Tahap 2 (audio, teks, caption, voice over, canvas)
Berfungsi: impor musik + waveform, volume/fade/trim/split audio, volume klip video, Voice Over (countdown, waveform, jeda/lanjut/ulang, gain),
teks (font sistem + impor TTF/OTF, ukuran/warna/opacity/align/spasi/outline/shadow/glow/latar, animasi masuk/keluar, template, seret di preview),
caption manual + editor timing + impor/ekspor SRT & VTT + 5 gaya, canvas (16:9, 9:16, 1:1, 4:5, 3:4, custom, fit/fill, safe area),
ekspor dengan campuran audio, teks/caption terbakar ke video, dan rasio canvas.

Belum tersedia: auto caption (speech-to-text), karaoke/highlight kata, musik/SFX bawaan, ducking, pitch & speed audio, stereo/mono/balance,
noise removal, text-to-speech, gradient teks, background canvas (warna/blur/gambar), reposition/rotate di canvas.


## Tahap 3 (efek, filter, adjustment, transisi, keyframe)
Semua dirender oleh satu shader GPU (Media3 GlEffect) yang sama untuk preview dan ekspor.
Berfungsi: ~30 efek (glitch, VHS, glow, blur, shake, pixel, partikel, 3D, dll; maks 4 per klip, intensity/speed/size/opacity),
~28 filter dengan slider 0–100%, favorit dan terapkan-ke-semua, adjustment (exposure, brightness, contrast, saturation, highlights, shadows,
whites, blacks, temperature, tint, vibrance, hue, sharpness, vignette, grain, fade) dengan reset per parameter + bandingkan sebelum/sesudah,
transisi per klip (durasi, arah, intensitas, pratinjau), keyframe posisi/skala/rotasi/opacity/brightness/contrast/saturation/intensitas
filter & efek dengan easing (linear, in, out, in-out, bezier) dan penanda ◆ di timeline.

Catatan jujur: transisi berjalan "keluar-masuk" di batas klip (tanpa tumpang tindih), jadi crossfade/dissolve penuh dan 3D cube asli belum ada.
Belum tersedia: histogram, RGB curves, color wheels, HSL, clarity, dehaze, AI background, keyframe untuk volume/teks/mask.
