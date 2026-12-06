# Walk In's on-device COLMAP: libwalkin_colmap.so, which VideoDataset calls through JNI, and walkin_colmap_test,
# the same reconstruction as a command-line program for adb. build-colmap.ps1 configures it with the dependencies
# it built for one Android ABI.
cmake_minimum_required(VERSION 3.22)
project(walkin_colmap C CXX)

set(COLMAP_SOURCE "" CACHE PATH "The patched COLMAP checkout")
set(STB_DIR "" CACHE PATH "The folder holding stb_image.h, stb_image_write.h and stb_image_resize2.h")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# COLMAP as a library only, on the CPU.
set(CUDA_ENABLED OFF CACHE BOOL "" FORCE)
set(GUI_ENABLED OFF CACHE BOOL "" FORCE)
set(OPENGL_ENABLED OFF CACHE BOOL "" FORCE)
set(MVS_ENABLED OFF CACHE BOOL "" FORCE)
set(ONNX_ENABLED OFF CACHE BOOL "" FORCE)
set(CGAL_ENABLED OFF CACHE BOOL "" FORCE)
set(LSD_ENABLED OFF CACHE BOOL "" FORCE)
set(DOWNLOAD_ENABLED OFF CACHE BOOL "" FORCE)
set(TESTS_ENABLED OFF CACHE BOOL "" FORCE)
set(CCACHE_ENABLED OFF CACHE BOOL "" FORCE)
set(UNINSTALL_ENABLED OFF CACHE BOOL "" FORCE)
set(IPO_ENABLED OFF CACHE BOOL "" FORCE)
set(SIMD_ENABLED ON CACHE BOOL "" FORCE)
set(COLMAP_HASH_MAP_BACKEND STD CACHE STRING "" FORCE)
set(COLMAP_BITMAP_SOURCE ${CMAKE_CURRENT_SOURCE_DIR}/bitmap_stb.cc)
# faiss links OpenBLAS, built without threads; faiss and COLMAP run in parallel with OpenMP.
set(BLA_VENDOR OpenBLAS CACHE STRING "" FORCE)
set(BLA_STATIC ON CACHE BOOL "" FORCE)
set(Boost_DIR ${CMAKE_CURRENT_SOURCE_DIR}/boost CACHE PATH "" FORCE)
set(FAISS_ENABLE_C_API OFF CACHE BOOL "" FORCE)
set(FAISS_ENABLE_EXTRAS OFF CACHE BOOL "" FORCE)

# OpenMP from the NDK's shared libomp.so, which build-colmap.ps1 ships next to libwalkin_colmap.so. The static
# libomp.a shuts the whole OpenMP runtime down when the last thread that used it exits
# (__kmp_internal_end_thread); the shared one keeps it until the library is unloaded. Loop detection runs OpenMP
# from the short-lived threads of a COLMAP thread pool. With libomp.a, the second scan of a Walk In session aborted
# in ___kmp_free as those threads exited (an OMP assertion in kmp_alloc.cpp, or a Scudo double free), twice out
# of two on the S24 Ultra; with libomp.so, nine scans in one session ran through.
file(GLOB WALKIN_LIBOMP "${ANDROID_TOOLCHAIN_ROOT}/lib/clang/*/lib/linux/${CMAKE_SYSTEM_PROCESSOR}/libomp.so")
if(NOT WALKIN_LIBOMP)
    message(FATAL_ERROR "The NDK's shared libomp.so was not found")
endif()
set(OpenMP_omp_LIBRARY ${WALKIN_LIBOMP} CACHE FILEPATH "" FORCE)

add_subdirectory(${COLMAP_SOURCE} colmap EXCLUDE_FROM_ALL)
target_include_directories(colmap_sensor PRIVATE ${STB_DIR})

set(WALKIN_COLMAP_LIBS colmap_controllers colmap_sfm colmap_image colmap_feature colmap_retrieval colmap_scene
    colmap_estimators colmap_optim colmap_sensor colmap_geometry colmap_math colmap_util)

add_library(walkin_reconstruct STATIC reconstruct.cc reconstruct.h)
# c++_static is named explicitly: under a path with spaces CMake calls clang++ by its 8.3 short name, and the
# driver then links as C and leaves the C++ runtime out.
target_link_libraries(walkin_reconstruct PUBLIC ${WALKIN_COLMAP_LIBS} log c++_static c++abi)
target_include_directories(walkin_reconstruct PUBLIC ${COLMAP_SOURCE}/src)
target_compile_options(walkin_reconstruct PRIVATE -Wall -Wextra)

add_library(walkin_colmap SHARED jni.cc)
target_link_libraries(walkin_colmap PRIVATE walkin_reconstruct)
# The static C++ runtime stays inside the library, and only the JNI entry points are exported.
target_link_options(walkin_colmap PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL
    -Wl,-z,max-page-size=16384 -s)

add_executable(walkin_colmap_test test_main.cc)
target_link_libraries(walkin_colmap_test PRIVATE walkin_reconstruct)
target_link_options(walkin_colmap_test PRIVATE -Wl,-z,max-page-size=16384 -s)
