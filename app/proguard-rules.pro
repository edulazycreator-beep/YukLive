# Aturan R8 khusus YukLive.
# Compose, Hilt, dan AndroidX sudah membawa consumer rules sendiri.
# Aturan untuk RootEncoder, UVC, dan Vosk ditambahkan di tahap berikutnya.

# Pertahankan nomor baris di stack trace supaya laporan crash mudah dibaca.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# --- Library dengan kode native / JNI: jangan di-obfuscate ---
-keep class com.pedro.** { *; }
-keep class com.serenegiant.** { *; }
-keep class com.herohan.** { *; }
-keep class io.github.thibaultbee.srtdroid.** { *; }
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class io.antmedia.rtmp_client.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**
-dontwarn org.vosk.**
# Dipanggil dari JavaScript: suara halaman web, pengubah slide, dan OPLCall
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Peredam bising AI: nama fungsinya dipanggil dari kode C
-keep class com.yuklive.app.audio.RnNoise { *; }

# Input NDI: nama fungsinya dipanggil dari kode C
-keep class com.yuklive.app.video.ndi.Ndi { *; }
-keep class com.yuklive.app.video.UsbShare { *; }

# ML Kit (hapus latar, ikut wajah) membuat komponennya lewat nama, dan kode C-nya mencari kelas serta fungsi Java-nya
# sendiri. Kalau dirapikan R8, kedua fitur itu gagal dimuat atau menghentikan aplikasi di versi rilis.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
