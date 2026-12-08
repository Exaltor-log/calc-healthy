# TV Remote (Bluetooth HID)

HP Android berpura-pura menjadi mouse + keyboard + tombol media Bluetooth, jadi TV yang
mendukung mouse Bluetooth bisa dikendalikan tanpa perlu tahu merk TV-nya.

- Trackpad: geser = kursor, ketuk = klik kiri, 2 jari geser = scroll, 2 jari ketuk = klik kanan
- Tombol: panah, OK, Back, Home, Volume, Mute, Play/Pause
- Kotak ketik untuk mengetik di TV

## Cara pakai
1. Pasang APK, buka aplikasi, izinkan Bluetooth.
2. Tekan **1. Pairing** (HP jadi terlihat 2 menit).
3. Di TV: Pengaturan > Bluetooth > cari perangkat > pilih HP ini.
4. Di aplikasi tekan **2. Sambungkan**, pilih TV.

## Build
```
echo "sdk.dir=/path/ke/android-sdk" > local.properties
gradle assembleDebug     # hasil: app/build/outputs/apk/debug/app-debug.apk
```
Butuh Android 9+ (API 28). Belum diuji di perangkat nyata.
