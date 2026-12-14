cmake_minimum_required(VERSION 3.20)
project(qtalk_screen LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

if(MSVC)
    # Link CRT statically so qtalk_screen.dll has zero external VC++ Redistributable dependency.
    set(CMAKE_MSVC_RUNTIME_LIBRARY "MultiThreaded")
endif()

option(QTALK_BUILD_TESTS "Build native-screen unit tests" ON)
option(QTALK_BUILD_JNI "Build JNI shared library" ON)

# 1. Platform-agnostic QVS1 UDP/FEC/PLI core
add_library(qtalk_screen_core STATIC
    src/core/fec.cpp
    src/core/reassembler.cpp
    src/core/udp_socket.cpp
    src/core/transport.cpp
)

target_include_directories(qtalk_screen_core PUBLIC
    ${CMAKE_CURRENT_SOURCE_DIR}/include
    ${CMAKE_CURRENT_SOURCE_DIR}/src
)

if(WIN32)
    target_link_libraries(qtalk_screen_core PUBLIC ws2_32)
else()
    find_package(Threads REQUIRED)
    target_link_libraries(qtalk_screen_core PUBLIC Threads::Threads)
endif()

# 2. Full platform engine (core + OS capture/codec/render)
if(WIN32)
    add_library(qtalk_screen_engine STATIC
        src/core/engine.cpp
        src/win/win_capture.cpp
        src/win/win_codec.cpp
        src/win/win_render.cpp
    )
    target_link_libraries(qtalk_screen_engine PUBLIC
        qtalk_screen_core
        d3d11
        dxgi
        mfplat
        mfuuid
        mf
        wmcodecdspuuid
        ole32
        user32
    )
else()
    find_package(PkgConfig REQUIRED)
    pkg_check_modules(FFMPEG REQUIRED IMPORTED_TARGET libavcodec libswscale libavutil)
    pkg_check_modules(WAYLAND REQUIRED IMPORTED_TARGET wayland-client)
    pkg_check_modules(X11 REQUIRED IMPORTED_TARGET x11 xext gl)
    find_program(WAYLAND_SCANNER wayland-scanner REQUIRED)

    set(WLR_XML "${CMAKE_CURRENT_SOURCE_DIR}/protocols/wlr-screencopy-unstable-v1.xml")
    set(WLR_HDR "${CMAKE_CURRENT_BINARY_DIR}/wlr-screencopy-unstable-v1-client-protocol.h")
    set(WLR_SRC "${CMAKE_CURRENT_BINARY_DIR}/wlr-screencopy-unstable-v1-client-protocol.c")

    add_custom_command(
        OUTPUT "${WLR_HDR}"
        COMMAND "${WAYLAND_SCANNER}" client-header "${WLR_XML}" "${WLR_HDR}"
        DEPENDS "${WLR_XML}"
    )
    add_custom_command(
        OUTPUT "${WLR_SRC}"
        COMMAND "${WAYLAND_SCANNER}" private-code "${WLR_XML}" "${WLR_SRC}"
        DEPENDS "${WLR_XML}"
    )

    add_library(qtalk_screen_engine STATIC
        src/core/engine.cpp
        src/linux/linux_capture.cpp
        src/linux/linux_codec.cpp
        src/linux/linux_render.cpp
        "${WLR_SRC}"
        "${WLR_HDR}"
    )
    target_include_directories(qtalk_screen_engine PRIVATE "${CMAKE_CURRENT_BINARY_DIR}")
    target_link_libraries(qtalk_screen_engine PUBLIC
        qtalk_screen_core
        PkgConfig::FFMPEG
        PkgConfig::WAYLAND
        PkgConfig::X11
    )
endif()

# 3. JNI shared library (libqtalk_screen.so / qtalk_screen.dll)
if(QTALK_BUILD_JNI)
    find_package(JNI REQUIRED)
    add_library(qtalk_screen SHARED
        src/jni/qtalk_screen_jni.cpp
    )
    target_include_directories(qtalk_screen PRIVATE ${JNI_INCLUDE_DIRS})
    target_link_libraries(qtalk_screen PRIVATE
        qtalk_screen_engine
        ${JNI_LIBRARIES}
    )
    if(NOT WIN32)
        # Ensure libjawt.so is resolved cleanly alongside JVM libs
        find_library(JAWT_LIB NAMES jawt HINTS "${JAVA_AWT_LIBRARY_PATH}" "${JNI_INCLUDE_DIRS}/../lib")
        if(JAWT_LIB)
            target_link_libraries(qtalk_screen PRIVATE "${JAWT_LIB}")
        endif()
    endif()
endif()

# 4. Unit tests & loopback benchmark
if(QTALK_BUILD_TESTS)
    enable_testing()
    add_executable(test_qvs1 tests/test_qvs1.cpp)
    target_link_libraries(test_qvs1 PRIVATE qtalk_screen_core)
    add_test(NAME qvs1_core COMMAND test_qvs1)

    add_executable(test_loopback_e2e tests/test_loopback_e2e.cpp)
    target_link_libraries(test_loopback_e2e PRIVATE qtalk_screen_engine)
endif()
