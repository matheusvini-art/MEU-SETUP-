cmake_minimum_required(VERSION 3.22.1)
project(KeysWorshipEngine LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Use FluidSynth as an embedded sample synthesizer. Android output and device
# routing are handled by Oboe; no desktop audio backend is built.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
foreach(option_name
    enable-alsa
    enable-aufile
    enable-dbus
    enable-ipv6
    enable-jack
    enable-ladspa
    enable-libsndfile
    enable-midishare
    enable-network
    enable-oss
    enable-portaudio
    enable-pulseaudio
    enable-pipewire
    enable-readline
    enable-sdl3
    enable-native-dls
    enable-signalsmith
    enable-openmp
    enable-opensles
    enable-oboe
)
    set(${option_name} OFF CACHE BOOL "" FORCE)
endforeach()
set(enable-threads ON CACHE BOOL "" FORCE)

include(FetchContent)
FetchContent_Declare(
    fluidsynth
    GIT_REPOSITORY https://github.com/FluidSynth/fluidsynth.git
    GIT_TAG v2.6.3
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(fluidsynth)

find_package(oboe REQUIRED CONFIG)

add_library(keysworship_engine SHARED engine.cpp)
target_include_directories(keysworship_engine PRIVATE
    ${fluidsynth_SOURCE_DIR}/include
    ${fluidsynth_BINARY_DIR}/include
)
target_link_libraries(keysworship_engine PRIVATE
    libfluidsynth
    oboe::oboe
    log
    android
    m
)
