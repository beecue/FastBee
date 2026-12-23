@echo off
setlocal EnableExtensions DisableDelayedExpansion
set "FB_SCRIPT=%~dp0..\fastbee.bat"
set "FB_MODE=dev"
set "FB_ACTION="
if not "%~1"=="" exit /b 2
if not "%~2"=="" exit /b 2
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoLogo -NoProfile -NonInteractive -Command "$s=[IO.File]::ReadAllText($env:FB_SCRIPT); & ([scriptblock]::Create($s.Substring($s.LastIndexOf('# FASTBEE_PS'))))"
exit /b %errorlevel%
