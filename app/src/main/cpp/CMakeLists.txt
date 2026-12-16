cmake_minimum_required(VERSION 3.22)

project("mkllama" LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
# llama/ggml build dạng thư viện tĩnh rồi gộp vào libmkllama.so nên cần PIC.
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# ---------------------------------------------------------------------------
# llama.cpp source: dùng thư mục có sẵn (LLAMA_SRC_DIR) nếu có,
# nếu không thì tự tải đúng phiên bản đã ghim từ GitHub.
# ---------------------------------------------------------------------------
set(MK_LLAMA_TAG "b13381" CACHE STRING "llama.cpp tag")
set(LLAMA_SRC_DIR "" CACHE PATH "Đường dẫn tới mã nguồn llama.cpp (tùy chọn)")

# Chỉ build thư viện, không build tool/test/server.
set(BUILD_SHARED_LIBS   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON  OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER  OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP     OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL       OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE         OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP         OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE      OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL     OFF CACHE BOOL "" FORCE)

if(DEFINED ANDROID_ABI AND ANDROID_ABI STREQUAL "arm64-v8a")
    # Dimensity 8500 (Cortex-A725, Armv9.2) hỗ trợ dotprod/fp16/i8mm.
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16+i8mm" CACHE STRING "" FORCE)
endif()

if(LLAMA_SRC_DIR AND EXISTS "${LLAMA_SRC_DIR}/CMakeLists.txt")
    message(STATUS "MK: dùng llama.cpp tại ${LLAMA_SRC_DIR}")
    add_subdirectory(${LLAMA_SRC_DIR} build-llama)
else()
    include(FetchContent)
    message(STATUS "MK: tải llama.cpp ${MK_LLAMA_TAG}")
    FetchContent_Declare(
        llama_cpp
        GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
        GIT_TAG        ${MK_LLAMA_TAG}
        GIT_SHALLOW    TRUE
    )
    FetchContent_MakeAvailable(llama_cpp)
endif()

add_library(mkllama SHARED mk_llama.cpp)

target_compile_options(mkllama PRIVATE -Wno-deprecated-declarations)

target_link_libraries(mkllama PRIVATE llama ggml)

if(ANDROID)
    target_link_libraries(mkllama PRIVATE android log)
endif()
