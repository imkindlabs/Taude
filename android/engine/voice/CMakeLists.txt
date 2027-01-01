# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0
#
# The phone's voice: voice.c and, of audio.cpp, only what the voices of the app need.
cmake_minimum_required(VERSION 3.20)
project(taude_voice C CXX)

set(AUDIOCPP_SOURCE "" CACHE PATH "audio.cpp's source")
set(AUDIOCPP_BUILD_C_API ON CACHE BOOL "" FORCE)
set(AUDIOCPP_BUILD_C_API_STATIC ON CACHE BOOL "" FORCE)
add_subdirectory("${AUDIOCPP_SOURCE}" audio EXCLUDE_FROM_ALL)

add_executable(taude-voice voice.c)
target_link_libraries(taude-voice PRIVATE audiocpp_static)
if (ANDROID)
    target_link_libraries(taude-voice PRIVATE log)
endif()
