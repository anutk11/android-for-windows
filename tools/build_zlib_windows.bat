@echo off
setlocal
rem Build pinned upstream zlib as static host code, not an Android DLL.
rem Invoked from repository root in an MSVC developer command prompt.
python tools\fetch_zlib.py out\zlib-src
if errorlevel 1 exit /b 1
if not exist out\zlib-obj mkdir out\zlib-obj
clang-cl /nologo /O2 /W0 /c /D_CRT_SECURE_NO_WARNINGS /Foout\zlib-obj\ ^
    out\zlib-src\adler32.c out\zlib-src\compress.c out\zlib-src\crc32.c ^
    out\zlib-src\deflate.c out\zlib-src\inffast.c out\zlib-src\inflate.c ^
    out\zlib-src\inftrees.c out\zlib-src\trees.c out\zlib-src\uncompr.c ^
    out\zlib-src\zutil.c out\zlib-src\gzclose.c out\zlib-src\gzlib.c ^
    out\zlib-src\gzread.c out\zlib-src\gzwrite.c out\zlib-src\infback.c
if errorlevel 1 exit /b 1
lib /nologo /OUT:out\afw-zlib.lib out\zlib-obj\adler32.obj out\zlib-obj\compress.obj ^
    out\zlib-obj\crc32.obj out\zlib-obj\deflate.obj out\zlib-obj\inffast.obj ^
    out\zlib-obj\inflate.obj out\zlib-obj\inftrees.obj out\zlib-obj\trees.obj ^
    out\zlib-obj\uncompr.obj out\zlib-obj\zutil.obj out\zlib-obj\gzclose.obj ^
    out\zlib-obj\gzlib.obj out\zlib-obj\gzread.obj out\zlib-obj\gzwrite.obj out\zlib-obj\infback.obj
if errorlevel 1 exit /b 1
endlocal
