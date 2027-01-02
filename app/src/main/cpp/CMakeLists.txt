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

# Input NDI: memanggil libndi.so langsung.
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

# Capture card USB: libuvc dari UVCAndroid 1.0.13 (BSD, lihat uvc/LICENSE.txt) dengan pembagian jatah jalur USB
# (uvc/src/budget.c dan uvc_stream_start di uvc/src/stream.c). Menggantikan libuvc.so bawaan AAR-nya; pustaka lain dari
# AAR tetap dipakai. Struct di libuvc_internal.h dipakai bersama libUVCCamera.so, jadi jangan diubah.
file(GLOB UVC uvc/src/*.c)
add_library(uvc SHARED ${UVC})
target_include_directories(uvc PRIVATE uvc/include uvc/include/libuvc uvc/include/jpeg)
target_compile_definitions(uvc PRIVATE ANDROID_NDK LOG_NDEBUG)
target_compile_options(uvc PRIVATE -O2 -w)
# libusb dan libjpeg-turbo ada di AAR. Untuk menautkan cukup pustaka kosong bernama sama yang dibuat di sini; isinya
# ditemukan saat dijalankan.
file(MAKE_DIRECTORY ${CMAKE_CURRENT_BINARY_DIR}/stub)
foreach (lib usb1.0 jpeg-turbo212)
    set(stub ${CMAKE_CURRENT_BINARY_DIR}/stub/lib${lib}.so)
    execute_process(COMMAND ${CMAKE_C_COMPILER} --target=${CMAKE_C_COMPILER_TARGET} -shared -nostdlib -w
            -Wl,-soname,lib${lib}.so -o ${stub} ${CMAKE_CURRENT_SOURCE_DIR}/uvc/stub/${lib}.c RESULT_VARIABLE failed)
    if (failed)
        message(FATAL_ERROR "stub ${lib}: ${failed}")
    endif ()
    # Lewat -L dan -l, bukan alamat filenya: pustaka yang ditautkan dengan alamat ikut dimasukkan Gradle ke APK dan
    # menggantikan yang asli (build 116 crash karena ini).
    target_link_options(uvc PRIVATE -L${CMAKE_CURRENT_BINARY_DIR}/stub)
    target_link_libraries(uvc -l${lib})
endforeach ()
target_link_libraries(uvc log)
target_link_options(uvc PRIVATE -Wl,-z,max-page-size=16384)
