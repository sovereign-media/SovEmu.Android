# libvpx's VP9 decoder, for AppVp9Decoder (SovEmu#342): VP9 in 4:4:4 (profile 1), which WebRTC's
# Android library would turn into 4:2:0 on its way to Java, and VP9 in 4:2:0 decoded on several
# threads, which WebRTC's own software decoder does not choose.
#
# libvpx is a pinned release, checked, built by its own configure with the NDK's clang: the VP9
# decoder only. ARM gets libvpx's NEON code; x86 and x86_64 (the emulator) its plain C, which
# needs no assembler.
cmake_minimum_required(VERSION 3.22)
project(sovemu_vpx C)
include(ExternalProject)

set(VPX_VERSION 1.17.0)
set(VPX_SHA256 1020f184046187baa2985dbde38e0691f49c44088bca7a1842b0236c6081dc0a)

set(triple_api ${ANDROID_PLATFORM_LEVEL})
if(ANDROID_ABI STREQUAL "armeabi-v7a")
  set(vpx_target armv7-android-gcc)
  set(cc_triple armv7a-linux-androideabi)
  set(vpx_extra --enable-neon --disable-runtime-cpu-detect)
elseif(ANDROID_ABI STREQUAL "arm64-v8a")
  set(vpx_target arm64-android-gcc)
  set(cc_triple aarch64-linux-android)
  set(vpx_extra "")
elseif(ANDROID_ABI STREQUAL "x86_64")
  set(vpx_target generic-gnu)
  set(cc_triple x86_64-linux-android)
  set(vpx_extra "")
elseif(ANDROID_ABI STREQUAL "x86")
  set(vpx_target generic-gnu)
  set(cc_triple i686-linux-android)
  set(vpx_extra "")
else()
  message(FATAL_ERROR "no libvpx build for ${ANDROID_ABI}")
endif()

set(tc ${ANDROID_TOOLCHAIN_ROOT}/bin)
set(cc ${tc}/${cc_triple}${triple_api}-clang)

ExternalProject_Add(libvpx
  URL https://github.com/webmproject/libvpx/archive/refs/tags/v${VPX_VERSION}.tar.gz
  URL_HASH SHA256=${VPX_SHA256}
  DOWNLOAD_EXTRACT_TIMESTAMP TRUE
  CONFIGURE_COMMAND ${CMAKE_COMMAND} -E env
    CC=${cc} CXX=${cc}++ AS=${cc} LD=${cc}
    AR=${tc}/llvm-ar NM=${tc}/llvm-nm STRIP=${tc}/llvm-strip
    <SOURCE_DIR>/configure --target=${vpx_target} ${vpx_extra}
      --disable-vp8 --disable-vp9-encoder --disable-examples --disable-tools --disable-docs
      --disable-unit-tests --disable-webm-io --disable-libyuv --enable-pic
  BUILD_COMMAND make -j8
  INSTALL_COMMAND ""
  BUILD_BYPRODUCTS <BINARY_DIR>/libvpx.a
  LOG_CONFIGURE TRUE
  LOG_BUILD TRUE
  LOG_OUTPUT_ON_FAILURE TRUE
)
ExternalProject_Get_Property(libvpx SOURCE_DIR BINARY_DIR)

add_library(vpx STATIC IMPORTED)
set_target_properties(vpx PROPERTIES IMPORTED_LOCATION ${BINARY_DIR}/libvpx.a)
add_dependencies(vpx libvpx)

add_library(sovemu_vp9 SHARED app_vp9.c)
target_include_directories(sovemu_vp9 PRIVATE ${SOURCE_DIR} ${BINARY_DIR})
target_link_libraries(sovemu_vp9 vpx log)
target_link_options(sovemu_vp9 PRIVATE -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
