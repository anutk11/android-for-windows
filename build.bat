@echo off
rem Build afw-loader.exe. Needs clang-cl (LLVM) and the MSVC/Windows SDK libraries.
rem Run from a "Developer Command Prompt" or after ilammy/msvc-dev-cmd in CI.

where clang-cl >nul 2>nul
if errorlevel 1 (
    echo clang-cl was not found. Install LLVM or the "C++ Clang tools" Visual Studio component.
    exit /b 1
)

if not exist out mkdir out

rem Zydis (x86 disassembler) as one generated C file
if not exist out\zydis-amalg\Zydis.c (
    pushd third_party\zydis
    python assets\amalgamate.py >nul || (popd & echo Zydis amalgamation failed - run "git submodule update --init --recursive" & exit /b 1)
    popd
    if not exist out\zydis-amalg mkdir out\zydis-amalg
    move /y third_party\zydis\amalgamated-dist\Zydis.c out\zydis-amalg\ >nul
    move /y third_party\zydis\amalgamated-dist\Zydis.h out\zydis-amalg\ >nul
    rmdir third_party\zydis\amalgamated-dist
)

rem Official Public Domain SQLite 3 amalgamation (SHA3-256 verified)
if not exist out\sqlite-amalg\sqlite3.c (
    python tools\fetch_sqlite.py out\sqlite-amalg || (echo SQLite amalgamation fetch failed & exit /b 1)
)
if not exist out\sqlite3.obj (
    clang-cl /nologo /O2 /W0 /c /D_CRT_SECURE_NO_WARNINGS /DSQLITE_THREADSAFE=1 /DSQLITE_ENABLE_FTS5 /DSQLITE_ENABLE_RTREE /DSQLITE_DQS=0 /Foout\sqlite3.obj out\sqlite-amalg\sqlite3.c
    if errorlevel 1 exit /b 1
)

call tools\build_zlib_windows.bat
if errorlevel 1 exit /b 1

clang-cl /nologo /O2 /W3 /Z7 /c /std:c++17 /EHs-c- /GR- /D_CRT_SECURE_NO_WARNINGS /Foout\gfx_d2d.obj src\gfx_d2d.cpp
if errorlevel 1 exit /b 1

rem /Z7 + /DEBUG: a PDB beside the exe, so the watchdog and crash reports can
rem name the loader's own functions (DbgHelp)
clang-cl /nologo /O2 /W3 /Z7 /D_CRT_SECURE_NO_WARNINGS -Wno-unused-function -Iout\zydis-amalg -Iout\sqlite-amalg -Iout\zlib-src ^
    /Fe:out\afw-loader.exe /Foout\ ^
    src\main.c src\elf_loader.c src\bionic_shim.c src\platform.c src\tls_patch.c src\crash.c ^
    src\patch.c src\attest.c src\sha256.c src\syscall.c src\thread.c src\fd.c src\filemap.c src\funcs.c src\vma.c src\tls_layout.c src\tls_static.c src\loader_api.c src\callback_bridge.c src\exec.c src\win_host.c src\net.c src\gles_host.c src\arm64_emu.c src\arm64_jit.c src\arm64_zlib_bridge.c src\sqlite_host.c src\gfx_backend.c src\gfx_sw.c out\gfx_d2d.obj out\zydis-amalg\Zydis.c out\sqlite3.obj out\afw-zlib.lib ^
    /link /DEBUG:FULL /STACK:8388608,8388608 dbghelp.lib user32.lib gdi32.lib comdlg32.lib shell32.lib winmm.lib ws2_32.lib ole32.lib windowscodecs.lib mfplat.lib mfreadwrite.lib mfuuid.lib
if errorlevel 1 exit /b 1
echo Built out\afw-loader.exe
