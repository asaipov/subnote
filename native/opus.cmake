set(CMAKE_CXX_STANDARD 17)
set(CMAKE_MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>")
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(BUILD_CLI OFF CACHE BOOL "" FORCE)
set(WITH_MKL OFF CACHE BOOL "" FORCE)
set(WITH_RUY ON CACHE BOOL "" FORCE)
if(APPLE)
  set(WITH_ACCELERATE ON CACHE BOOL "" FORCE)
endif()
set(OPENMP_RUNTIME NONE CACHE STRING "" FORCE)
set(SPM_ENABLE_SHARED OFF CACHE BOOL "" FORCE)
set(SPM_ENABLE_TCMALLOC OFF CACHE BOOL "" FORCE)
set(SPM_ENABLE_MSVC_MT_BUILD ON CACHE BOOL "" FORCE)
if(MSVC)
  add_compile_options($<$<COMPILE_LANGUAGE:C,CXX>:/utf-8>)
endif()
# Sources may be supplied from a local checkout, including the CT2 submodules.
include(FetchContent)
FetchContent_Declare(ct GIT_REPOSITORY https://github.com/OpenNMT/CTranslate2.git
  GIT_TAG v4.9.3 GIT_SHALLOW TRUE
  GIT_SUBMODULES third_party/cpu_features third_party/cxxopts third_party/ruy third_party/spdlog
  GIT_SUBMODULES_RECURSE TRUE)
FetchContent_Declare(sp GIT_REPOSITORY https://github.com/google/sentencepiece.git
  GIT_TAG v0.2.1 GIT_SHALLOW TRUE)
FetchContent_MakeAvailable(ct sp)
# Only the separately dispatched AVX512 kernels need this flag with Zig/Clang 19.
if(MINGW AND CMAKE_CXX_COMPILER_ID STREQUAL "Clang" AND CMAKE_CXX_COMPILER_VERSION VERSION_GREATER_EQUAL 19)
  set_property(SOURCE "${ct_BINARY_DIR}/kernels_avx512.cc" DIRECTORY "${ct_SOURCE_DIR}"
    APPEND PROPERTY COMPILE_OPTIONS -mevex512)
endif()
add_executable(SubnoteOpus "${CMAKE_CURRENT_LIST_DIR}/opus.cpp")
target_include_directories(SubnoteOpus PRIVATE "${ct_SOURCE_DIR}/include" "${sp_SOURCE_DIR}/src" "${sp_BINARY_DIR}")
target_link_libraries(SubnoteOpus PRIVATE ctranslate2 sentencepiece-static)
