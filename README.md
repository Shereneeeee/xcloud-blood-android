# xCloud Suite Blood (`v8.0.0-beta23`)

Native Android Xbox Cloud Gaming client (Kotlin + WebRTC SDK `150.7871.10`) dengan paritas fitur penuh dari build WebView sebelumnya.

## Fitur Utama
- **Native WebRTC Streaming (`XboxStreamClient.kt`)**: Pipeline GSSV v5 penuh, H.264/VP9/AV1, `1080p`/`1440p` @ 60fps, audio `USAGE_MEDIA` (`STREAM_MUSIC`).
- **Spoof Tizen HQ Nyata (`StreamSettings.kt`)**: Header `X-MS-Device-Info` (`Samsung` / `SMART-TV-2022` / `firmwareVersion: 2020` / `os.name: tizen`), `settings.osName`, `User-Agent`, `X-Forwarded-For` region bypass, dan SDP bitrate tuning (`8–25 Mbps`).
- **Auto-Refresh Token Otomatis (`XboxAuthManager.kt`)**: Memperbarui OAuth & `TRANSFER_TOKEN` secara silent saat terjadi `MsaVeto` / token kedaluwarsa lalu melanjutkan game otomatis.
- **Full Native Multi-Touch Controller (`NativeTouchControllerView.kt`)**: Dual analog stick, **Dynamic Analog Mode**, **Drag-and-Drop Edit Posisi Layout** (tersimpan permanen), D-pad bebas tumpang tindih, `A/B/X/Y`, `LB/RB/LT/RT`, `L3/R3`, `VIEW/XBOX/MENU`, haptic, dan heartbeat `33 ms (~30 Hz)`.
- **Panel In-Stream 3 Tab (`InStreamControlPanel.kt`)**: Dibuka via tombol **Back** bawaan HP (tanpa tombol panel mengambang) — tab `STREAM & VIDEO`, `KONTROL SENTUH`, dan `SISTEM & KELUAR`.
- **Rasio Layar Presisi**: `FIT` (`16:9` asli tanpa crop), `FILL` (zoom penuh), dan `TRUE STRETCH` (`scaleX/scaleY` penuh tanpa crop).
- **Animasi Fluid Partikel (`FluidAuroraView` + `GameLaunchFluidOverlay`)**: Partikel background asli di Beranda berkumpul mulus ke tengah membentuk ring loading dengan status proses live.
- **Beranda Search & Kategori (`NativeShellStage.kt`)**: Search bar langsung, baris kategori teratur (Gratis, Populer, Aksi, RPG, Olahraga, Lainnya), dan **Card Developer GitHub Realtime** (`github.com/Shereneeeee`).

## Build
APK debug (`arm64-v8a`, `zipalign`, signed `v1+v2+v3` dengan keystore tetap) otomatis dibangun lewat **GitHub Actions** dan dirilis ke tag `latest` (`app-debug.apk`).
