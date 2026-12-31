cmake_minimum_required(VERSION 3.22.1)
project(ophonelive C)

# RNNoise v0.1.1 (lisensi BSD, lihat rnnoise/COPYING): peredam bising mikrofon.
file(GLOB RNNOISE rnnoise/*.c)
add_library(ophone_denoise SHARED denoise_jni.c ${RNNOISE})
target_include_directories(ophone_denoise PRIVATE rnnoise)
target_compile_options(ophone_denoise PRIVATE -O3 -fvisibility=hidden -w)
target_link_libraries(ophone_denoise m)
# Halaman memori 16 KB (Android 15+).
target_link_options(ophone_denoise PRIVATE -Wl,-z,max-page-size=16384)

# Input dan output NDI: memanggil libndi.so langsung.
add_library(ophone_ndi SHARED ndi_jni.c)
target_compile_options(ophone_ndi PRIVATE -O3 -Wall)
target_link_libraries(ophone_ndi android dl)
target_link_options(ophone_ndi PRIVATE -Wl,-z,max-page-size=16384)

# Input RTMP: librtmp (LGPL 2.1, lihat licenses/librtmp-NOTICE.txt). Pustaka jadinya di Maven belum mendukung halaman 16 KB.
file(GLOB RTMP rtmp/*.c)
add_library(rtmp-jni SHARED ${RTMP})
target_include_directories(rtmp-jni PRIVATE rtmp)
target_compile_definitions(rtmp-jni PRIVATE NO_CRYPTO)
target_compile_options(rtmp-jni PRIVATE -O2 -w)
target_link_libraries(rtmp-jni log)
target_link_options(rtmp-jni PRIVATE -Wl,-z,max-page-size=16384)
