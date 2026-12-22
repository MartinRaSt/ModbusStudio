@echo off
rem Download the latest code from GitHub. Never overwrites local changes.
cd /d "%~dp0"
rem One block, so cmd has read all of it before git may replace this file
(
    git pull --ff-only
    if errorlevel 1 goto :failed
    echo.
    echo OK: the code is up to date.
    pause
    exit /b 0
)
:failed
echo.
echo ERROR: update failed, see the message above. Local files were kept.
echo If you have local changes, run commit_and_push.bat instead.
pause
exit /b 1
