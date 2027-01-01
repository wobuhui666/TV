cmake_minimum_required(VERSION 3.22.1)
project(mpv_runtime C CXX)

# Keep the original MPVLib/libplayer entry points, including node commands and
# thumbnail support. The two unmodified libmpv builds are loaded by file name.
add_library(mpv SHARED mpv_runtime.c)
target_link_libraries(mpv PRIVATE dl log)
target_compile_options(mpv PRIVATE -Wall -Wextra -Werror)

add_library(dovi_hdr10plus SHARED dovi_hdr10plus.c)
target_link_libraries(dovi_hdr10plus PRIVATE dl)
target_compile_options(dovi_hdr10plus PRIVATE -Wall -Wextra -Werror)

# Use the exact headers and static renderer paired in the pinned Media3 SDK.
# The stream parser separately opens the bundled FongMi FFmpeg by handle.
set(decoder_ffmpeg_main "${MEDIA3_SOURCE_DIR}/libraries/decoder_ffmpeg/src/main")
set(renderer_sdk "${decoder_ffmpeg_main}/renderer-sdk/${ANDROID_ABI}")
add_library(dovi_fel SHARED fel_jni.c fel_stream.c fel_gpu.c)
# libplacebo's numeric formatting uses libc++.
set_target_properties(dovi_fel PROPERTIES LINKER_LANGUAGE CXX C_STANDARD 11)
target_include_directories(dovi_fel SYSTEM PRIVATE
        "${renderer_sdk}/include" "${decoder_ffmpeg_main}/ffmpeg/include")
target_compile_definitions(dovi_fel PRIVATE PL_STATIC)
target_compile_options(dovi_fel PRIVATE -Wall -Wextra -Werror)
target_link_libraries(dovi_fel PRIVATE "${renderer_sdk}/lib/libplacebo.a" android EGL GLESv3 dl log m)
target_link_options(dovi_fel PRIVATE "-Wl,--exclude-libs,libplacebo.a")
