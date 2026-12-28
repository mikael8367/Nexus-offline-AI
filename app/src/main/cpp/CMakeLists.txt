cmake_minimum_required(VERSION 3.22.1)
project(nexus_inference LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES ON)

# Reproducible upstream version. This exact llama.cpp revision contains the
# current Android-supported C API used by native-lib.cpp.
set(NEXUS_LLAMA_CPP_COMMIT "6a1e889f728c662bff50916d71152465b059c69f" CACHE STRING "Pinned llama.cpp commit")

# Galaxy A12 target: ARM64 CPU inference only, no optional GPU/OpenMP runtime.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)

include(FetchContent)
FetchContent_Declare(
    llama_cpp
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG ${NEXUS_LLAMA_CPP_COMMIT}
    GIT_SHALLOW FALSE
    GIT_SUBMODULES ""
)
FetchContent_MakeAvailable(llama_cpp)

add_library(nexus_inference SHARED native-lib.cpp)
find_library(log-lib log)
find_library(android-lib android)

target_link_libraries(
    nexus_inference
    PRIVATE
    llama
    ${android-lib}
    ${log-lib}
)
