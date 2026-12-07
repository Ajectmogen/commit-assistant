@echo off
rem 在目标仓库根目录执行，也可以带一个仓库路径参数：
rem   install-hook.bat path\to\repo
setlocal
if "%~1"=="" (
  python "%~dp0commitcraft.py" install
) else (
  python "%~dp0commitcraft.py" install "%~1"
)
if errorlevel 1 (
  echo.
  echo [commitcraft] 安装失败，看上面的提示
  exit /b 1
)