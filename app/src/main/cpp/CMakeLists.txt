cmake_minimum_required(VERSION 3.18.1)
project(monolens_vulkan LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# Locate glslc bundled inside Android NDK shader-tools across Windows/macOS/Linux
set(GLSLC_EXECUTABLE "")
if (DEFINED ANDROID_NDK)
    if (CMAKE_HOST_WIN32)
        set(_host_exe ".exe")
    else()
        set(_host_exe "")
    endif()
    if (DEFINED ANDROID_HOST_TAG)
        set(_candidate "${ANDROID_NDK}/shader-tools/${ANDROID_HOST_TAG}/glslc${_host_exe}")
        if (EXISTS "${_candidate}")
            set(GLSLC_EXECUTABLE "${_candidate}")
        endif()
    endif()
    if (NOT GLSLC_EXECUTABLE)
        file(GLOB _glslc_candidates
            "${ANDROID_NDK}/shader-tools/*/glslc"
            "${ANDROID_NDK}/shader-tools/*/glslc.exe"
        )
        list(LENGTH _glslc_candidates _cand_len)
        if (_cand_len GREATER 0)
            list(GET _glslc_candidates 0 GLSLC_EXECUTABLE)
        endif()
    endif()
endif()

if (NOT GLSLC_EXECUTABLE)
    find_program(GLSLC_EXECUTABLE NAMES glslc glslc.exe)
endif()

if (NOT GLSLC_EXECUTABLE)
    message(FATAL_ERROR "Could not locate glslc shader compiler in Android NDK shader-tools or PATH.")
endif()

message(STATUS "MonoLens Vulkan using glslc: ${GLSLC_EXECUTABLE}")

set(SHADER_SRC_DIR "${CMAKE_CURRENT_SOURCE_DIR}/shaders")
set(SHADER_GEN_DIR "${CMAKE_CURRENT_BINARY_DIR}/generated_shaders")
file(MAKE_DIRECTORY "${SHADER_GEN_DIR}")

set(SHADER_FILES
    raw_to_luma.comp
    pyramid_down.comp
    lk_align.comp
    bayer_accum.comp
    bayer_resolve.comp
    mfsr_accum.comp
    mfsr_resolve.comp
)

set(GENERATED_SHADER_HEADERS "")
foreach(SHADER_FILE ${SHADER_FILES})
    get_filename_component(SHADER_NAME "${SHADER_FILE}" NAME_WE)
    set(SRC_PATH "${SHADER_SRC_DIR}/${SHADER_FILE}")
    set(SPV_PATH "${SHADER_GEN_DIR}/${SHADER_NAME}.spv")
    set(HDR_PATH "${SHADER_GEN_DIR}/${SHADER_NAME}_spv.h")
    set(VAR_NAME "kShader_${SHADER_NAME}_spv")

    add_custom_command(
        OUTPUT "${SPV_PATH}" "${HDR_PATH}"
        COMMAND "${GLSLC_EXECUTABLE}" --target-env=vulkan1.0 -O "${SRC_PATH}" -o "${SPV_PATH}"
        COMMAND "${CMAKE_COMMAND}"
            "-DINPUT_SPV=${SPV_PATH}"
            "-DOUTPUT_HDR=${HDR_PATH}"
            "-DVAR_NAME=${VAR_NAME}"
            -P "${CMAKE_CURRENT_SOURCE_DIR}/spv_to_header.cmake"
        DEPENDS "${SRC_PATH}" "${CMAKE_CURRENT_SOURCE_DIR}/spv_to_header.cmake"
        COMMENT "Compiling SPIR-V compute shader ${SHADER_FILE}"
        VERBATIM
    )
    list(APPEND GENERATED_SHADER_HEADERS "${HDR_PATH}")
endforeach()

add_custom_target(monolens_shaders DEPENDS ${GENERATED_SHADER_HEADERS})

add_library(monolens_vulkan SHARED
    vulkan_mfsr_engine.cpp
    vulkan_mfsr_jni.cpp
)

add_dependencies(monolens_vulkan monolens_shaders)

target_include_directories(monolens_vulkan PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${SHADER_GEN_DIR}"
)

target_compile_options(monolens_vulkan PRIVATE
    -O3
    -fvisibility=hidden
    -Wall
    -Wextra
    -Wno-unused-parameter
)

# Required for Android 15/16 16 KB page-size ELF PT_LOAD segment alignment across NDK versions
target_link_options(monolens_vulkan PRIVATE
    "-Wl,-z,max-page-size=16384"
)

find_library(VULKAN_LIB vulkan)
find_library(JNIGRAPHICS_LIB jnigraphics)
find_library(LOG_LIB log)
find_library(ANDROID_LIB android)

target_link_libraries(monolens_vulkan
    ${VULKAN_LIB}
    ${JNIGRAPHICS_LIB}
    ${LOG_LIB}
    ${ANDROID_LIB}
)
