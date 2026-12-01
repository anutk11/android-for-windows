@echo off
setlocal
echo Uninstalling Android for Windows shortcuts and .apk file associations...
reg delete "HKCU\Software\Classes\AndroidForWindows.APK" /f >nul 2>&1
for %%E in (.apk .apks .xapk) do (
    reg delete "HKCU\Software\Classes\%%E" /f >nul 2>&1
)
del /f /q "%USERPROFILE%\Desktop\Android for Windows.lnk" >nul 2>&1
del /f /q "%APPDATA%\Microsoft\Windows\Start Menu\Programs\Android for Windows.lnk" >nul 2>&1
echo Done. App data remains in %LOCALAPPDATA%\AndroidForWindows (delete manually if desired).
pause
exit /b 0
