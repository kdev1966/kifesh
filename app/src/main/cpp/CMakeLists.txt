cmake_minimum_required(VERSION 3.22.1)

project("kifeshllm" CXX C)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

include(FetchContent)

# --- Options du build llama.cpp (à fixer AVANT MakeAvailable) ---
set(LLAMA_BUILD_COMMON   ON  CACHE BOOL "" FORCE)
set(LLAMA_CURL           OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER   OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP          OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE          OFF CACHE BOOL "" FORCE)

# llama.cpp est tiré à la configuration (Internet + git au premier build), épinglé sur une version publiée.
# v0.7.0 : même version qu'AuraNote (support d'EmbeddingGemma 2, architecture gemma-embedding2).
FetchContent_Declare(
    llama_cpp
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG        v0.7.0
)
FetchContent_MakeAvailable(llama_cpp)

add_library(kifeshllm SHARED kifesh_llm.cpp)

target_include_directories(kifeshllm PRIVATE
    ${llama_cpp_SOURCE_DIR}/include
    ${llama_cpp_SOURCE_DIR}/common
    ${llama_cpp_SOURCE_DIR}/ggml/include)

target_link_libraries(kifeshllm
    llama
    llama-common
    android
    log)
