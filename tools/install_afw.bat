@echo off
setlocal
cd /d "%~dp0"

set "INSTALL_DIR=%LOCALAPPDATA%\AndroidForWindows"
echo ================================================================
echo   Android for Windows (AFW) - Desktop Installer (Zero VM)
echo ================================================================
echo Target directory: %INSTALL_DIR%
echo.

if not exist "%INSTALL_DIR%" mkdir "%INSTALL_DIR%"
if not exist "%INSTALL_DIR%\tools" mkdir "%INSTALL_DIR%\tools"

for %%F in (afw-loader.exe afw_apk_launcher afw-framework.jar afw-compat.jar sample_music_app.apk setup_runtime.bat run_apk.bat install_afw.bat uninstall_afw.bat README.md) do (
    if exist "%%F" copy /y "%%F" "%INSTALL_DIR%\" >nul
)
for %%F in (fetch_bionic.py ext4_get.py afw_manager.py) do (
    if exist "tools\%%F" copy /y "tools\%%F" "%INSTALL_DIR%\tools\" >nul
)

echo [1/3] Checking Android 14 ART runtime...
if not exist "%INSTALL_DIR%\runtime\libc.so" (
    call "%INSTALL_DIR%\setup_runtime.bat"
    if errorlevel 1 (
        echo ERROR: Failed to extract Android 14 runtime. Make sure Python 3.9+ and internet are available.
        pause
        exit /b 1
    )
)

echo [2/3] Registering .apk / .apks / .xapk file associations (current user)...
python "%INSTALL_DIR%\tools\afw_manager.py" --associate

echo [3/3] Creating Desktop and Start Menu shortcuts...
set "LAUNCH_BAT=%INSTALL_DIR%\launch_afw.bat"
(
    echo @echo off
    echo cd /d "%INSTALL_DIR%"
    echo where pythonw ^>nul 2^>^&1 ^&^& start "" pythonw "%INSTALL_DIR%\tools\afw_manager.py" ^|^| start "" python "%INSTALL_DIR%\tools\afw_manager.py"
) > "%LAUNCH_BAT%"

powershell -NoProfile -Command "$ws = New-Object -ComObject WScript.Shell; foreach ($dir in @([Environment]::GetFolderPath('Desktop'), [Environment]::GetFolderPath('Programs'))) { $sc = $ws.CreateShortcut((Join-Path $dir 'Android for Windows.lnk')); $sc.TargetPath = '%LAUNCH_BAT%'; $sc.WorkingDirectory = '%INSTALL_DIR%'; $sc.Description = 'Android for Windows App Launcher & Store'; $sc.Save() }" 2>nul

echo.
echo ================================================================
echo   Installation complete!
echo   - Open "Android for Windows" from your Desktop / Start Menu
echo   - Or double-click any .apk file to run it directly!
echo ================================================================
start "" "%LAUNCH_BAT%"
exit /b 0
