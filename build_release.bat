@echo off
rem Test and build the signed release: APK for direct installation, AAB for Google Play.
rem Output: release\ModbusStudio-<version>.apk and .aab
rem The parameter nopause is for other scripts.
setlocal
cd /d "%~dp0"
if not exist "%USERPROFILE%\.android\modbusstudio\signing.properties" (
    echo ERROR: the signing key is missing, see documentation\release.md
    goto :failed
)
rem Use the Java of the installed Android Studio
set "STUDIO="
for /f "tokens=2,*" %%A in ('reg query "HKLM\SOFTWARE\Android Studio" /v Path 2^>nul') do if not "%%B"=="" set "STUDIO=%%B"
if defined STUDIO if exist "%STUDIO%\jbr\bin\java.exe" set "JAVA_HOME=%STUDIO%\jbr"
if not defined JAVA_HOME (
    echo ERROR: Android Studio was not found, set JAVA_HOME to JDK 17 or newer.
    goto :failed
)
if not defined ANDROID_HOME set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
git diff --quiet HEAD
if errorlevel 1 echo WARNING: there are uncommitted changes. Before publishing run commit_and_push.bat first.

call .\gradlew.bat --console=plain :app:testDebugUnitTest :app:assembleRelease :app:bundleRelease
if errorlevel 1 goto :failed

set "VERSION="
for /f "tokens=2 delims=:, " %%V in ('findstr "versionName" app\build\outputs\apk\release\output-metadata.json') do set "VERSION=%%~V"
if not defined VERSION goto :failed
if not exist release mkdir release
copy /y app\build\outputs\apk\release\app-release.apk "release\ModbusStudio-%VERSION%.apk" >nul
if errorlevel 1 goto :failed
copy /y app\build\outputs\bundle\release\app-release.aab "release\ModbusStudio-%VERSION%.aab" >nul
if errorlevel 1 goto :failed
echo.
echo OK: release\ModbusStudio-%VERSION%.apk and .aab
if not "%~1"=="nopause" pause
exit /b 0
:failed
echo.
echo ERROR: the release was not built, see the message above.
if not "%~1"=="nopause" pause
exit /b 1
