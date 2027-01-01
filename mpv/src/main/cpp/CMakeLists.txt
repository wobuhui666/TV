cmake_minimum_required(VERSION 3.22.1)
project(mpv_runtime C)

# Keep the original MPVLib/libplayer entry points, including node commands and
# thumbnail support. The two unmodified libmpv builds are loaded by file name.
add_library(mpv SHARED mpv_runtime.c)
target_link_libraries(mpv PRIVATE dl log)
target_compile_options(mpv PRIVATE -Wall -Wextra -Werror)
