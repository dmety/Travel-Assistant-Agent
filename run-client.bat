@echo off
setlocal EnableExtensions
title Travel Assistant Launcher

rem Double-click for an interactive console, or pass a one-shot CLI command.
where pwsh.exe >nul 2>&1
if errorlevel 1 (
  echo [error] PowerShell 7 is required. Install pwsh and add it to PATH.
  if "%~1"=="" pause
  exit /b 1
)

pwsh.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\run-client.ps1" -LaunchLocal -BaseUrl "" %*
set "CLI_RC=%ERRORLEVEL%"
if not "%~1"=="" exit /b %CLI_RC%
echo.
echo Client exited with code %CLI_RC%.
pause
exit /b %CLI_RC%
