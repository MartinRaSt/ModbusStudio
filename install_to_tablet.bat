@echo off
rem Build the signed release and install it on the connected tablet. Devices, macros and recordings stay.
rem The tablet needs USB debugging turned on and this computer allowed.
setlocal
cd /d "%~dp0"
if not defined ANDROID_HOME set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
set "ADB=%ANDROID_HOME%\platform-tools\adb.exe"
if not exist "%ADB%" (
    echo ERROR: adb was not found: "%ADB%"
    goto :failed
)
rem Fails when no tablet or more than one is connected, before the long build
"%ADB%" -d get-state >nul
if errorlevel 1 (
    echo ERROR: connect exactly one tablet by USB and allow USB debugging on it.
    goto :failed
)
call .\build_release.bat nopause
if errorlevel 1 goto :failed
rem Never uninstall when this fails: it would delete the data in the tablet
"%ADB%" -d install -r app\build\outputs\apk\release\app-release.apk
if errorlevel 1 goto :failed
"%ADB%" -d shell am start -n cz.radvansky.modbusstudio/.MainActivity
echo.
echo OK: the new version is installed and running on the tablet.
if not "%~1"=="nopause" pause
exit /b 0
:failed
echo.
echo ERROR: the new version was not installed, see the message above.
if not "%~1"=="nopause" pause
exit /b 1
