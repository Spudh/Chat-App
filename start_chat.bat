@echo off
setlocal
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0start_chat.ps1" %*
if errorlevel 1 (
  echo.
  echo Launch failed. Check messages above.
  pause
)
