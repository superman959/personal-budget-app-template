@echo off
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\connect-device.ps1"
if errorlevel 1 (
  echo.
  echo The optional desktop launcher could not open Personal Budget. Keep the development phone unlocked, accept USB debugging, and try again.
  echo You can always open the app directly on the phone without a computer.
  pause
)
