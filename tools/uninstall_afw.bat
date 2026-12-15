@echo off
setlocal
echo Uninstalling Android for Windows shortcuts and .apk file associations...
reg delete "HKCU\Software\Classes\AndroidForWindows.APK" /f >nul 2>&1
for %%E in (.apk .apks .xapk) do (
    reg query "HKCU\Software\Classes\%%E" /ve 2>nul | findstr /i "AndroidForWindows.APK" >nul && (
        reg delete "HKCU\Software\Classes\%%E" /ve /f >nul 2>&1
    )
)
powershell -NoProfile -Command "foreach ($dir in @([Environment]::GetFolderPath('Desktop'), [Environment]::GetFolderPath('Programs'))) { if ($dir) { $p = Join-Path $dir 'Android for Windows.lnk'; if (Test-Path -LiteralPath $p) { Remove-Item -LiteralPath $p -Force } } }" >nul 2>&1
del /f /q "%USERPROFILE%\Desktop\Android for Windows.lnk" >nul 2>&1
del /f /q "%APPDATA%\Microsoft\Windows\Start Menu\Programs\Android for Windows.lnk" >nul 2>&1
setlocal EnableDelayedExpansion
echo Done. App data remains in !LOCALAPPDATA!\AndroidForWindows ^(delete manually if desired^).
endlocal
pause
exit /b 0
