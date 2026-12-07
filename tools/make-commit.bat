@echo off
chcp 65001 >nul
setlocal
set "REPO=%~1"
if "%REPO%"=="" set /p "REPO=把项目文件夹拖进这个窗口然后回车（直接回车=当前目录）: "
if "%REPO%"=="" set "REPO=."
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0make-commit.ps1" -Repo "%REPO%"
echo.
pause