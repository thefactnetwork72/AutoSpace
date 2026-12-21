cmake_minimum_required(VERSION 3.22.1)
project(autospace_espeak_hindi LANGUAGES C CXX)

# eSpeak-NG is GPL-3.0-or-later. The upstream source is checked out by CI.
set(USE_ASYNC OFF CACHE BOOL "" FORCE)
set(USE_MBROLA OFF CACHE BOOL "" FORCE)
set(USE_LIBSONIC OFF CACHE BOOL "" FORCE)
set(USE_LIBPCAUDIO OFF CACHE BOOL "" FORCE)
set(ENABLE_TESTS OFF CACHE BOOL "" FORCE)
set(BUILD_TESTING OFF CACHE BOOL "" FORCE)

# Hindi eSpeak data is generated on the Linux host in CI and packaged as an
# app asset. Disable CMake's cross-compiled data-generation rules entirely:
# they invoke the target-architecture CLI and cannot run on the CI host.
set(COMPILE_INTONATIONS OFF CACHE BOOL "" FORCE)
add_subdirectory(espeak-ng espeak-ng-build)

find_library(android-log log REQUIRED)
add_library(kitten_espeak SHARED espeak_jni.cpp)
target_include_directories(kitten_espeak PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/espeak-ng/src/include
    ${CMAKE_CURRENT_SOURCE_DIR}/espeak-ng/src/ucd-tools/src/include
)
target_link_libraries(kitten_espeak PRIVATE espeak-ng ${android-log})
