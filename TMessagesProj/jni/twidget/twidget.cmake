# Modifications Copyright (C) 2026 Ettacent

# Include from the client's CMakeLists; twidget_target_sources compiles every engine/render source into
# libtwidget.so (jni/CMakeLists.txt), the only library the isolated engine processes load. No .a.
#
set(_TWIDGET_BRIDGE_DIR "${CMAKE_CURRENT_LIST_DIR}")

function(twidget_target_sources target)
    if(NOT TARGET "${target}")
        message(FATAL_ERROR "Create target ${target} before attaching twidget")
    endif()
    get_target_property(attached "${target}" TWIDGET_ATTACHED)
    if(attached)
        return()
    endif()

    set(bridge_dir "${_TWIDGET_BRIDGE_DIR}")
    set(bridge_sources "${bridge_dir}/twidget-bridge.cpp")
    target_sources("${target}" PRIVATE ${bridge_sources})

    set(rust_library "${CMAKE_HOME_DIRECTORY}/prebuild/lib/${ANDROID_ABI}/libtwidget_rust.a")
    set(rust_include "${CMAKE_HOME_DIRECTORY}/prebuild/include/twidget_rust")
    foreach(required "${rust_library}" "${rust_include}/twidget_rust.h")
        if(NOT EXISTS "${required}")
            message(FATAL_ERROR "twidget: ${required} is missing: build it with prebuild/build_twidget_rust.sh")
        endif()
    endforeach()
    # What `cargo rustc -- --print native-static-libs` lists besides the libraries below: the unwinder, which the
    # NDK's clang links itself.
    set_property(TARGET "${target}" APPEND PROPERTY LINK_LIBRARIES "${rust_library}")
    # Dependency include paths belong to these sources, not unrelated client components.
    set(cxx_options "-std=c++20;-O2;-fexceptions;-frtti;-fno-fast-math;-fvisibility=hidden")
    set_source_files_properties(${bridge_sources} PROPERTIES
        INCLUDE_DIRECTORIES "${rust_include};${bridge_dir}"
        COMPILE_OPTIONS "${cxx_options}")
    find_package(Threads REQUIRED)
    set_property(TARGET "${target}" APPEND PROPERTY LINK_LIBRARIES Threads::Threads m)
    if(ANDROID)
        set_property(TARGET "${target}" APPEND PROPERTY LINK_LIBRARIES android log dl jnigraphics)
    endif()
    set_target_properties("${target}" PROPERTIES TWIDGET_ATTACHED TRUE)
endfunction()

function(twidget_client_sources target)
    add_library(twidget_client OBJECT "${_TWIDGET_BRIDGE_DIR}/twidget-client.cpp")
    target_include_directories(twidget_client PRIVATE "${_TWIDGET_BRIDGE_DIR}/client/include")
    set_target_properties(twidget_client PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
    target_compile_options(twidget_client PRIVATE -O2 -fno-fast-math -fvisibility=hidden)
    target_sources("${target}" PRIVATE $<TARGET_OBJECTS:twidget_client>)
endfunction()
