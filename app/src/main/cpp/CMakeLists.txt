cmake_minimum_required(VERSION 3.22.1)
project(badminton_ncnn)

set(CMAKE_CXX_STANDARD 17)

include_directories(${CMAKE_CURRENT_SOURCE_DIR}/include)
add_library(ncnn SHARED IMPORTED)
set_target_properties(ncnn PROPERTIES IMPORTED_LOCATION
        ${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libncnn.so)

add_library(ncnn_bridge SHARED ncnn_bridge.cpp)
target_link_libraries(ncnn_bridge ncnn android jnigraphics log)
