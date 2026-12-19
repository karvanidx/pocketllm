cmake_minimum_required(VERSION 3.31.6)

project("ai-chat" VERSION 1.0.0 LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED true)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED true)

set(CMAKE_C_FLAGS   "${CMAKE_C_FLAGS}"   CACHE STRING "" FORCE)
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS}" CACHE STRING "" FORCE)

# --------------------------------------------------------------------------
# Path to the llama.cpp checkout.
# Locally:  git clone --depth 1 https://github.com/ggml-org/llama.cpp third_party/llama.cpp
# CI:       the workflow clones a pinned tag into third_party/llama.cpp
# Override: -DLLAMA_CPP_DIR=/abs/path/to/llama.cpp
# --------------------------------------------------------------------------
if(NOT DEFINED LLAMA_CPP_DIR)
    set(LLAMA_CPP_DIR ${CMAKE_CURRENT_LIST_DIR}/../../../../third_party/llama.cpp)
endif()

if(NOT EXISTS ${LLAMA_CPP_DIR}/CMakeLists.txt)
    message(FATAL_ERROR
            "llama.cpp not found at ${LLAMA_CPP_DIR}.\n"
            "Clone it:  git clone --depth 1 https://github.com/ggml-org/llama.cpp third_party/llama.cpp")
endif()
message(STATUS "Using llama.cpp from ${LLAMA_CPP_DIR}")

set(LLAMA_SRC ${LLAMA_CPP_DIR})

if(DEFINED ANDROID_ABI)
    message(STATUS "Detected Android ABI: ${ANDROID_ABI}")
    if(ANDROID_ABI STREQUAL "arm64-v8a")
        set(GGML_SYSTEM_ARCH "ARM")
        set(GGML_CPU_KLEIDIAI ON)
        set(GGML_OPENMP ON)
    elseif(ANDROID_ABI STREQUAL "x86_64")
        set(GGML_SYSTEM_ARCH "x86")
        set(GGML_CPU_KLEIDIAI OFF)
        set(GGML_OPENMP OFF)
    else()
        message(FATAL_ERROR "Unsupported ABI: ${ANDROID_ABI}")
    endif()
endif()

# AGP strips native libraries it compiles for the app module, but not the ones arriving
# from a library module's externalNativeBuild. Without this the APK carries ~190 MB of
# DWARF sections. Debug builds keep the optimisation level, they just stop emitting
# symbols, because the engine is benchmarked from debug installs too.
# Anything but an explicit Debug build stops emitting symbols: the exact build type AGP
# passes varies by version, and an unstripped engine is 190 MB of DWARF.
if(NOT CMAKE_BUILD_TYPE STREQUAL "Debug")
    add_compile_options(-g0)
    # -g0 removes DWARF but keeps the symbol tables, which are another 35 MB across the
    # 11 objects. Strip at link time; .dynsym survives, which is what dlopen needs.
    add_link_options(-Wl,--strip-all)
endif()

add_subdirectory(${LLAMA_SRC} build-llama)


add_library(${CMAKE_PROJECT_NAME} SHARED
        ai_chat.cpp)

target_compile_definitions(${CMAKE_PROJECT_NAME} PRIVATE
        GGML_SYSTEM_ARCH=${GGML_SYSTEM_ARCH}
        GGML_CPU_KLEIDIAI=$<BOOL:${GGML_CPU_KLEIDIAI}>
        GGML_OPENMP=$<BOOL:${GGML_OPENMP}>
)

target_include_directories(${CMAKE_PROJECT_NAME} PRIVATE
        ${LLAMA_SRC}
        ${LLAMA_SRC}/common
        ${LLAMA_SRC}/include
        ${LLAMA_SRC}/ggml/include
        ${LLAMA_SRC}/ggml/src)

target_link_libraries(${CMAKE_PROJECT_NAME}
        llama
        llama-common
        android
        log)
