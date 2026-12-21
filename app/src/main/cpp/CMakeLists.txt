cmake_minimum_required(VERSION 3.22.1)
project(autospace_espeak_hindi LANGUAGES C CXX)

# eSpeak-NG is GPL-3.0-or-later. The upstream source is checked out by CI.
set(USE_ASYNC OFF CACHE BOOL "" FORCE)
set(USE_MBROLA OFF CACHE BOOL "" FORCE)
set(USE_LIBSONIC OFF CACHE BOOL "" FORCE)
set(USE_LIBPCAUDIO OFF CACHE BOOL "" FORCE)
set(ENABLE_TESTS OFF CACHE BOOL "" FORCE)
set(BUILD_TESTING OFF CACHE BOOL "" FORCE)

# The complete Hindi eSpeak data is generated on the Linux host in CI and
# packaged as an app asset. Do not build/run eSpeak's CLI data compiler with
# the Android cross-compiler: that executable cannot run on the Linux host.
add_subdirectory(espeak-ng espeak-ng-build)
set_property(TARGET espeak-ng-bin PROPERTY EXCLUDE_FROM_ALL TRUE)
set_property(TARGET data PROPERTY EXCLUDE_FROM_ALL TRUE)

find_library(android-log log REQUIRED)
add_library(kitten_espeak SHARED espeak_jni.cpp)
target_include_directories(kitten_espeak PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/espeak-ng/src/include
    ${CMAKE_CURRENT_SOURCE_DIR}/espeak-ng/src/ucd-tools/src/include
)
target_link_libraries(kitten_espeak PRIVATE espeak-ng ${android-log})
