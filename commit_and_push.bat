@echo off
rem Commit all changes and push them to GitHub.
rem Usage: commit_and_push.bat ["commit message"]
setlocal DisableDelayedExpansion
cd /d "%~dp0"
set "MSG=%~1"
setlocal EnableDelayedExpansion
rem One block, so cmd has read all of it before git may replace this file
(
    git add -A
    if errorlevel 1 goto :failed
    git diff --cached --quiet
    if errorlevel 1 (
        echo These changes will be published in the PUBLIC repository:
        git status --short
        echo.
        if not defined MSG set /p "MSG=Commit message (empty = cancel): "
        if not defined MSG (
            echo Cancelled, nothing was committed.
            pause
            exit /b 1
        )
        set "MSG=!MSG:"=!"
        git commit -m "!MSG!"
        if errorlevel 1 goto :failed
    ) else (
        echo No new changes to commit.
    )
    git pull --rebase
    if errorlevel 1 goto :failed
    git push
    if errorlevel 1 goto :failed
    echo.
    echo OK: everything is on GitHub.
    pause
    exit /b 0
)
:failed
echo.
echo ERROR: not finished, see the message above. Your files and commits were kept.
echo After a conflict: fix the files, then "git add -A" and "git rebase --continue",
echo or return to the previous state with "git rebase --abort".
pause
exit /b 1
