@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

echo ============================================
echo  commit-assistant  ^|  provider = ollama
echo ============================================

where java >nul 2>nul
if errorlevel 1 (
  echo [ERROR] java not found in PATH. Install JDK 17 first.
  pause
  exit /b 1
)

if not exist "target\commit-assistant.jar" (
  echo [ERROR] target\commit-assistant.jar not found.
  echo         Build it first:  mvn -s settings-mirror.xml -DskipTests package
  pause
  exit /b 1
)

rem --- 1. make sure Ollama is listening on 11434 -------------------------
curl -s -m 2 http://localhost:11434/api/version >nul 2>nul
if errorlevel 1 (
  echo [1/2] Ollama is not running, starting it...
  where ollama >nul 2>nul
  if errorlevel 1 (
    echo [WARN] ollama.exe not in PATH. Start Ollama manually first.
  ) else (
    start "ollama" /min ollama serve
    timeout /t 5 /nobreak >nul
  )
) else (
  echo [1/2] Ollama is already running.
)

echo [2/2] starting the service on http://localhost:8099
start "" http://localhost:8099
java -Dfile.encoding=UTF-8 -jar "target\commit-assistant.jar" --commitcraft.provider=ollama

endlocal