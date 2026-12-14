@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

if "%LOCALAPPDATA%"=="" (
    set "INSTALL_DIR=%USERPROFILE%\AppData\Local\AndroidForWindows"
) else (
    set "INSTALL_DIR=%LOCALAPPDATA%\AndroidForWindows"
)

echo ================================================================
echo   Android for Windows ^(AFW^) - Desktop Installer ^(Zero VM^)
echo ================================================================
setlocal EnableDelayedExpansion
echo Target directory: !INSTALL_DIR!
endlocal
echo.

if not exist "%INSTALL_DIR%" mkdir "%INSTALL_DIR%" || (echo ERROR: Cannot create install directory. & pause & exit /b 1)
if not exist "%INSTALL_DIR%\tools" mkdir "%INSTALL_DIR%\tools" || (echo ERROR: Cannot create tools directory. & pause & exit /b 1)

for %%F in (afw-loader.exe afw-manager.exe WebView2Loader.dll afw_apk_launcher afw-framework.jar afw-compat.jar sample_music_app.apk setup_runtime.bat run_apk.bat install_afw.bat uninstall_afw.bat README.md) do (
    if exist "%%F" (
        copy /y "%%F" "%INSTALL_DIR%\" >nul || (echo ERROR: Failed to copy %%F & pause & exit /b 1)
    )
)
for %%F in (fetch_bionic.py ext4_get.py extract_image.py afw_manager.py) do (
    if exist "tools\%%F" (
        copy /y "tools\%%F" "%INSTALL_DIR%\tools\" >nul || (echo ERROR: Failed to copy tools\%%F & pause & exit /b 1)
    )
)
if exist "angle\libEGL.dll" if exist "angle\libGLESv2.dll" (
    if not exist "%INSTALL_DIR%\angle" mkdir "%INSTALL_DIR%\angle"
    for %%F in (libEGL.dll libGLESv2.dll d3dcompiler_47.dll) do (
        if exist "angle\%%F" copy /y "angle\%%F" "%INSTALL_DIR%\angle\" >nul
    )
)

echo [1/3] Checking Android 14 ART runtime...
if not exist "%INSTALL_DIR%\runtime\libc.so" (
    if exist "%INSTALL_DIR%\afw-manager.exe" (
        echo Downloading and extracting Android 14 ART runtime ^(one-time setup, ~1.5 GB download from Google^)...
        echo Please wait 1-3 minutes...
        "%INSTALL_DIR%\afw-manager.exe" --setup-runtime
    ) else (
        call "%INSTALL_DIR%\setup_runtime.bat" --no-pause
    )
    if errorlevel 1 (
        echo ERROR: Failed to extract Android 14 runtime.
        if exist "%INSTALL_DIR%\setup_runtime.log" (
            echo --- setup_runtime.log ---
            type "%INSTALL_DIR%\setup_runtime.log"
            echo -------------------------
        )
        pause
        exit /b 1
    )
)

echo [2/3] Registering .apk / .apks / .xapk file associations ^(current user^)...
if exist "%INSTALL_DIR%\afw-manager.exe" (
    "%INSTALL_DIR%\afw-manager.exe" --associate
) else (
    python -I "%INSTALL_DIR%\tools\afw_manager.py" --associate
)
if errorlevel 1 (
    echo WARNING: Could not register .apk file associations automatically.
)

echo [3/3] Creating Desktop and Start Menu shortcuts...
if exist "%INSTALL_DIR%\afw-manager.exe" (
    set "LAUNCH_TARGET=%INSTALL_DIR%\afw-manager.exe"
) else (
    set "LAUNCH_TARGET=%INSTALL_DIR%\launch_afw.bat"
    (
        echo @echo off
        echo cd /d "%%~dp0"
        echo where pythonw ^>nul 2^>^&1 ^&^& ^(start "" pythonw -I "%%~dp0tools\afw_manager.py"^) ^|^| ^(start "" python -I "%%~dp0tools\afw_manager.py"^)
    ) > "%INSTALL_DIR%\launch_afw.bat"
)

powershell -NoProfile -Command "$ws = New-Object -ComObject WScript.Shell; foreach ($dir in @([Environment]::GetFolderPath('Desktop'), [Environment]::GetFolderPath('Programs'))) { if ($dir) { $sc = $ws.CreateShortcut((Join-Path $dir 'Android for Windows.lnk')); $sc.TargetPath = $env:LAUNCH_TARGET; $sc.WorkingDirectory = $env:INSTALL_DIR; $sc.Description = 'Android for Windows App Launcher & Store'; $sc.Save() } }"
if errorlevel 1 (
    echo WARNING: Could not create Desktop/Start Menu shortcuts.
)

echo.
echo ================================================================
echo   Installation complete!
echo   - Open "Android for Windows" from your Desktop / Start Menu
echo   - Or double-click any .apk file to run it directly!
echo ================================================================
start "" "%LAUNCH_TARGET%"
exit /b 0
