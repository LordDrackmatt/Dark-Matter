cmake_minimum_required(VERSION 3.22.1)
project(darkmatter_fluidsynth LANGUAGES C CXX)

add_library(darkmatter_fluidsynth SHARED native-lib.cpp)

find_package(fluidsynth-android REQUIRED CONFIG)

find_library(log-lib log)
find_library(android-lib android)

target_link_libraries(
    darkmatter_fluidsynth
    fluidsynth-android::fluidsynth
    ${log-lib}
    ${android-lib}
)
