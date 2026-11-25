@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

echo ============================================
echo  commit-assistant  ^|  provider = mock
echo  (no model needed, instant demo)
echo ============================================

if not exist "target\commit-assistant.jar" (
  echo [ERROR] target\commit-assistant.jar not found.
  echo         Build it first:  mvn -s settings-mirror.xml -DskipTests package
  pause
  exit /b 1
)

start "" http://localhost:8099
java -Dfile.encoding=UTF-8 -jar "target\commit-assistant.jar" --commitcraft.provider=mock

endlocal