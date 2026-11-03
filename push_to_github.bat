@echo off
REM ============================================================
REM  Sync CampusNet-AHU to GitHub (force push).
REM  Why force: remote still has old commit e319c25 that uploaded
REM  campus_net.log / config.ini / CampusNet.exe. Local history is
REM  clean and authoritative; force push drops that commit.
REM
REM  GitHub sign-in window may pop up (Git Credential Manager).
REM  If the network fails, turn on your VPN/proxy and run again.
REM ============================================================
cd /d "%~dp0"
git -c http.version=HTTP/1.1 -c http.lowSpeedLimit=0 -c http.lowSpeedTime=999 push --force origin main
echo.
if errorlevel 1 (
  echo Push FAILED. Check network / sign-in, then run this again.
) else (
  echo Push OK. GitHub branch main is now up to date.
)
pause
