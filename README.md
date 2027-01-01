# xCloud Suite — Blood + Android APK Scaffold

Folder ini adalah **kerangka proyek siap build** (bukan file `.apk` jadi) karena sandbox tempat proyek ini dibuat tidak memiliki compiler `blood`, `clang`, `wasm-ld`, `javac`, `gradle`, maupun Android SDK.

## Arsitektur Hybrid
1. **`blood_core/`** — Modul komputasi berat berbahasa **Blood** (pre-alpha):
   - `telemetry.blood`: ring-buffer FPS/RTT/Jitter & klasifikasi stabilitas (`Siaga`, `Stabil`, `Goyang`, `Lag`).
   - `sdp_engine.blood`: kalkulasi lantai bitrate minimum/start/max SDP (`1440p` / `1080p` / `720p`) dan batas fps.
   - `audio_dsp.blood`: parameter *compressor* + *makeup gain* untuk mode `Normal`, `Mode Malam`, dan `Boost +30%`.
2. **`android/`** — Wrapper WebView Android (Kotlin) yang memuat `https://www.xbox.com/play` secara fullscreen dengan akselerasi hardware GPU dan siap disambungkan ke ekstensi/overlay v5.2.0 (`controller/` & `xcloud/`).
3. **`.github/workflows/build-apk.yml`** — Pipeline GitHub Actions untuk membangun `.apk` debug secara otomatis di runner Linux.

## Catatan Penting
- Bahasa **Blood** (`anomalyco/blood`, v0.0.26) masih **early pre-alpha** — sintaks stdlib/FFI bisa berubah antar rilis. File `.blood` di sini adalah *starter blueprint* yang mungkin perlu penyesuaian kecil saat dijalankan dengan `blood check`.
- Di Android, WebView tetap menjalankan JavaScript untuk DOM/WebRTC (`RTCPeerConnection`), jadi modul Blood berperan sebagai mesin compute (`.wasm` via `wasm-ld` atau library native).

## Cara Build APK di GitHub Actions
1. Buat repository GitHub baru dan push seluruh isi folder ini.
2. Buka tab **Actions** → pilih **Build xCloud Suite APK** → **Run workflow**.
3. Unduh artifact `xcloud-suite-debug-apk` setelah selesai.
