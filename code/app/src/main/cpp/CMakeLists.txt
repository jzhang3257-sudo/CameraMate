# Native 360° blending (T-21) and the features that line the shots up (T-22): OpenCV's stitching and features2d
# modules, linked statically from the OpenCV Android SDK that the Gradle task prepareOpenCvSdk unpacks under
# code/.opencv/ and passes in as OpenCV_DIR.
cmake_minimum_required(VERSION 3.22.1)
project(cameramate_stitch CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(OpenCV REQUIRED COMPONENTS core imgproc features2d flann calib3d stitching)

add_library(cameramate_stitch SHARED sphere_blend.cpp sphere_features.cpp parallax_features.cpp)
target_compile_options(cameramate_stitch PRIVATE -O2 -Wall -Wextra)
# c++_shared is named explicitly: under a path with spaces CMake calls clang++ by its 8.3 short name, and the
# driver then links as C and leaves the C++ runtime out.
target_link_libraries(cameramate_stitch ${OpenCV_LIBS} jnigraphics log c++_shared)
# Keep only the JNI entry points visible, so unused OpenCV code is dropped.
target_link_options(cameramate_stitch PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
