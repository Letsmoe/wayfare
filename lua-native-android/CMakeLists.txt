cmake_minimum_required(VERSION 3.22)
project(wayfare_lua C)

set(NATIVE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../lua/native)

add_library(wayfare_lua SHARED
    ${NATIVE_DIR}/wayfare/lua_all.c
    ${NATIVE_DIR}/wayfare/wf_codec.c
    ${NATIVE_DIR}/wayfare/wf_runtime.c
    ${NATIVE_DIR}/wayfare/wf_jni.c)

target_include_directories(wayfare_lua PRIVATE ${NATIVE_DIR}/lua-5.5.1)
# Bionic is close enough to Linux for luaconf.h.
target_compile_definitions(wayfare_lua PRIVATE LUA_USE_LINUX)
target_compile_options(wayfare_lua PRIVATE -O2 -fvisibility=hidden -Wall -Wextra)
# Android 15+ devices may use 16 KB memory pages.
target_link_options(wayfare_lua PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(wayfare_lua m)
